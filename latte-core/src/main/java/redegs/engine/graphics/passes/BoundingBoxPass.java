package redegs.engine.graphics.passes;

import org.joml.Matrix4f;
import org.joml.Vector3f;
import redegs.engine.engine.components.BoundingBox;
import redegs.engine.engine.components.ControllableCamera;
import redegs.engine.graphics.Mesh;
import redegs.engine.graphics.Shader;
import redegs.engine.graphics.system.render.RenderContext;
import redegs.engine.graphics.system.render.RenderPass;

public class BoundingBoxPass extends RenderPass {
    public static String FragmentShader_camera = """
    #version 330 core
    out vec4 FragColor;
        
    in vec3 color;
    in vec2 uv;
    uniform vec3 col;

    void main()
    {
        FragColor = vec4(col, 1.0f);
    }
    """;

    private Shader shader = new Shader(FragmentShader_camera, Shader.VertexShader_camera);
    public BoundingBoxPass(RenderContext render_context) {
        super(render_context);
        name = "BoundingBoxPass";
    }

    private static final Matrix4f IDENTITY = new Matrix4f();

    @Override
    public void Execute(RenderContext render_context) {
        super.Execute(render_context);
        name = "BoundingBoxPass";

        shader.use();

        if (render_context.selected_model != null) {
            shader.setUniformMat4("model",  render_context.selected_model.getModelMatrix());
            shader.setUniform3f("col", new Vector3f(1, 1, 0));
            BoundingBox bb = render_context.selected_model.getBoundingBox();
            if (bb == null) {
                render_context.selected_model.computeBoundingBox();
            } else {
                Mesh mesh = bb.toWireframeMesh();
                mesh.DrawLines(shader);
            }

        }

        System.out.println(render_context.selected_camera);
        if (render_context.selected_camera != null) {

            if (render_context.selected_camera instanceof ControllableCamera) {
                shader.setUniformMat4("model",  new Matrix4f());
            } else {
                shader.setUniformMat4("model",  render_context.selected_camera.getTransform().model_matrix);
            }
            shader.setUniform3f("col", new Vector3f(1, 1, 1));

            Mesh mesh = render_context.selected_camera.toWireframeMesh();
            mesh.DrawLines(shader);


        }


        // Area light shapes, in the editor only (the light itself is invisible).
        if (!redegs.Engine.isPlaying()) {
            shader.setUniformMat4("model", IDENTITY);
            for (var light : render_context.lights) {
                if (!(light instanceof redegs.engine.graphics.lights.AreaLightSource area)) continue;
                Vector3f c = new Vector3f(area.color);
                float max = Math.max(c.x, Math.max(c.y, c.z));
                if (max > 0) c.div(max);
                shader.setUniform3f("col", c.lerp(new Vector3f(1), 0.3f));
                area.toWireframeMesh().DrawLines(shader);
            }
        }

        if (render_context.selected_camera != null) {
            // The frustum corners are already in world space (inverse view-projection), so no model transform.
            shader.setUniformMat4("model", IDENTITY);
            shader.setUniform3f("col", new Vector3f(1, 1, 1));

            Mesh mesh = render_context.selected_camera.toWireframeMesh();
            mesh.DrawLines(shader);


        }



    }
//
//    public static Vector3f[] frustumCorners(Camera cam, float displayFar) {
//        Matrix4f invViewProj = new Matrix4f(cam.getProjection()).mul(cam.getView()).invert();
//        Vector3f[] c = new Vector3f[8];
//        for (int i = 0; i < 8; i++) {
//            c[i] = invViewProj.transformProject(new Vector3f(
//                    (i & 1) == 0 ? -1 : 1,
//                    (i & 2) == 0 ? -1 : 1,
//                    (i & 4) == 0 ? -1 : 1));
//        }
//        // Your far plane is at 1000, which would draw lines across the whole map. Pull the far
//        // corners back along their edges to a readable distance.
//        float near = 0.1f, far = 1000f;   // what Camera.setFov uses
//        float t = (displayFar - near) / (far - near);
//        for (int i = 0; i < 4; i++) c[i + 4] = new Vector3f(c[i]).lerp(c[i + 4], t);
//        return c;
//    }
}
