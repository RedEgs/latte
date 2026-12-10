package redegs.editor.inspector;

import imgui.ImGui;
import redegs.editor.EditorContext;
import redegs.engine.graphics.Camera;

public class CameraInspector extends ComponentInspector<Camera> {
    public CameraInspector() {
        super(Camera.class);
    }

    @Override
    protected void inspect(Camera c, EditorContext ctx) {
        float[] fov = {c.getFov() == null ? Camera.DEFAULT_FOV : c.getFov()};
        if (ImGui.sliderFloat("Field of view", fov, 20f, 120f, "%.0f deg")) {
            c.setFov(fov[0]);
        }
        TransformInspector.drawOwned(ctx, c.getEntity(), c.getTransform(), c.ownsTransform());
    }
}
