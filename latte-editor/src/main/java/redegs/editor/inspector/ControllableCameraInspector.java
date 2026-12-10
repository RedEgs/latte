package redegs.editor.inspector;

import imgui.ImGui;
import redegs.editor.EditorContext;
import redegs.engine.engine.components.ControllableCamera;
import redegs.engine.graphics.Camera;

public class ControllableCameraInspector extends ComponentInspector<ControllableCamera> {
    private final CameraInspector camera = new CameraInspector();

    public ControllableCameraInspector() {
        super(ControllableCamera.class);
    }

    @Override
    protected void onSelect(ControllableCamera m, EditorContext ctx) {
        camera.onSelect(m, ctx); // frustum outline + camera icon
    }

    @Override
    protected void onDeselect(ControllableCamera m, EditorContext ctx) {
        camera.onDeselect(m, ctx);
    }

    @Override
    protected void inspect(ControllableCamera c, EditorContext ctx) {
        camera.inspect(c, ctx);

        float[] speed = {c.speed == null ? 5f : c.speed};
        if (ImGui.dragFloat("Move speed", speed, 0.1f, 0f, 500f)) c.speed = speed[0];

        float[] sens = {c.getMouseSensitivity()};
        if (ImGui.dragFloat("Mouse sensitivity", sens, 0.005f, 0.001f, 5f)) c.setMouseSensitivity(sens[0]);

        // The viewport shows the editor camera while editing, so this is how you place the game camera.
        if (ImGui.button("Move here from editor view")) {
            c.getTransform().position.set(ctx.camera().getPosition());
            c.getTransform().rotation.set(ctx.camera().getPitch(), ctx.camera().getYaw(), 0);
        }
        ImGui.setItemTooltip("Puts the game camera where the viewport is looking from now");
        ImGui.sameLine();
        if (ImGui.button("View from camera")) {
            ctx.camera().setView(c.getTransform().position, c.getTransform().rotation.y, c.getTransform().rotation.x);
        }
        ImGui.setItemTooltip("Moves the viewport to where the game camera is");

        ImGui.textDisabled("Game camera: the viewport uses it only while playing.");
        ImGui.textDisabled("Rotation: X = pitch, Y = yaw (degrees).");
    }
}
