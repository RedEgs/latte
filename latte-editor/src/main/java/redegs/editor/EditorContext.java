package redegs.editor;

import com.google.gson.JsonObject;
import imgui.extension.imguizmo.flag.Mode;
import imgui.extension.imguizmo.flag.Operation;
import redegs.Engine;
import redegs.editor.inspector.InspectorRegistry;
import redegs.engine.engine.system.EntitySceneManager;
import redegs.engine.engine.system.component.Component;
import redegs.engine.engine.system.scene.Scene;
import redegs.engine.graphics.Camera;
import redegs.engine.graphics.LightSource;
import redegs.engine.graphics.Transform;
import redegs.engine.graphics.lights.DirectionalLightSource;
import redegs.engine.graphics.system.render.Renderer;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

/** Editor-wide state shared by the panels: selection, editor camera, play state, current scene file. */
public final class EditorContext {
    private final EntitySceneManager esm = EntitySceneManager.getInstance();
    private final InspectorRegistry inspectors = new InspectorRegistry();
    private final redegs.editor.panels.ScriptEditorPanel scriptEditor = new redegs.editor.panels.ScriptEditorPanel();

    /** Script tabs (open a script with scriptEditor().open(script)). */
    public redegs.editor.panels.ScriptEditorPanel scriptEditor() {
        return scriptEditor;
    }
    private final EditorCamera camera;

    /** Selected entities in the order they were picked; the last one is the primary (inspector, gizmo). */
    private final List<Integer> selection = new ArrayList<>();
    private Scene selectionScene;
    private final UndoHistory history = new UndoHistory(this);

    /** A file picked in the Project panel: the inspector shows it instead of the selected entities. */
    private java.nio.file.Path inspectedFile;

    public java.nio.file.Path getInspectedFile() {
        return inspectedFile;
    }

    /** Shows a file in the inspector (null: back to the selected entities). */
    public void inspectFile(java.nio.file.Path file) {
        inspectedFile = file;
    }

    /** A scene to open, asked for by a panel (e.g. a scene file dropped on the viewport); the editor opens it. */
    private String requestedScene;

    public void requestOpenScene(String path) {
        requestedScene = path;
    }

    /** The requested scene, once (null if none). */
    public String takeRequestedScene() {
        String s = requestedScene;
        requestedScene = null;
        return s;
    }

    /** Undo/redo for the scene. */
    public UndoHistory history() {
        return history;
    }

    static Scene currentScene() {
        return EntitySceneManager.getInstance().GetScene();
    }

    private int gizmoOperation = Operation.TRANSLATE;
    private int gizmoMode = Mode.LOCAL;

    /** Scene as it was when Play was pressed; restored on Stop. */
    private JsonObject playSnapshot;
    private String playSceneName;

    /** File the current scene was opened from / saved to (null = never saved). */
    private String scenePath;

    EditorContext(EditorCamera camera) {
        this.camera = camera;
    }

    // ------------------------------------------------------------------
    // Selection
    // ------------------------------------------------------------------

    /** Drops entities that no longer exist; forgets everything if the scene was swapped underneath us. */
    private void validateSelection() {
        if (selectionScene != esm.GetScene()) {
            selection.clear();
            selectionScene = esm.GetScene();
            return;
        }
        if (selection.isEmpty()) return;
        int primary = selection.get(selection.size() - 1);
        selection.removeIf(e -> !esm.isAlive(e));
        if (!selection.isEmpty() && selection.get(selection.size() - 1) != primary) {
            // The primary was deleted: the next one becomes primary.
            for (Component c : components(selection.get(selection.size() - 1))) inspectors.find(c).select(c, this);
        }
    }

    /** The primary selected entity (the one the inspector and gizmo show), or -1. */
    public int getSelectedEntity() {
        validateSelection();
        return selection.isEmpty() ? -1 : selection.get(selection.size() - 1);
    }

    /** All selected entities, primary last. */
    public List<Integer> getSelection() {
        validateSelection();
        return List.copyOf(selection);
    }

    public int selectionSize() {
        validateSelection();
        return selection.size();
    }

    public boolean isSelected(int entity) {
        validateSelection();
        return selection.contains(entity);
    }

    /** Selects just this entity (-1: nothing). */
    public void select(int entity) {
        setSelection(entity == -1 ? List.of() : List.of(entity));
    }

    /** Adds the entity to the selection, or takes it out if it is already in (Ctrl+click). */
    public void toggleSelect(int entity) {
        validateSelection();
        List<Integer> next = new ArrayList<>(selection);
        if (!next.remove((Integer) entity)) next.add(entity);
        setSelection(next);
    }

