package redegs.editor.inspector;

import imgui.ImGui;
import redegs.editor.EditorContext;
import redegs.engine.physics.Collider;
import redegs.engine.physics.RigidBody;

import static redegs.editor.inspector.ColliderInspector.dragFloat;

public class RigidBodyInspector extends ComponentInspector<RigidBody> {
    private static final String[] MOTIONS = {"Static", "Kinematic (moved by scripts)", "Dynamic (simulated)"};

    public RigidBodyInspector() {
        super(RigidBody.class);
    }

    @Override
    protected void inspect(RigidBody rb, EditorContext ctx) {
        if (!ctx.esm().hasComponent(rb.getEntity(), Collider.class)) {
            ImGui.textColored(1f, 0.6f, 0.3f, 1f, "Needs a Collider on this entity.");
        }
        imgui.type.ImInt motion = new imgui.type.ImInt(rb.motion.ordinal());
        if (ImGui.combo("Motion", motion, MOTIONS)) rb.motion = RigidBody.Motion.values()[motion.get()];

        if (rb.motion == RigidBody.Motion.DYNAMIC) {
            rb.mass = dragFloat("Mass (kg)", rb.mass, 0.1f, 0.001f, 100000f);
            rb.gravityFactor = dragFloat("Gravity factor", rb.gravityFactor, 0.01f, -10f, 10f);
            rb.linearDamping = dragFloat("Linear damping", rb.linearDamping, 0.01f, 0f, 10f);
            rb.angularDamping = dragFloat("Angular damping", rb.angularDamping, 0.01f, 0f, 10f);
            if (ImGui.checkbox("Lock rotation", rb.lockRotation)) rb.lockRotation = !rb.lockRotation;
            if (ImGui.checkbox("Continuous (fast objects)", rb.continuous)) rb.continuous = !rb.continuous;
        }
    }
}
