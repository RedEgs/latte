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

    private int selectedEntity = -1;
    private Scene selectionScene;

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

    public int getSelectedEntity() {
        // The scene was swapped underneath us (opened a file, stopped playing).
        if (selectionScene != esm.GetScene()) {
            selectedEntity = -1;
            selectionScene = esm.GetScene();
        }
        return selectedEntity;
    }

    public void select(int entity) {
        int current = getSelectedEntity();
        if (current == entity) return;

        if (current != -1) {
            for (Component c : components(current)) inspectors.find(c).deselect(c, this);
        }
        selectedEntity = entity;
        selectionScene = esm.GetScene();
        if (entity != -1) {
            for (Component c : components(entity)) inspectors.find(c).select(c, this);
        }
    }

    public void clearSelection() {
        select(-1);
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

    /** Deletes the entity and everything parented under it. */
    public void deleteEntity(int entity) {
        esm.deleteEntity(entity);   // takes the children with it
        if (getSelectedEntity() != -1 && !esm.isAlive(getSelectedEntity())) clearSelection();
    }

    // ------------------------------------------------------------------
    // Copy / paste / duplicate
    // ------------------------------------------------------------------

    /** Components of the copied entity, as scene JSON. Editor-internal; not the OS clipboard. */
    private JsonObject entityClipboard;

    public boolean hasCopiedEntity() {
        return entityClipboard != null;
    }

    /** Copies the selected entity. Returns false if nothing is selected. */
    public boolean copySelection() {
        int entity = getSelectedEntity();
        Scene scene = esm.GetScene();
        if (entity == -1 || scene == null) return false;
        entityClipboard = Engine.getSceneLoader().entityEntryToJson(scene, entity);
        return true;
    }

    /** Creates a new entity from the clipboard and selects it. Returns its id, or -1. */
    public int paste() {
        Scene scene = esm.GetScene();
        if (entityClipboard == null || scene == null) return -1;
        int entity = Engine.getSceneLoader().instantiateEntity(scene, entityClipboard.deepCopy());
        select(entity);
        return entity;
    }

    /** Copies the selected entity into a new one and selects it, leaving the clipboard alone. */
    public int duplicateSelection() {
        int entity = getSelectedEntity();
        Scene scene = esm.GetScene();
        if (entity == -1 || scene == null) return -1;
        int copy = duplicateTree(scene, entity, null, 0);
        select(copy);
        return copy;
    }

    /** Copies an entity and everything under it; the copy gets {@code newParent} (null: same parent as the original). */
    private int duplicateTree(Scene scene, int entity, Integer newParent, int depth) {
        List<Integer> kids = redegs.engine.graphics.Transform.childrenOf(scene, entity);
        JsonObject json = Engine.getSceneLoader().entityEntryToJson(scene, entity);
        int copy = Engine.getSceneLoader().instantiateEntity(scene, json);
        redegs.engine.graphics.Transform t = esm.getComponent(copy, redegs.engine.graphics.Transform.class);
        if (t != null && newParent != null) t.parent = newParent;
        if (depth < 64) for (int kid : kids) duplicateTree(scene, kid, copy, depth + 1);
        return copy;
    }

    public void removeComponent(int entity, Component c) {
        inspectors.find(c).deselect(c, this);
        c.OnDelete();
        esm.removeComponent(entity, c.getClass());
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