    /** Adds entities to the selection; the last one becomes primary. */
    public void addToSelection(Collection<Integer> entities) {
        validateSelection();
        List<Integer> next = new ArrayList<>(selection);
        for (int e : entities) {
            next.remove((Integer) e);
            next.add(e);
        }
        setSelection(next);
    }

    /** Replaces the selection; the last entity is the primary. */
    public void setSelection(Collection<Integer> entities) {
        int before = getSelectedEntity();
        List<Integer> next = new ArrayList<>();
        for (int e : entities) if (e != -1 && esm.isAlive(e) && !next.contains(e)) next.add(e);
        int after = next.isEmpty() ? -1 : next.get(next.size() - 1);
        if (before != after && before != -1 && esm.isAlive(before)) {
            for (Component c : components(before)) inspectors.find(c).deselect(c, this);
        }
        selection.clear();
        selection.addAll(next);
        selectionScene = esm.GetScene();
        if (!next.isEmpty()) inspectedFile = null;   // picking an entity brings the inspector back to it
        if (before != after && after != -1) {
            for (Component c : components(after)) inspectors.find(c).select(c, this);
        }
    }

    public void clearSelection() {
        select(-1);
    }

    /** Every entity of the scene. */
    public void selectAll() {
        Scene scene = esm.GetScene();
        if (scene != null) setSelection(scene.entityIds());
    }

    /**
     * The selected entities that aren't under another selected entity: moving, copying or deleting
     * these takes the rest along.
     */
    public List<Integer> selectionRoots() {
        List<Integer> sel = getSelection();
        Scene scene = esm.GetScene();
        List<Integer> roots = new ArrayList<>();
        for (int e : sel) {
            boolean under = false;
            Transform t = scene == null ? null : scene.getComponent(e, Transform.class);
            for (int depth = 0; t != null && t.hasParent() && depth < 64; depth++) {
                if (sel.contains(t.parent)) { under = true; break; }
                t = scene.getComponent(t.parent, Transform.class);
            }
            if (!under) roots.add(e);
        }
        return roots;
    }

    /**
     * Outlines every selected model (the primary one also gets its bounding box from its inspector).
     * Called once a frame.
     */
    public void syncOutlines() {
        var rc = renderer().getRenderContext();
        rc.outlined_models.clear();
        if (Engine.isPlaying()) return;
        for (int e : getSelection()) {
            redegs.engine.graphics.Model m = esm.getComponent(e, redegs.engine.graphics.Model.class);
            if (m != null) rc.outlined_models.add(m);
        }
    }

    /** Components of an entity in the current scene. */
    public List<Component> components(int entity) {
        return esm.getComponents(entity).stream()
                .filter(Component.class::isInstance)
                .map(Component.class::cast)
                .toList();
    }

    /**
     * The transform the gizmo edits: the entity's Transform component, or the private transform of a
     * component that keeps its own (e.g. a directional light or camera without a Transform).
     */
    public Transform transformOf(int entity) {
        if (entity == -1) return null;
        Transform t = esm.getComponent(entity, Transform.class);
        if (t != null) return t;
        for (Component c : components(entity)) {
            if (c instanceof Camera cam && cam.getTransform() != null) return cam.getTransform();
            if (c instanceof LightSource l && l.getTransform() != null) return l.getTransform();
            if (c instanceof DirectionalLightSource d && d.getTransform() != null) return d.getTransform();
        }
        return null;
    }

    /** Deletes the entity and everything parented under it (one undo step). */
    public void deleteEntity(int entity) {
        history.record("Delete entity", () -> esm.deleteEntity(entity));   // takes the children with it
        validateSelection();
    }

    /** Deletes every selected entity and their children (one undo step). */
    public void deleteSelection() {
        List<Integer> roots = selectionRoots();
        if (roots.isEmpty()) return;
        history.record(roots.size() == 1 ? "Delete entity" : "Delete " + roots.size() + " entities", () -> {
            for (int e : roots) esm.deleteEntity(e);
        });
        validateSelection();
    }

    // ------------------------------------------------------------------
    // Editing several entities at once
    // ------------------------------------------------------------------

    /** The primary entity's components (and name/active flag) as of last frame, to spot what the inspector changed. */
    private java.util.Map<String, JsonObject> lastPrimaryState;
    private int lastPrimary = -1;

