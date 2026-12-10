package redegs.engine.graphics.pipelines;

import redegs.engine.graphics.Texture;
import redegs.engine.graphics.buffers.FrameBuffer;
import redegs.engine.graphics.buffers.PointShadowMaps;
import redegs.engine.graphics.passes.*;
import redegs.engine.graphics.system.render.Pipeline;
import redegs.engine.graphics.system.render.RenderContext;

import static org.lwjgl.opengl.GL30C.*;

public class DeferredPipeline extends Pipeline {
    private static final int SHADOW_MAP_SIZE = 2048;
    /** Resolution of each face of a point light's shadow cubemap. */
    private static final int POINT_SHADOW_MAP_SIZE = 512;

    private FrameBuffer gbuffer;
    private FrameBuffer shadowmap;
    private FrameBuffer output;
    private FrameBuffer ssao;
    private FrameBuffer ssaoBlur;


    public DeferredPipeline() {
        super();
    }

    @Override
    protected void buildPasses() {
        NewPass(GeometryPass.class);
        NewPass(SSAOPass.class);
        NewPass(ShadowPass.class);
        NewPass(PointShadowPass.class);
        NewPass(LightingPass.class);
        NewPass(SkyboxPass.class);
        NewPass(BillboardPass.class);
        NewPass(DebugPass.class);
        NewPass(BoundingBoxPass.class);
        // UI is drawn by whoever owns it (the editor layer), not by the game's pipeline.
    }

    @Override
    protected void createTargets(int width, int height) {
        RenderContext ctx = getRenderContext();

        // Render-target textures are not scene components: entity -1, nothing registered in the scene.
        gbuffer = new FrameBuffer(width, height);
        gbuffer.addColorAttachment(new Texture(width, height, Texture.AttachmentType.POSITION));
        gbuffer.addColorAttachment(new Texture(width, height, Texture.AttachmentType.NORMALS));
        gbuffer.addColorAttachment(new Texture(width, height, Texture.AttachmentType.COLOR));
        gbuffer.addColorAttachment(new Texture(width, height, Texture.AttachmentType.NORMALS)); // geometric normal
        gbuffer.setDepthAttachment(new Texture(width, height, Texture.AttachmentType.DEPTH));
        gbuffer.completeAttachments();
        gbuffer.validate();
        ctx.gbuffer = gbuffer;

        ssao = new FrameBuffer(width, height);
        ssao.addColorAttachment(new Texture(width, height, Texture.AttachmentType.COLOR));
        ssao.completeAttachments();
        ssao.validate();
        ctx.ssao = ssao;

        ssaoBlur = new FrameBuffer(width, height);
        ssaoBlur.addColorAttachment(new Texture(width, height, Texture.AttachmentType.COLOR));
        ssaoBlur.completeAttachments();
        ssaoBlur.validate();
        ctx.ssaoBlur = ssaoBlur;

        if (shadowmap == null) {
            shadowmap = new FrameBuffer(SHADOW_MAP_SIZE, SHADOW_MAP_SIZE);
            shadowmap.setDepthAttachment(new Texture(SHADOW_MAP_SIZE, SHADOW_MAP_SIZE, Texture.AttachmentType.DEPTH));
            shadowmap.completeAttachments();
            shadowmap.validate();
            ctx.shadowmap = shadowmap;
        }

        if (ctx.pointShadows == null) {
            // Not tied to the screen size, so it survives resizes like the directional shadow map.
            ctx.pointShadows = new PointShadowMaps(POINT_SHADOW_MAP_SIZE);
        }

        if (offscreen) {
            output = new FrameBuffer(width, height);
            output.addColorAttachment(new Texture(width, height,
                    Texture.AttachmentType.SRGB_COLOR));
            output.setDepthAttachment(new Texture(width, height, Texture.AttachmentType.DEPTH));
            output.completeAttachments();
            output.validate();
        }
        ctx.output = output;
    }

    @Override
    protected void destroyTargets() {
        if (gbuffer != null) gbuffer.destroyWithAttachments();
        if (output != null) output.destroyWithAttachments();
        if (ssao != null) ssao.destroyWithAttachments();
        if (ssaoBlur != null) ssaoBlur.destroyWithAttachments();
        gbuffer = null;
        output = null;
        ssao = null;
        ssaoBlur = null;
        getRenderContext().gbuffer = null;
        getRenderContext().output = null;
        getRenderContext().ssao = null;
        getRenderContext().ssaoBlur = null;
    }

    /** GL texture id of the offscreen image, or 0 when rendering to the window. */
    public int getOutputTexture() {
        return output == null ? 0 : output.getColorTexture(0).getId();
    }

}
