package redegs.engine.graphics.passes;

import org.joml.Matrix4f;
import org.joml.Vector3f;
import redegs.engine.graphics.Shader;
import redegs.engine.graphics.lights.DirectionalLightSource;
import redegs.engine.graphics.system.render.RenderContext;
import redegs.engine.graphics.system.render.RenderPass;

import static org.lwjgl.opengl.GL11C.*;
import static org.lwjgl.opengl.GL30C.GL_FRAMEBUFFER;
import static org.lwjgl.opengl.GL30C.glBindFramebuffer;

public class ShadowPass extends RenderPass {
    Shader shader = new Shader(Shader.FragmentShader_shadowDepth, Shader.VertexShader_shadowDepth);

    public ShadowPass(RenderContext render_context) {
        super(render_context);
        name = "ShadowPass";
    }

    @Override
    public void Execute(RenderContext render_context) {
        super.Execute(render_context);
        RenderContext rc = render_context;

        rc.sunShadowMatrix = null;
        rc.sunShadowDrawn = rc.sunShadowTotal = 0;
        rc.sunShadowCached = false;
        if (rc.dir_light == null || rc.camera == null || !rc.sunShadowsEnabled) return;   // lighting skips sun shadows

        rc.sunCascades.ensure(rc.sunShadowResolution);
        rc.sunCascades.fit(rc.camera.getView(), rc.camera.getProjection(), rc.dir_light.direction,
                rc.sunShadowCascades, Math.max(rc.sunShadowDistance, 1f), rc.sunShadowSplitLambda, rc.sunShadowCasterReach);

        // A static sun keeps its cascades until they move (camera/sun) or a shadow caster changes.
        signature.reset().add(rc.sunCascades.count).add(rc.sunShadowResolution).add(rc.frustumCulling ? 1 : 0);
        for (int i = 0; i < rc.sunCascades.count; i++) signature.add(rc.sunCascades.matrices[i]);
        for (redegs.engine.graphics.Model model : rc.models) {
            signature.add(model.getModelMatrix());
            for (redegs.engine.graphics.Mesh mesh : model.getMeshes()) {
                signature.addMesh(mesh);
                // A vertex shader can move it every frame: never reuse the map.
                if (ShadowShaders.animated(mesh)) signature.add(redegs.engine.graphics.ShaderGlobals.frame());
            }
        }
        long sig = signature.get();
        if (rc.dir_light.isStatic && cacheValid && sig == cachedSignature) {
            rc.sunShadowCached = true;
            rc.sunShadowMatrix = rc.sunCascades.matrices[0];
            return;
        }
        cachedSignature = sig;
        cacheValid = true;

        shader.use();
        glEnable(GL_DEPTH_TEST);
        glDepthMask(true);
        // Draw both sides: maps are full of one-sided ceilings and walls, and with back faces culled
        // a ceiling seen from above doesn't block the sun at all.
        glDisable(GL_CULL_FACE);
        for (int i = 0; i < rc.sunCascades.count; i++) {
            rc.sunCascades.bindLayer(i);
            glClear(GL_DEPTH_BUFFER_BIT);
            rc.sunShadowMatrix = rc.sunCascades.matrices[i];
            shader.setUniformMat4("lightSpaceMatrix", rc.sunShadowMatrix);
            DrawGeometry(rc, shader);
        }
        glEnable(GL_CULL_FACE);
        glBindFramebuffer(GL_FRAMEBUFFER, 0);
        rc.sunShadowMatrix = rc.sunCascades.matrices[0];   // non-null = sun shadows were drawn this frame
    }

    private final redegs.engine.graphics.system.render.ShadowSignature signature = new redegs.engine.graphics.system.render.ShadowSignature();
    private long cachedSignature;
    private boolean cacheValid;

    private final redegs.engine.graphics.system.render.Culling culling = new redegs.engine.graphics.system.render.Culling();
    private final java.util.List<ShadowShaders.Draw> custom = new java.util.ArrayList<>();

    /**
     * Depth only: no textures or material uniforms. Meshes outside the sun's shadow box are skipped;
     * that box is the light's own volume, not the camera's, so things behind the camera still cast.
     */
    @Override
    protected void DrawGeometry(RenderContext render_context, Shader shader) {
        culling.set(render_context.sunShadowMatrix);
        int drawn = 0, total = 0;
        custom.clear();
        for (redegs.engine.graphics.Model model : render_context.models) {
            Matrix4f m = model.getModelMatrix();   // updated by the geometry pass this frame
            shader.setUniformMat4("model", m);
            for (redegs.engine.graphics.Mesh mesh : model.getMeshes()) {
                total++;
                if (render_context.frustumCulling && !culling.visible(mesh, m)) continue;
                drawn++;
                redegs.engine.graphics.Material mat = ShadowShaders.material(mesh);
                if (mat != null && mat.getShader().sunShadowProgram() != null) {
                    custom.add(new ShadowShaders.Draw(model, mesh, mat));   // drawn below with its own program
                    continue;
                }
                mesh.DrawNoMaterials(shader);
            }
        }
        if (!custom.isEmpty()) {
            ShadowShaders.drawSun(custom, render_context.sunShadowMatrix);
            shader.use();
        }
        render_context.sunShadowDrawn += drawn;    // summed over the cascades
        render_context.sunShadowTotal += total;
    }
}