    /**
     * With several entities selected the inspector shows the primary one. Whatever it changes there
     * (down to a single number, e.g. position.x) is copied to the same component of the other selected
     * entities, so they can be edited together. Called once a frame after the inspector is drawn;
     * {@code inspectorInUse}: the inspector had the mouse or keyboard (so a gizmo drag isn't copied).
     */
    public void propagateInspectorEdits(boolean inspectorInUse) {
        List<Integer> sel = getSelection();
        if (sel.size() < 2 || Engine.isPlaying()) {
            lastPrimaryState = null;
            return;
        }
        if (!inspectorInUse) {
            // Changes made elsewhere (the gizmo) aren't copied: start from scratch next time.
            lastPrimaryState = null;
            return;
        }
        int primary = sel.get(sel.size() - 1);
        java.util.Map<String, JsonObject> now = new java.util.HashMap<>();
        for (Component c : components(primary)) now.put(c.getClass().getSimpleName(), c.Save());
        if (primary == lastPrimary && lastPrimaryState != null) {
            for (var e : now.entrySet()) {
                JsonObject before = lastPrimaryState.get(e.getKey());
                if (before == null || before.equals(e.getValue())) continue;
                List<String[]> paths = new ArrayList<>();
                changedLeaves(before, e.getValue(), new ArrayList<>(), paths);
                if (e.getKey().equals("Transform")) paths.removeIf(path -> path[0].equals("parent"));
                if (paths.isEmpty()) continue;
                for (int other : sel) {
                    if (other == primary) continue;
                    for (Component c : components(other)) {
                        if (!c.getClass().getSimpleName().equals(e.getKey())) continue;
                        JsonObject data = c.Save();
                        for (String[] path : paths) copyLeaf(e.getValue(), data, path);
                        try {
                            c.restore(data);
                        } catch (RuntimeException ex) {
                            System.err.println("(Editor) Couldn't apply the change to entity " + other + ": " + ex.getMessage());
                        }
                    }
                }
            }
        }
        lastPrimary = primary;
        lastPrimaryState = now;
    }

    /** Paths (keys from the root) of the values that differ between two JSON objects. Arrays count as one value. */
    private static void changedLeaves(JsonObject a, JsonObject b, List<String> prefix, List<String[]> out) {
        java.util.Set<String> keys = new java.util.LinkedHashSet<>(a.keySet());
        keys.addAll(b.keySet());
        for (String k : keys) {
            var x = a.get(k);
            var y = b.get(k);
            if (java.util.Objects.equals(x, y)) continue;
            prefix.add(k);
            if (x != null && y != null && x.isJsonObject() && y.isJsonObject()) {
                changedLeaves(x.getAsJsonObject(), y.getAsJsonObject(), prefix, out);
            } else {
                out.add(prefix.toArray(new String[0]));
            }
            prefix.remove(prefix.size() - 1);
        }
    }

    private static void copyLeaf(JsonObject from, JsonObject to, String[] path) {
        for (int i = 0; i < path.length - 1; i++) {
            if (!from.has(path[i]) || !from.get(path[i]).isJsonObject()) return;
            from = from.getAsJsonObject(path[i]);
            if (!to.has(path[i]) || !to.get(path[i]).isJsonObject()) to.add(path[i], new JsonObject());
            to = to.getAsJsonObject(path[i]);
        }
        String last = path[path.length - 1];
        if (from.has(last)) to.add(last, from.get(last).deepCopy());
        else to.remove(last);
    }

    // ------------------------------------------------------------------
    // Copy / paste / duplicate
    // ------------------------------------------------------------------

    /**
     * The copied entities (with their children) as scene entries, original ids included so the pasted
     * copies can be parented to each other the same way. Editor-internal; not the OS clipboard.
     */
    private List<JsonObject> entityClipboard;

    public boolean hasCopiedEntity() {
        return entityClipboard != null && !entityClipboard.isEmpty();
    }

    /** Copies the selected entities. Returns false if nothing is selected. */
    public boolean copySelection() {
        List<JsonObject> copied = copyTrees(selectionRoots());
        if (copied.isEmpty()) return false;
        entityClipboard = copied;
        return true;
    }

    /** Creates new entities from the clipboard and selects them. Returns the primary one, or -1. */
    public int paste() {
        if (!hasCopiedEntity() || esm.GetScene() == null) return -1;
        return history.recordInt(entityClipboard.size() == 1 ? "Paste entity" : "Paste entities", () -> pasteTrees(entityClipboard));
    }

