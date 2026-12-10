package redegs.engine.graphics.passes;

import redegs.engine.graphics.Texture;
import org.lwjgl.system.MemoryStack;
import redegs.engine.graphics.Mesh;
import redegs.engine.graphics.MeshPrimitives;
import redegs.engine.graphics.Shader;
import redegs.engine.graphics.buffers.UniformBuffer;
import redegs.engine.graphics.system.render.RenderContext;
import redegs.engine.graphics.system.render.RenderPass;

import java.nio.ByteBuffer;
import java.nio.FloatBuffer;

import redegs.engine.graphics.EnvironmentLighting;

import static org.lwjgl.opengl.GL11C.*;
import static org.lwjgl.opengl.GL13C.*;

public class LightingPass  extends RenderPass {
    Shader shader = new Shader(Shader.FragmentShader_lighting, Shader.VertexShader_lighting);
    Mesh quad = MeshPrimitives.quadScreen();

    UniformBuffer ubo;

    public LightingPass (RenderContext render_context) {
        super(render_context);

        name = "LightingPass";
        ubo = new UniformBuffer("CameraInfo", shader, 128, 0);
        updateCameraUniformBuffer(render_context);

    }

    @Override
    public void Execute(RenderContext render_context) {
        super.Execute(render_context);

        // Draw into the lit-scene target; FXAAPass copies it to the final image.
        render_context.bindScene();
        glClearColor(0.0f, 0.0f, 0.0f, 1.0f);
        glClear(GL_COLOR_BUFFER_BIT);

        updateCameraUniformBuffer(render_context);

        shader.use();
        render_context.gbuffer.getColorTexture(0).use(0, shader, "gPosition");
        render_context.gbuffer.getColorTexture(1).use(1, shader, "gNormal");
        render_context.gbuffer.getColorTexture(2).use(2, shader, "gAlbedoSpec");
        render_context.gbuffer.getColorTexture(3).use(3, shader, "gGeomNormal");
        // Sun shadow cascades on unit 4 (always bound to the array sampler's unit, even when unused).
        var cascades = render_context.sunCascades;
        boolean sunShadow = render_context.sunShadowMatrix != null && cascades.getTexture() != 0;
        glActiveTexture(GL_TEXTURE4);
        glBindTexture(org.lwjgl.opengl.GL30C.GL_TEXTURE_2D_ARRAY, cascades.getTexture());
        glActiveTexture(GL_TEXTURE0);
        shader.setUniform1i("sunShadowMaps", 4);
        shader.setUniform1i("sunShadowEnabled", sunShadow ? 1 : 0);
        shader.setUniform1i("cascadeDebugView", render_context.sunShadowDebugCascades ? 1 : 0);
        shader.setUniform1f("sunShadowSoftness", render_context.sunShadowSoftness);
        if (sunShadow) {
            shader.setUniform1i("cascadeCount", cascades.count);
            for (int i = 0; i < cascades.count; i++) {
                shader.setUniformMat4("cascadeMatrix[" + i + "]", cascades.matrices[i]);
                shader.setUniform1f("cascadeTexel[" + i + "]", cascades.texel[i]);
                shader.setUniform1f("cascadeDepthRange[" + i + "]", cascades.depthRange[i]);
            }
        }
        org.lwjgl.opengl.GL13C.glActiveTexture(org.lwjgl.opengl.GL13C.GL_TEXTURE5);
        org.lwjgl.opengl.GL11C.glBindTexture(org.lwjgl.opengl.GL11C.GL_TEXTURE_2D, render_context.aoResult);
        shader.setUniform1i("ssao", 5);
        shader.setUniform1i("ssaoDebugView", render_context.aoDebugView ? 1 : 0);
        shader.setUniform1i("normalDebugView", render_context.normalDebugView ? 1 : 0);
        if (render_context.pointShadows != null) {
            render_context.pointShadows.bindForSampling(shader, "pointShadowMaps", 6);
            shader.setUniform1f("pointShadowMapSize", render_context.pointShadows.getSize());
        }
        shader.setUniform1f("pointShadowBias", render_context.pointShadowBias);
        shader.setUniform1f("pointShadowSoftness", render_context.pointShadowSoftness);
        UploadLights(render_context, shader);
        uploadSkyLighting(render_context);

        quad.Draw(shader);

        // Give the forward passes after this (skybox, billboards, outlines) the scene's depth.
        render_context.gbuffer.blitDepthTo(render_context.sceneColor != null ? render_context.sceneColor : render_context.output,
                render_context.width, render_context.height);
        render_context.bindScene();

    }

    private void uploadSkyLighting(RenderContext rc) {
        var sky = rc.skybox;
        EnvironmentLighting env = rc.iblEnabled && sky != null ? sky.environment() : null;
        // Always point envMap at its own unit: an unset samplerCube would alias unit 0's sampler2D.
        shader.setUniform1i("envMap", 10);
        glActiveTexture(GL_TEXTURE10);
        glBindTexture(GL_TEXTURE_CUBE_MAP, env != null ? env.getPrefiltered() : 0);
        glActiveTexture(GL_TEXTURE0);
        shader.setUniform1i("iblEnabled", env != null ? 1 : 0);
        if (env == null) return;
        float diffuse = sky.intensity * rc.iblDiffuse;
        for (int i = 0; i < 9; i++) {
            shader.setUniform3f("envSH[" + i + "]", env.sh[i * 3] * diffuse, env.sh[i * 3 + 1] * diffuse, env.sh[i * 3 + 2] * diffuse);
        }
        shader.setUniform1f("envSpecular", sky.intensity * rc.iblSpecular);
        shader.setUniform1f("envMaxLod", EnvironmentLighting.LEVELS - 1);
        float turn = (float) Math.toRadians(sky.rotation);
        shader.setUniform2f("envRotation", (float) Math.cos(turn), (float) Math.sin(turn));
    }

    private void updateCameraUniformBuffer(RenderContext render_context) {
        try (MemoryStack stack = MemoryStack.stackPush()) {
            // Use FloatBuffer for matrix data, not ByteBuffer
            FloatBuffer projBuffer = stack.mallocFloat(16);
            FloatBuffer viewBuffer = stack.mallocFloat(16);
            FloatBuffer combinedBuffer = stack.mallocFloat(32); // 16 + 16 floats

            render_context.camera.getProjection().get(projBuffer);
            render_context.camera.getView().get(viewBuffer);

            // Combine both matrices
            combinedBuffer.put(projBuffer);
            combinedBuffer.put(viewBuffer);
            combinedBuffer.flip(); // IMPORTANT: flip before sending to OpenGL

            // Now convert to ByteBuffer for the update method
            // This assumes your update() method expects ByteBuffer
            ByteBuffer byteBuffer = stack.malloc(128);
            for (int i = 0; i < 32; i++) {
                byteBuffer.putFloat(combinedBuffer.get(i));
            }
            byteBuffer.flip();

            ubo.update(byteBuffer);
        }
    }
}
