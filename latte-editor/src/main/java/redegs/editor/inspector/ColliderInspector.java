package redegs.editor.inspector;

import imgui.ImGui;
import redegs.editor.EditorContext;
import redegs.editor.Widgets;
import redegs.engine.graphics.Model;
import redegs.engine.physics.Collider;
import redegs.engine.physics.RigidBody;

public class ColliderInspector extends ComponentInspector<Collider> {
    private static final String[] SHAPES = {"Box", "Sphere", "Capsule", "Mesh (model triangles)", "Convex hull (model)"};

    public ColliderInspector() {
        super(Collider.class);
    }

    @Override
    protected void inspect(Collider c, EditorContext ctx) {
        boolean hasModel = ctx.esm().hasComponent(c.getEntity(), Model.class);

        imgui.type.ImInt shape = new imgui.type.ImInt(c.shape.ordinal());
        if (ImGui.combo("Shape", shape, SHAPES)) c.shape = Collider.Shape.values()[shape.get()];

        switch (c.shape) {
            case BOX -> Widgets.dragVec3("Half size", c.halfExtents, 0.01f);
            case SPHERE -> c.radius = dragFloat("Radius", c.radius, 0.01f, 0.001f, 1000f);
            case CAPSULE -> {
                c.radius = dragFloat("Radius", c.radius, 0.01f, 0.001f, 1000f);
                c.height = dragFloat("Middle height", c.height, 0.01f, 0f, 1000f);
            }
            case MESH, CONVEX_HULL -> {
                if (!hasModel) ImGui.textColored(1f, 0.6f, 0.3f, 1f, "Needs a Model on this entity.");
            }
        }
        Widgets.dragVec3("Offset", c.offset, 0.01f);
        c.friction = dragFloat("Friction", c.friction, 0.01f, 0f, 2f);
        c.restitution = dragFloat("Bounciness", c.restitution, 0.01f, 0f, 1f);
        if (imgui.ImGui.checkbox("Is trigger", c.isTrigger)) c.isTrigger = !c.isTrigger;
        imgui.ImGui.setItemTooltip("Nothing collides with it; scripts get OnTriggerEnter(other) / OnTriggerExit(other) instead.");

        if (hasModel && (c.shape == Collider.Shape.BOX || c.shape == Collider.Shape.SPHERE || c.shape == Collider.Shape.CAPSULE)) {
            if (ImGui.button("Fit to model")) c.fitToModel();
        }

        RigidBody rb = ctx.esm().getComponent(c.getEntity(), RigidBody.class);
        if (c.shape == Collider.Shape.MESH && rb != null && rb.motion == RigidBody.Motion.DYNAMIC) {
            ImGui.textColored(1f, 0.6f, 0.3f, 1f, "Mesh colliders can't be dynamic; use Convex hull.");
        }
        ImGui.textDisabled(rb == null ? "Static (add a Rigid Body to make it move)." : "Sizes are multiplied by the Transform scale.");
    }

    static float dragFloat(String label, float value, float speed, float min, float max) {
        float[] v = {value};
        return ImGui.dragFloat(label, v, speed, min, max) ? Math.max(min, Math.min(max, v[0])) : value;
    }
}
