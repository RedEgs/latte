package redegs.editor.panels;

import imgui.ImGui;
import imgui.flag.ImGuiTreeNodeFlags;
import imgui.type.ImBoolean;
import redegs.editor.EditorContext;
import redegs.engine.engine.system.component.Component;
import redegs.engine.engine.system.scene.Scene;
import redegs.engine.graphics.Transform;

import java.util.List;
import java.util.stream.Collectors;

/** Lists the entities of the current scene; click to select, right-click to create/delete. */
public class HierarchyPanel {
    private final ImBoolean showEmpty = new ImBoolean(false);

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
        ImGui.sameLine(Math.max(ImGui.getCursorPosX() + 10, ImGui.getWindowContentRegionMaxX() - ImGui.calcTextSize("Empty").x - 30));
        ImGui.checkbox("Empty", showEmpty);
        ImGui.setItemTooltip("Show entities without components (deleted entities stay as empty slots)");
        ImGui.separator();

        int selected = ctx.getSelectedEntity();
        Integer toDelete = null;

        for (int e = 0; e < scene.getEntities(); e++) {
            List<Component> comps = ctx.components(e);
            if (comps.isEmpty() && !showEmpty.get() && e != selected) continue;

            int flags = ImGuiTreeNodeFlags.Leaf | ImGuiTreeNodeFlags.NoTreePushOnOpen | ImGuiTreeNodeFlags.SpanAvailWidth;
            if (e == selected) flags |= ImGuiTreeNodeFlags.Selected;

            ImGui.pushID(e);
            ImGui.treeNodeEx("Entity " + e + "   " + summary(comps), flags);
            if (ImGui.isItemClicked() && !ImGui.isItemToggledOpen()) ctx.select(e);

            if (ImGui.beginPopupContextItem()) {
                if (ImGui.menuItem("Copy", "Ctrl+C")) { ctx.select(e); ctx.copySelection(); }
                if (ImGui.menuItem("Duplicate", "Ctrl+D")) { ctx.select(e); ctx.duplicateSelection(); }
                ImGui.separator();
                if (ImGui.menuItem("Delete entity")) toDelete = e;
                ImGui.endPopup();
            }
            ImGui.popID();
        }

        if (toDelete != null) ctx.deleteEntity(toDelete);

        // Right-click on empty space.
        if (ImGui.beginPopupContextWindow("HierarchyContext", imgui.flag.ImGuiPopupFlags.MouseButtonRight | imgui.flag.ImGuiPopupFlags.NoOpenOverItems)) {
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

        ImGui.end();
    }

    private static String summary(List<Component> comps) {
        return comps.stream()
                .filter(c -> !(c instanceof Transform))
                .map(c -> c.getClass().getSimpleName())
                .limit(3)
                .collect(Collectors.joining(", "));
    }
}
