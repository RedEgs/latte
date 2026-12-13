package redegs.engine.graphics.system.render;

import redegs.engine.graphics.Texture;
import org.joml.Matrix4f;
import redegs.engine.engine.components.Billboard;
import redegs.engine.engine.components.BoundingBox;
import redegs.engine.graphics.Camera;
import redegs.engine.graphics.Cubemap;
import redegs.engine.graphics.Model;
import redegs.engine.graphics.buffers.FrameBuffer;
import redegs.engine.graphics.buffers.PointShadowMaps;
import redegs.engine.graphics.lights.DirectionalLightSource;
import redegs.engine.graphics.lights.PointLightSource;

import java.util.ArrayList;
import java.util.List;

import static org.lwjgl.opengl.GL11C.glViewport;
import static org.lwjgl.opengl.GL30C.GL_FRAMEBUFFER;
import static org.lwjgl.opengl.GL30C.glBindFramebuffer;

public class RenderContext {
    public Camera camera;

    public boolean debugRendering = false;
    public double delta_time;
    public double elapsed_time;
    public Long frame_index;

    /** Size of the final image (the window, or the editor viewport). */
    public Integer width, height;

    public List<Model> models = new ArrayList<>();
    public List<Billboard> billboards = new ArrayList<>();
    public List<Billboard> editor_billboards = new ArrayList<>();
    public List<PointLightSource> lights = new ArrayList<>();
    public List<BoundingBox> boundingBoxes = new ArrayList<>();
    public DirectionalLightSource dir_light;
    public Model selected_model;
    /** Other selected models (multi-selection): outlined like selected_model, without its bounding box. */
    public final java.util.Set<Model> outlined_models = new java.util.LinkedHashSet<>();

    /** Gets the selection outline. */
    public boolean isOutlined(Model m) {
        return m != null && (m == selected_model || outlined_models.contains(m));
    }
    public Camera selected_camera;

    public FrameBuffer gbuffer;
    // Ambient occlusion (GTAOPass)
    public boolean aoEnabled = true;
    /** Show the occlusion buffer instead of the lit image (debugging). */
    public boolean aoDebugView = false;
    /** How far (world units) geometry can be and still occlude. */
    public float aoRadius = 1.0f;
    /** Fraction of the radius over which occluders fade out (soft edge of the effect). */
    public float aoFalloff = 0.6f;
    /** Shapes the result: higher makes creases and contact shadows darker. */
    public float aoIntensity = 1.8f;
    /** 0 = low, 1 = medium, 2 = high (more directions and steps per pixel). */
    public int aoQuality = 1;
    /** Compute AO at half resolution and upsample it (about 4x cheaper, slightly softer). */
    public boolean aoHalfResolution = true;
    /** Average the AO over recent frames (reprojected), with a new noise pattern each frame. */
    public boolean aoTemporal = true;
    /** How much of each new frame goes into the temporal average (lower = smoother, slower to react). */
    public float aoTemporalBlend = 0.15f;
    /** GL texture the lighting pass reads (1 = open, 0 = occluded). Set by the AO pass each frame. */
    public int aoResult;

    // Image-based lighting from the skybox: replaces the sun's flat ambient colour while there is a sky.
    public boolean iblEnabled = true;
    public float iblDiffuse = 1f;     // sky light on surfaces
    public float iblSpecular = 1f;    // sky reflections

    // Frustum culling
    /** Skip meshes outside the camera's / each light's view. */
    public boolean frustumCulling = true;
    /** Debug: keep culling against the camera as it was when this was turned on (fly out to see what's culled). */
    public boolean freezeCulling = false;
    /** Meshes drawn / considered last frame, per pass (point shadows count every cube face). */
    public int geometryDrawn, geometryTotal, sunShadowDrawn, sunShadowTotal, pointShadowDrawn, pointShadowTotal;
    /** Static lights whose shadow map was reused this frame instead of redrawn; true if the sun's was. */
    public int pointShadowCached;
    public boolean sunShadowCached;
    /** Average the AO over recent frames (reprojected), which removes most of the remaining shimmer. */
    public boolean ssaoTemporal = true;
    /** How much of each new frame goes into the temporal average (lower = smoother, slower to react). */
    public float ssaoTemporalBlend = 0.05f;
    /** Turn the noise pattern every frame, so the average sees more sample directions (smoother AO, but needs a low blend). */
    public boolean ssaoTemporalJitter = true;
    /** The AO the lighting pass uses (blurred, then temporally filtered). Set by the SSAO pass. */
    public Texture ssaoResult;

    // Normal maps
    public boolean normalMapsEnabled = true;
    /** Show the G-buffer normals as colours (x = red, y = green, z = blue). */
    public boolean normalDebugView = false;

