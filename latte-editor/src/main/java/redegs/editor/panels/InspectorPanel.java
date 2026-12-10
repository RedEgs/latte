package redegs.editor.panels;

import imgui.ImGui;
import imgui.flag.ImGuiTreeNodeFlags;
import imgui.ImGuiTextFilter;
import redegs.editor.EditorContext;
import redegs.engine.engine.system.component.Component;
import redegs.engine.engine.system.component.ComponentRegistry;

import java.util.List;

/** Shows the selected entity's components using their registered inspectors. */
public class InspectorPanel {
    private final ImGuiTextFilter filter = new ImGuiTextFilter();

    public void draw(EditorContext ctx) {
        if (!ImGui.begin("Inspector")) {
            ImGui.end();
            return;
        }

        int entity = ctx.getSelectedEntity();
        if (entity == -1) {
            ImGui.textDisabled("Select an entity in the Hierarchy.");
            ImGui.end();
            return;
        }

        ImGui.text("Entity " + entity);
        ImGui.separator();

        List<Component> comps = ctx.components(entity);
        Component toRemove = null;

        for (int i = 0; i < comps.size(); i++) {
            Component c = comps.get(i);
            ImGui.pushID(c.getClass().getName());

            boolean open = ImGui.collapsingHeader(c.getClass().getSimpleName(), ImGuiTreeNodeFlags.DefaultOpen);
            if (ImGui.beginPopupContextItem()) {
                if (ImGui.menuItem("Remove component")) toRemove = c;
                ImGui.endPopup();
            }
            if (open) {
                ImGui.indent(8f);
                try {
                    ctx.inspectors().find(c).draw(c, ctx);
                } catch (RuntimeException e) {
                    ImGui.textColored(1f, 0.4f, 0.4f, 1f, "Inspector error: " + e);
                }
                ImGui.unindent(8f);
                ImGui.spacing();
            }
            ImGui.popID();
        }

        if (toRemove != null) ctx.removeComponent(entity, toRemove);

        ImGui.spacing();
        ImGui.separator();
        if (ImGui.button("Add component", ImGui.getContentRegionAvailX(), 30)) {
            ImGui.openPopup("AddComponent");
        }
        if (ImGui.beginPopup("AddComponent")) {
            filter.draw("##filter", 200);
            for (String category : ComponentRegistry.categories()) {
                List<ComponentRegistry.Entry> entries = ComponentRegistry.byCategory(category).stream()
                        .filter(en -> filter.passFilter(en.name()))
                        .filter(en -> !ctx.esm().hasComponent(entity, en.type()))
                        .toList();
                if (entries.isEmpty()) continue;
                if (ImGui.beginMenu(category)) {
                    for (ComponentRegistry.Entry en : entries) {
                        if (ImGui.menuItem(en.name())) {
                            Component c = en.factory().apply(entity);
                            ctx.esm().addComponent(entity, c);
                            ctx.inspectors().find(c).select(c, ctx);
                        }
                        if (ImGui.isItemHovered()) ImGui.setTooltip(en.description());
                    }
                    ImGui.endMenu();
                }
            }
            ImGui.endPopup();
        }

        ImGui.end();
    }
}
