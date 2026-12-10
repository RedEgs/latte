package redegs.editor.inspector;

import redegs.editor.EditorContext;
import redegs.editor.Widgets;
import redegs.engine.graphics.Transform;

public class TransformInspector extends ComponentInspector<Transform> {
    public TransformInspector() {
        super(Transform.class);
    }

    @Override
    protected void inspect(Transform t, EditorContext ctx) {
        if (t.hasParent()) {
            imgui.ImGui.textDisabled("Relative to parent: Entity " + t.parent);
            imgui.ImGui.sameLine();
            if (imgui.ImGui.smallButton("Unparent")) t.setParent(-1, true);
            imgui.ImGui.setItemTooltip("Detach from the parent, keeping the world position");
        }
        draw(t);
    }

    /** Also used by components that keep a private Transform (not in the scene). */
    public static void draw(Transform t) {
        Widgets.dragVec3("Position", t.position, 0.05f);
        Widgets.dragVec3("Rotation", t.rotation, 0.5f);
        Widgets.dragVec3("Scale", t.scale, 0.02f);
    }

    /** Draws a component's private transform, unless the entity has a real Transform (shown on its own). */
    static void drawOwned(EditorContext ctx, int entity, Transform t, boolean owns) {
        if (!owns || t == null) return;
        if (entity >= 0 && ctx.esm().hasComponent(entity, Transform.class)
                && ctx.esm().getComponent(entity, Transform.class) == t) return;
        Widgets.header("Transform");
        draw(t);
    }
}