    // Directional light (sun) shadows
    public boolean sunShadowsEnabled = true;
    /** How far from the camera sun shadows reach, in world units (they fade out at the end). */
    public float sunShadowDistance = 100f;
    /** Number of cascades (1-4). More = sharper at mid distance, one extra shadow render each. */
    public int sunShadowCascades = 4;
    /** Resolution of each cascade. */
    public int sunShadowResolution = 2048;
    /** 0 = evenly spaced cascades, 1 = logarithmic (tiny sharp near cascade). */
    public float sunShadowSplitLambda = 0.8f;
    /** How far towards the sun shadow casters are collected (tall walls, mountains). */
    public float sunShadowCasterReach = 60f;
    /** Filter width in texels: larger = softer edges. */
    public float sunShadowSoftness = 1.5f;
    /** Tint the image by cascade (red, green, blue, yellow) to see the splits. */
    public boolean sunShadowDebugCascades = false;
    public final redegs.engine.graphics.buffers.SunShadowCascades sunCascades = new redegs.engine.graphics.buffers.SunShadowCascades();
    /** Non-null when sun shadows were rendered this frame (cascade 0's matrix). Filled by ShadowPass. */
    public Matrix4f sunShadowMatrix;

    // Point light shadows
    public PointShadowMaps pointShadows;
    public boolean pointShadowsEnabled = true;
    /** Lights that got a shadow map this frame; index in this list = shadow map index. Filled by PointShadowPass. */
    public List<PointLightSource> pointShadowLights = new ArrayList<>();
    /** Depth bias in world units (raise if surfaces shadow themselves in stripes). */
    public float pointShadowBias = 0.03f;
    /** Size of the soft edge, as a fraction of the distance to the light. 0 = hard edges. */
    public float pointShadowSoftness = 0.01f;

    /** Where the final image goes. null = the window (default framebuffer). */
    public FrameBuffer output;
    /** The lit scene (lighting + skybox) in linear HDR (RGBA16F), before bloom and tone mapping. */
    public FrameBuffer sceneColor;
    /** The tone-mapped image, gamma-encoded in plain 8-bit (TonemapPass writes it, FXAAPass reads it). */
    public FrameBuffer ldrColor;
    /** Bloom result (half resolution) for TonemapPass to add, or null. */
    public Texture bloomResult;
    /** Steps in the bloom chain that made bloomResult. */
    public int bloomMips = 1;

    // HDR / tone mapping
    public enum Tonemapper { NONE, REINHARD, ACES }
    /** NONE clamps at 1.0 (the look before HDR); REINHARD and ACES roll bright values off smoothly. */
    public Tonemapper tonemapper = Tonemapper.ACES;
    /** Exposure in stops (EV): +1 doubles the brightness. With auto exposure it is a compensation on top. */
    public float exposureEV = 0f;
    /** Adjust exposure to the scene's average brightness, like an eye or camera adapting. */
    public boolean autoExposure = false;
    /** Auto exposure limits (EV) and how fast it adapts (higher = faster). */
    public float autoExposureMinEV = -4f, autoExposureMaxEV = 4f, autoExposureSpeed = 1.5f;

    // Bloom
    public boolean bloomEnabled = true;
    /** How much of the blurred glow is added. */
    public float bloomIntensity = 0.6f;
    /** Brightness where bloom starts (1.0 = brighter than white before tone mapping), with a soft knee below it. */
    public float bloomThreshold = 1.0f, bloomKnee = 0.5f;
    /** Spread of each blur step (1 = standard). */
    public float bloomRadius = 1.0f;

    // Anti-aliasing (FXAA)
    public boolean fxaaEnabled = true;
    /** Debug: dark image with the pixels FXAA blends in red. */
    public boolean fxaaDebugView = false;
    /** Contrast an edge needs, relative to the brightest neighbour (lower = more edges smoothed). */
    public float fxaaEdgeThreshold = 0.125f;
    /** Contrast an edge needs in dark areas. */
    public float fxaaEdgeThresholdMin = 0.0312f;
    /** Smoothing of single-pixel details; lower keeps textures sharper. */
    public float fxaaSubpixel = 0.75f;

    public Cubemap skybox;

    /** Binds the lit-scene target (falls back to the output when there is none). */
    public void bindScene() {
        if (sceneColor != null) sceneColor.bind();
        else bindOutput();
    }

    /** Binds the final-image target (offscreen output or the window) and sets the viewport. */
    public void bindOutput() {
        if (output != null) {
            output.bind();
        } else {
            glBindFramebuffer(GL_FRAMEBUFFER, 0);
            glViewport(0, 0, width, height);
        }
    }
}
