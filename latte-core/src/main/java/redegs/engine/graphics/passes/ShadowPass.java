package redegs.engine.graphics.passes;

import org.joml.Matrix4f;
import org.joml.Vector3f;
import redegs.engine.graphics.Shader;
import redegs.engine.graphics.lights.DirectionalLightSource;
import redegs.engine.graphics.system.render.RenderContext;
import redegs.engine.graphics.system.render.RenderPass;

import static org.lwjgl.opengl.GL11C.*;

public class ShadowPass extends RenderPass {
    Shader shader = new Shader(Shader.FragmentShader_shadowDepth, Shader.VertexShader_shadowDepth);

    public ShadowPass(RenderContext render_context) {
        super(render_context);
        name = "ShadowPass";
    }

    @Override
    public void Execute(RenderContext render_context) {
        super.Execute(render_context);

        render_context.sunShadowMatrix = null;
        render_context.shadowmap.bind();
        glEnable(GL_DEPTH_TEST);
        glDepthMask(true);
        glClear(GL_DEPTH_BUFFER_BIT);

        if (render_context.dir_light != null && render_context.camera != null) {
            // Shadows cover a box around the camera, so they follow the player through big maps.
            Vector3f center = new Matrix4f(render_context.camera.getView()).invertAffine().getTranslation(new Vector3f());
            float halfSize = Math.max(render_context.sunShadowDistance, 1f);
            int size = render_context.shadowmap.getWidth();

            Matrix4f lightSpace = DirectionalLightSource.calculateLightSpaceMatrix(
                    render_context.dir_light.direction, center, halfSize, size);
            render_context.sunShadowMatrix = lightSpace;
            render_context.sunShadowTexel = 2f * halfSize / size;
            render_context.sunShadowDepthRange = (DirectionalLightSource.SHADOW_DEPTH_TOWARDS_LIGHT
                    + DirectionalLightSource.SHADOW_DEPTH_AWAY) * halfSize;

            shader.use();
            shader.setUniformMat4("lightSpaceMatrix", lightSpace);

            // Draw both sides: maps are full of one-sided ceilings and walls, and with back faces culled
            // a ceiling seen from above doesn't block the sun at all.
            glDisable(GL_CULL_FACE);
            DrawGeometry(render_context, shader);
            glEnable(GL_CULL_FACE);
        }

        render_context.shadowmap.unbind();
    }
}
