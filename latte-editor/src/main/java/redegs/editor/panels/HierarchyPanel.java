package redegs.editor.panels;

import imgui.ImGui;
import imgui.flag.ImGuiTreeNodeFlags;
import redegs.engine.engine.system.scene.EntityInfo;
import redegs.editor.EditorContext;
import redegs.engine.engine.system.component.Component;
import redegs.engine.engine.system.scene.Scene;
import redegs.engine.graphics.Transform;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/** The entities of the current scene as a parent/child tree; click to select, drag to parent, right-click to create/delete. */
public class HierarchyPanel {
    public void draw(EditorContext ctx) {
        if (!ImGui.begin("Hierarchy")) {
            ImGui.end();
            return;
        }

        Scene scene = ctx.esm().GetScene();
        if (scene == null) {
            ImGui.textDisabled("No scene.");
            ImGui.end();
            return;
        }

        String sceneName = ctx.getScenePath() == null ? "untitled"
                : java.nio.file.Path.of(ctx.getScenePath()).getFileName().toString();
        ImGui.textDisabled(sceneName);
        if (ctx.getScenePath() != null) ImGui.setItemTooltip(ctx.getScenePath());
        ImGui.separator();

        // Children by parent, built once per frame. Entities without a (valid) parent are roots.
        Map<Integer, List<Integer>> children = new HashMap<>();
        for (Transform t : scene.getStore(Transform.class).toList()) {
            if (t.hasParent()) children.computeIfAbsent(t.parent, k -> new ArrayList<>()).add(t.getEntity());
        }
        children.values().forEach(l -> l.sort(null));

        Set<Integer> drawn = new HashSet<>();
        pendingDelete = null;
        pendingReparent = null;
        List<Integer> ids = scene.entityIds();
        for (int e : ids) {
            Transform t = ctx.esm().getComponent(e, Transform.class);
            if (t != null && t.hasParent()) continue;
            drawNode(ctx, e, children, drawn, 0);
        }
        // Anything not reached from a root is in a parent loop (only possible in a hand-edited file).
        for (int e : ids) {
            if (!drawn.contains(e)) drawNode(ctx, e, children, drawn, 0);
        }

        // The empty space below the list: drop an entity here to unparent it; right-click for the menu.
        float h = Math.max(ImGui.getContentRegionAvailY(), 30f);
        ImGui.invisibleButton("##hierarchy-empty", Math.max(ImGui.getContentRegionAvailX(), 1f), h);
        if (ImGui.beginDragDropTarget()) {
            Integer dragged = ImGui.acceptDragDropPayload(PAYLOAD, Integer.class);
            if (dragged != null) pendingReparent = new int[]{dragged, -1};
            ImGui.endDragDropTarget();
        }
        if (ImGui.beginPopupContextItem("HierarchyContext")) {
            if (ImGui.menuItem("Create entity")) {
                int e = ctx.esm().createEntity();
                ctx.esm().addComponent(e, new Transform(e));
                ctx.select(e);
            }
            if (ImGui.menuItem("Create empty entity")) {
                ctx.select(ctx.esm().createEntity());
            }
            ImGui.separator();
            if (ImGui.menuItem("Paste", "Ctrl+V", false, ctx.hasCopiedEntity())) ctx.paste();
            ImGui.endPopup();
        }

        // Applied after drawing, so the tree isn't changed while it is being walked.
        if (pendingReparent != null) reparent(ctx, pendingReparent[0], pendingReparent[1]);
        if (pendingDelete != null) ctx.deleteEntity(pendingDelete);

        ImGui.end();
    }

    private static final String PAYLOAD = "LATTE_ENTITY";
    private Integer pendingDelete;
    private int[] pendingReparent;   // {entity, new parent or -1}

