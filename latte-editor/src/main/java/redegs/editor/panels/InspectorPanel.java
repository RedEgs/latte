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
    private final imgui.type.ImString nameBuf = new imgui.type.ImString(128);
    private final imgui.type.ImString tagsBuf = new imgui.type.ImString(256);
    private int bufEntity = -1;

    /** Active checkbox, name and tags of the selected entity. */
    private void drawEntityHeader(EditorContext ctx, int entity) {
        var info = ctx.esm().getEntityInfo(entity);
        if (info == null) {
            ImGui.text("Entity " + entity);
            return;
        }
        // Refill the text boxes when the selection changes, or when they aren't being typed in.
        if (bufEntity != entity) {
            nameBuf.set(info.getName() == null ? "" : info.getName());
            tagsBuf.set(String.join(", ", info.getTags()));
            bufEntity = entity;
        }

        imgui.type.ImBoolean active = new imgui.type.ImBoolean(info.isActive());
        if (ImGui.checkbox("##active", active)) {
            for (int e : ctx.getSelection()) {   // all selected entities
                var other = ctx.esm().getEntityInfo(e);
                if (other != null) other.setActive(active.get());
            }
        }
        ImGui.setItemTooltip("Active: switched off, the entity and its children don't update, draw or collide.");
        ImGui.sameLine();
        ImGui.setNextItemWidth(Math.max(ImGui.getContentRegionAvailX() - 70f, 60f));
        if (ImGui.inputTextWithHint("##name", "Entity " + entity, nameBuf)) info.setName(nameBuf.get());
        else if (!ImGui.isItemActive()) nameBuf.set(info.getName() == null ? "" : info.getName());
        ImGui.sameLine();
        ImGui.textDisabled("id " + entity);
        if (info.isActive() && !ctx.esm().isActiveInHierarchy(entity)) {
            ImGui.textDisabled("Inactive because a parent is switched off.");
        }

        ImGui.setNextItemWidth(-1f);
        ImGui.inputTextWithHint("##tags", "Tags, comma separated", tagsBuf);
        if (ImGui.isItemDeactivatedAfterEdit()) {
            List<String> tags = new java.util.ArrayList<>();
            for (String t : tagsBuf.get().split(",")) if (!t.isBlank()) tags.add(t.trim());
            info.setTags(tags);
            tagsBuf.set(String.join(", ", info.getTags()));
        } else if (!ImGui.isItemActive()) {
            tagsBuf.set(String.join(", ", info.getTags()));
        }
    }

    private final AssetInspector assetInspector = new AssetInspector();

    public void draw(EditorContext ctx) {
        if (!ImGui.begin("Inspector")) {
            ImGui.end();
            ctx.propagateInspectorEdits(false);
            return;
        }

        if (ctx.getInspectedFile() != null) {
            assetInspector.draw(ctx, ctx.getInspectedFile());
            ImGui.end();
            ctx.propagateInspectorEdits(false);
            return;
        }

        int entity = ctx.getSelectedEntity();
        if (entity == -1) {
            ImGui.textDisabled("Select an entity in the Hierarchy or the Viewport,");
            ImGui.textDisabled("or a file in the Project panel.");
            ImGui.end();
            ctx.propagateInspectorEdits(false);
            return;
        }

        int count = ctx.selectionSize();
        if (count > 1) {
            ImGui.textColored(0.55f, 0.75f, 1f, 1f, count + " entities selected");
            ImGui.textDisabled("Showing the last one picked. Changes apply to every");
            ImGui.textDisabled("selected entity that has the same component.");
            ImGui.separator();
        }
        drawEntityHeader(ctx, entity);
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

        if (toRemove != null) {
            if (count > 1) {
                Class<?> type = toRemove.getClass();
                ctx.history().record("Remove " + type.getSimpleName(), () -> {
                    for (int e : ctx.getSelection()) {
                        for (Component c : ctx.components(e)) if (c.getClass() == type) ctx.removeComponent(e, c);
                    }
                });
            } else {
                ctx.removeComponent(entity, toRemove);
            }
        }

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
                            ctx.history().record("Add " + en.name(), () -> {
                                for (int e : ctx.getSelection()) {
                                    if (ctx.esm().hasComponent(e, en.type())) continue;
                                    Component c = en.factory().apply(e);
                                    ctx.esm().addComponent(e, c);
                                    if (e == entity) ctx.inspectors().find(c).select(c, ctx);
                                }
                            });
                        }
                        if (ImGui.isItemHovered()) ImGui.setTooltip(en.description());
                    }
                    ImGui.endMenu();
                }
            }
            ImGui.endPopup();
        }

        boolean inUse = ImGui.isWindowHovered(imgui.flag.ImGuiHoveredFlags.ChildWindows | imgui.flag.ImGuiHoveredFlags.AllowWhenBlockedByActiveItem)
                || (ImGui.isWindowFocused(imgui.flag.ImGuiFocusedFlags.ChildWindows) && ImGui.isAnyItemActive());
        ImGui.end();
        ctx.propagateInspectorEdits(inUse);
    }
}
