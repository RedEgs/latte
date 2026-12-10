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
    public Camera selected_camera;

    public FrameBuffer gbuffer;
    public FrameBuffer shadowmap;
    public FrameBuffer ssao;
    /** Blurred SSAO result; the lighting pass multiplies it into ambient light. */
    public FrameBuffer ssaoBlur;

    // SSAO settings
    public boolean ssaoEnabled = true;
    /** Show the occlusion buffer instead of the lit image (debugging). */
    public boolean ssaoDebugView = false;
    /** Sample hemisphere radius in world units. */
    public float ssaoRadius = 0.5f;
    public float ssaoBias = 0.025f;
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
    /** Half the width of the area around the camera that gets sun shadows, in world units.
     *  Smaller = sharper shadows, larger = shadows further away. */
    public float sunShadowDistance = 40f;
    /** This frame's sun shadow matrix (world -> shadow map); null when nothing was rendered. Filled by ShadowPass. */
    public Matrix4f sunShadowMatrix;
    /** World-space size of one sun shadow-map texel. Filled by ShadowPass. */
    public float sunShadowTexel;
    /** Depth range of the sun shadow volume in world units. Filled by ShadowPass. */
    public float sunShadowDepthRange;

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

    public Cubemap skybox;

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
