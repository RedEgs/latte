package redegs.editor.inspector;

import imgui.ImGui;
import redegs.editor.EditorContext;
import redegs.engine.engine.components.Billboard;
import redegs.engine.graphics.Camera;
import redegs.engine.graphics.Model;
import redegs.engine.graphics.Texture;

import java.net.URL;
import java.nio.file.Path;

public class CameraInspector extends ComponentInspector<Camera> {
    /** Created on first selection (needs the GL context). Editor-only: not part of the scene. */
    protected Billboard billboard;
    protected Boolean submitted = false;

    public CameraInspector() {
        super(Camera.class);
    }

    @Override
    protected void onSelect(Camera m, EditorContext ctx) {
        ctx.renderer().selectCamera(m); // outline
        if (billboard == null) billboard = Billboard.editorIcon(new Texture(iconPath("camera.png")));
        billboard.setPosition(m.getPosition());
        if (submitted) return;
        ctx.renderer().submitEditorBillboard(billboard);
        submitted = true;
    }

    @Override
    protected void onDeselect(Camera m, EditorContext ctx) {
        if (ctx.renderer().getSelectedCamera() == m) ctx.renderer().selectCamera(null);
        if (!submitted)
            return;
        ctx.renderer().removeEditorBillboard(billboard);
        submitted = false;
    }

    @Override
    protected void inspect(Camera c, EditorContext ctx) {
        float[] fov = {c.getFov() == null ? Camera.DEFAULT_FOV : c.getFov()};
        if (ImGui.sliderFloat("Field of view", fov, 20f, 120f, "%.0f deg")) {
            c.setFov(fov[0]);
        }
        TransformInspector.drawOwned(ctx, c.getEntity(), c.getTransform(), c.ownsTransform());

        if (billboard != null) billboard.setPosition(c.getPosition());
    }

    /** Icons live in latte-core's resources, which are on the classpath; fall back to the source path. */
    public static String iconPath(String name) {
        URL url = CameraInspector.class.getResource("/icons/" + name);
        if (url != null && "file".equals(url.getProtocol())) {
            try { return Path.of(url.toURI()).toString(); } catch (Exception ignored) {}
        }
        return "latte-core/src/main/resources/icons/" + name;
    }
}
