package redegs.engine.graphics.pipelines;

import redegs.engine.graphics.Texture;
import redegs.engine.graphics.buffers.FrameBuffer;
import redegs.engine.graphics.buffers.PointShadowMaps;
import redegs.engine.graphics.passes.*;
import redegs.engine.graphics.system.render.Pipeline;
import redegs.engine.graphics.system.render.RenderContext;

import static org.lwjgl.opengl.GL30C.*;

public class DeferredPipeline extends Pipeline {
    /** Resolution of each face of a point light's shadow cubemap. */
    private static final int POINT_SHADOW_MAP_SIZE = 512;

    private FrameBuffer gbuffer;
    private FrameBuffer output;
    private FrameBuffer sceneColor;
    private FrameBuffer ldrColor;


    public DeferredPipeline() {
        super();
    }

    @Override
    protected void buildPasses() {
        NewPass(GeometryPass.class);
        NewPass(GTAOPass.class);
        NewPass(ShadowPass.class);
        NewPass(PointShadowPass.class);
        NewPass(LightingPass.class);
        NewPass(SkyboxPass.class);
        NewPass(BloomPass.class);         // glow from the HDR scene
        NewPass(TonemapPass.class);       // exposure + tone mapping: HDR -> displayable
        NewPass(FXAAPass.class);          // before the editor overlays, so they aren't smoothed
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

        // Lighting and skybox draw here, in linear HDR; bloom and tone mapping read it.
        sceneColor = new FrameBuffer(width, height);
        sceneColor.addColorAttachment(new Texture(width, height, Texture.AttachmentType.HDR_COLOR));
        sceneColor.setDepthAttachment(new Texture(width, height, Texture.AttachmentType.DEPTH));
        sceneColor.completeAttachments();
        sceneColor.validate();
        ctx.sceneColor = sceneColor;

        // Tone-mapped image (gamma-encoded 8-bit); FXAA reads it and writes the output.
        ldrColor = new FrameBuffer(width, height);
        ldrColor.addColorAttachment(new Texture(width, height, Texture.AttachmentType.LDR_COLOR));
        ldrColor.completeAttachments();
        ldrColor.validate();
        ctx.ldrColor = ldrColor;
    }

    @Override
    protected void destroyTargets() {
        if (gbuffer != null) gbuffer.destroyWithAttachments();
        if (output != null) output.destroyWithAttachments();
        if (sceneColor != null) sceneColor.destroyWithAttachments();
        sceneColor = null;
        getRenderContext().sceneColor = null;
        if (ldrColor != null) ldrColor.destroyWithAttachments();
        ldrColor = null;
        getRenderContext().ldrColor = null;
        gbuffer = null;
        output = null;
        getRenderContext().gbuffer = null;
        getRenderContext().output = null;
    }

    /** GL texture id of the offscreen image, or 0 when rendering to the window. */
    public int getOutputTexture() {
        return output == null ? 0 : output.getColorTexture(0).getId();
    }

}
