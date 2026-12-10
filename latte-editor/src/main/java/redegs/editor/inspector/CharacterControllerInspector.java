package redegs.editor.inspector;

import imgui.ImGui;
import redegs.editor.EditorContext;
import redegs.editor.Widgets;
import redegs.engine.graphics.Transform;
import redegs.engine.physics.CharacterController;

import static redegs.editor.inspector.ColliderInspector.dragFloat;

public class CharacterControllerInspector extends ComponentInspector<CharacterController> {
    public CharacterControllerInspector() {
        super(CharacterController.class);
    }

    @Override
    protected void inspect(CharacterController cc, EditorContext ctx) {
        if (!ctx.esm().hasComponent(cc.getEntity(), Transform.class)) {
            ImGui.textColored(1f, 0.6f, 0.3f, 1f, "Needs a Transform on this entity.");
        }
        if (ImGui.checkbox("Player input (WASD, Space, Shift)", cc.playerInput)) cc.playerInput = !cc.playerInput;

        Widgets.header("Body");
        cc.radius = dragFloat("Radius", cc.radius, 0.01f, 0.05f, 10f);
        cc.height = dragFloat("Height", cc.height, 0.01f, 2f * cc.radius + 0.01f, 20f);
        cc.eyeHeight = dragFloat("Eye height", cc.eyeHeight, 0.01f, 0f, cc.height);
        ImGui.textDisabled("The Transform is at eye height; the feet are below it.");

        Widgets.header("Movement");
        cc.walkSpeed = dragFloat("Walk speed", cc.walkSpeed, 0.05f, 0f, 100f);
        cc.sprintMultiplier = dragFloat("Sprint multiplier", cc.sprintMultiplier, 0.01f, 1f, 5f);
        cc.jumpSpeed = dragFloat("Jump speed", cc.jumpSpeed, 0.05f, 0f, 50f);
        cc.airControl = dragFloat("Air control", cc.airControl, 0.01f, 0f, 1f);
        cc.gravityFactor = dragFloat("Gravity factor", cc.gravityFactor, 0.01f, 0f, 10f);
        cc.maxSlope = dragFloat("Max slope (deg)", cc.maxSlope, 0.5f, 0f, 89f);
        cc.stepHeight = dragFloat("Step height", cc.stepHeight, 0.01f, 0f, 2f);
    }
}