    private void drawNode(EditorContext ctx, int e, Map<Integer, List<Integer>> children, Set<Integer> drawn, int depth) {
        if (!drawn.add(e)) return;
        List<Component> comps = ctx.components(e);
        List<Integer> kids = children.getOrDefault(e, List.of());
        int selected = ctx.getSelectedEntity();
        Scene scene = ctx.esm().GetScene();
        EntityInfo info = scene.getEntityInfo(e);
        String label = info == null ? "Entity " + e : info.getDisplayName();
        boolean inactive = !scene.isActiveInHierarchy(e);

        int flags = ImGuiTreeNodeFlags.SpanAvailWidth | ImGuiTreeNodeFlags.OpenOnArrow | ImGuiTreeNodeFlags.DefaultOpen;
        if (kids.isEmpty()) flags |= ImGuiTreeNodeFlags.Leaf | ImGuiTreeNodeFlags.NoTreePushOnOpen;
        if (e == selected) flags |= ImGuiTreeNodeFlags.Selected;

        // "###" + id: the label can change (component summary) without changing the node's ID.
        if (inactive) ImGui.pushStyleColor(imgui.flag.ImGuiCol.Text, ImGui.getStyle().getColor(imgui.flag.ImGuiCol.TextDisabled));
        boolean open = ImGui.treeNodeEx(label + "   " + summary(comps) + "###entity" + e, flags);
        if (inactive) ImGui.popStyleColor();
        if (ImGui.isItemClicked() && !ImGui.isItemToggledOpen()) ctx.select(e);
        if (ImGui.isItemHovered() && ImGui.isMouseDoubleClicked(0)) {
            var script = ctx.esm().getComponent(e, redegs.engine.engine.system.script.Script.class);
            if (script != null) ctx.scriptEditor().open(script);
        }

        if (ImGui.beginDragDropSource()) {
            ImGui.setDragDropPayload(PAYLOAD, e);
            ImGui.text(label);
            ImGui.endDragDropSource();
        }
        if (ImGui.beginDragDropTarget()) {
            Integer dragged = ImGui.acceptDragDropPayload(PAYLOAD, Integer.class);
            if (dragged != null && dragged != e) pendingReparent = new int[]{dragged, e};
            ImGui.endDragDropTarget();
        }
        ImGui.setItemTooltip("Drag onto another entity to make it a child; drag to the empty space below to unparent");

        if (ImGui.beginPopupContextItem()) {
            if (ImGui.menuItem("Copy", "Ctrl+C")) { ctx.select(e); ctx.copySelection(); }
            if (ImGui.menuItem("Duplicate", "Ctrl+D")) { ctx.select(e); ctx.duplicateSelection(); }
            ImGui.separator();
            if (ImGui.menuItem("Create child entity")) {
                int child = ctx.esm().createEntity();
                Transform ct = new Transform(child);
                ctx.esm().addComponent(child, ct);
                ensureTransform(ctx, e);
                ct.setParent(e, false);   // at the parent's origin
                ctx.select(child);
            }
            Transform own = ctx.esm().getComponent(e, Transform.class);
            if (ImGui.menuItem("Unparent", "", false, own != null && own.hasParent())) pendingReparent = new int[]{e, -1};
            ImGui.separator();
            if (ImGui.menuItem(kids.isEmpty() ? "Delete entity" : "Delete entity and children")) pendingDelete = e;
            ImGui.endPopup();
        }

        if (open && !kids.isEmpty()) {
            if (depth < 64) for (int kid : kids) drawNode(ctx, kid, children, drawn, depth + 1);
            ImGui.treePop();
        }
    }

    /** Parents {@code entity} to {@code parent} (-1: unparent), keeping it where it is in the world. */
    private static void reparent(EditorContext ctx, int entity, int parent) {
        Transform t = ensureTransform(ctx, entity);
        if (parent >= 0) ensureTransform(ctx, parent);
        if (!t.setParent(parent, true)) {
            System.err.println("(Hierarchy) Can't parent entity " + entity + " to " + parent + ": it would be inside itself.");
        }
    }

    private static Transform ensureTransform(EditorContext ctx, int entity) {
        Transform t = ctx.esm().getComponent(entity, Transform.class);
        if (t == null) {
            t = new Transform(entity);
            ctx.esm().addComponent(entity, t);
        }
        return t;
    }

    private static String summary(List<Component> comps) {
        return comps.stream()
                .filter(c -> !(c instanceof Transform))
                .map(c -> c.getClass().getSimpleName())
                .limit(3)
                .collect(Collectors.joining(", "));
    }
}