    /** Copies the selected entities into new ones and selects those, leaving the clipboard alone. */
    public int duplicateSelection() {
        List<JsonObject> copied = copyTrees(selectionRoots());
        if (copied.isEmpty()) return -1;
        return history.recordInt(copied.size() == 1 ? "Duplicate entity" : "Duplicate entities", () -> pasteTrees(copied));
    }

    /** Entries for the entities and everything under them, parents before children. */
    private List<JsonObject> copyTrees(List<Integer> roots) {
        Scene scene = esm.GetScene();
        List<JsonObject> out = new ArrayList<>();
        if (scene == null) return out;
        java.util.Set<Integer> seen = new java.util.HashSet<>();
        java.util.ArrayDeque<Integer> queue = new java.util.ArrayDeque<>(roots);
        while (!queue.isEmpty() && out.size() < 100_000) {
            int e = queue.poll();
            if (!seen.add(e) || !scene.isAlive(e)) continue;
            JsonObject entry = Engine.getSceneLoader().entityEntryToJson(scene, e);
            if (roots.contains(e)) entry.addProperty("copyRoot", true);
            out.add(entry);
            queue.addAll(Transform.childrenOf(scene, e));
        }
        return out;
    }

    /** New entities from copied entries; copies keep their parent links to each other. Selects the copied roots. */
    private int pasteTrees(List<JsonObject> entries) {
        Scene scene = esm.GetScene();
        java.util.Map<Integer, Integer> newIds = new java.util.HashMap<>();
        List<Integer> roots = new ArrayList<>();
        for (JsonObject entry : entries) {
            JsonObject copy = entry.deepCopy();
            copy.remove("copyRoot");
            int e = Engine.getSceneLoader().instantiateEntity(scene, copy);
            newIds.put(entry.get("id").getAsInt(), e);
            if (entry.has("copyRoot")) roots.add(e);
        }
        for (int e : newIds.values()) {
            Transform t = scene.getComponent(e, Transform.class);
            if (t == null || !t.hasParent()) continue;
            Integer p = newIds.get(t.parent);
            if (p != null) t.parent = p;                         // inside the copied tree
            else if (!scene.isAlive(t.parent)) t.parent = -1;     // the original parent is gone
            t.updateModelMatrix();
        }
        setSelection(roots);
        return roots.isEmpty() ? -1 : roots.get(roots.size() - 1);
    }

    public void removeComponent(int entity, Component c) {
        history.record("Remove " + c.getClass().getSimpleName(), () -> {
            inspectors.find(c).deselect(c, this);
            c.OnDelete();
            c.releaseResources();
            esm.removeComponent(entity, c.getClass());
        });
    }

    // ------------------------------------------------------------------
    // Play mode
    // ------------------------------------------------------------------

    public void play() {
        if (Engine.isPlaying()) return;
        Scene scene = esm.GetScene();
        if (scene == null) return;

        if (redegs.engine.engine.system.script.ScriptLog.clearOnPlay) redegs.engine.engine.system.script.ScriptLog.clear();
        playSnapshot = Engine.getSceneLoader().toJson(scene);
        playSceneName = esm.GetSceneName();
        clearSelection();
        Engine.beginPlay();
    }

    public void stop() {
        if (!Engine.isPlaying()) return;
        Engine.endPlay();

        if (playSnapshot != null) {
            // Assets stay loaded; only the entities and their components are rebuilt.
            Scene restored = Engine.getSceneLoader().fromJson(playSnapshot, false);
            esm.ReplaceScene(playSceneName, restored);
            esm.SetScene(playSceneName);
        }
        playSnapshot = null;
        clearSelection();
    }

    public boolean isPlaying() {
        return Engine.isPlaying();
    }

    // ------------------------------------------------------------------
    // Accessors
    // ------------------------------------------------------------------

    public EntitySceneManager esm() {
        return esm;
    }

    public Renderer<?> renderer() {
        return Engine.getRenderer();
    }

    public InspectorRegistry inspectors() {
        return inspectors;
    }

    public EditorCamera camera() {
        return camera;
    }

    public int getGizmoOperation() {
        return gizmoOperation;
    }

    public void setGizmoOperation(int op) {
        this.gizmoOperation = op;
    }

    public int getGizmoMode() {
        return gizmoMode;
    }

    public void setGizmoMode(int mode) {
        this.gizmoMode = mode;
    }

    public String getScenePath() {
        return scenePath;
    }

    public void setScenePath(String scenePath) {
        this.scenePath = scenePath;
    }
}
