package redegs.engine.graphics.passes;

import redegs.engine.graphics.Mesh;
import redegs.engine.graphics.MeshPrimitives;
import redegs.engine.graphics.Model;
import redegs.engine.graphics.Shader;
import redegs.engine.graphics.system.render.RenderContext;
import redegs.engine.graphics.system.render.RenderPass;

import static org.lwjgl.opengl.GL11C.*;
import static org.lwjgl.opengl.GL13C.GL_TEXTURE0;
import static org.lwjgl.opengl.GL13C.glActiveTexture;

public class SkyboxPass extends RenderPass {
    Shader shader = new Shader(Shader.FragmentShader_cubemap, Shader.VertexShader_cubemap);
    Mesh cube = MeshPrimitives.skyboxCube();

    public SkyboxPass(RenderContext render_context) {
        super(render_context);
        name = "SkyboxPass";
    }

    @Override
    public void Execute(RenderContext render_context) {
        super.Execute(render_context);

        if (render_context.skybox == null)
            return;

        glDepthMask(false);
        glDepthFunc(GL_LEQUAL);


        shader.use();
        // Samplers take a texture unit, not a texture id.
        glActiveTexture(GL_TEXTURE0);
        render_context.skybox.bind();
        shader.setUniform1i("skybox", 0);
        float turn = (float) Math.toRadians(render_context.skybox.rotation);
        shader.setUniform2f("skyRotation", (float) Math.cos(turn), (float) Math.sin(turn));
        shader.setUniform1f("intensity", render_context.skybox.intensity);
        shader.setUniformMat4("proj", render_context.camera.getProjection());
        shader.setUniformMat4("view", render_context.camera.getStaticViewMatrix());
        cube.Draw(shader);

        render_context.skybox.unbind();
        glDepthMask(true);
        glDepthFunc(GL_LESS); // set depth function back to default
    }

    @Override
    protected void DrawGeometry(RenderContext render_context, Shader shader) {
        super.DrawGeometry(render_context, shader);

        cube.Draw(shader);
    }

}
