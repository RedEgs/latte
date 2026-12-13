package redegs.engine.graphics.passes;

import org.joml.Matrix4f;
import org.joml.Vector3f;
import redegs.engine.graphics.Mesh;
import redegs.engine.graphics.Model;
import redegs.engine.graphics.Shader;
import redegs.engine.graphics.buffers.PointShadowMaps;
import redegs.engine.graphics.lights.PointLightSource;
import redegs.engine.graphics.system.render.Culling;
import redegs.engine.graphics.system.render.RenderContext;
import redegs.engine.graphics.system.render.RenderPass;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import static org.lwjgl.opengl.GL11C.*;

/**
 * Renders omnidirectional shadow maps for the point lights closest to the camera (up to
 * {@link PointShadowMaps#MAX_SHADOWS}). Each light gets a depth cubemap holding distance / radius,
 * rendered one face at a time. The lighting pass looks lights up in {@link RenderContext#pointShadowLights}.
 */
public class PointShadowPass extends RenderPass {
    private static final String VERTEX = """
            #version 330 core
            layout (location = 0) in vec3 aPos;

            uniform mat4 model;
            uniform mat4 lightViewProj;

            out vec3 FragPos;

            void main() {
                vec4 world = model * vec4(aPos, 1.0);
                FragPos = world.xyz;
                gl_Position = lightViewProj * world;
            }
            """;

    private static final String FRAGMENT = """
            #version 330 core
            in vec3 FragPos;

            uniform vec3 lightPos;
            uniform float farPlane;

            void main() {
                // Linear distance, so the lighting pass can compare it with length(fragPos - lightPos).
                gl_FragDepth = length(FragPos - lightPos) / farPlane;
            }
            """;

    /** Look direction and up vector for each cube face, in GL order (+X, -X, +Y, -Y, +Z, -Z). */
    private static final Vector3f[] FACE_DIR = {
            new Vector3f(1, 0, 0), new Vector3f(-1, 0, 0),
            new Vector3f(0, 1, 0), new Vector3f(0, -1, 0),
            new Vector3f(0, 0, 1), new Vector3f(0, 0, -1)
    };
    private static final Vector3f[] FACE_UP = {
            new Vector3f(0, -1, 0), new Vector3f(0, -1, 0),
            new Vector3f(0, 0, 1), new Vector3f(0, 0, -1),
            new Vector3f(0, -1, 0), new Vector3f(0, -1, 0)
    };

    private final Shader shader = new Shader(FRAGMENT, VERTEX);
    private final java.util.List<ShadowShaders.Draw> custom = new java.util.ArrayList<>();
    private final Matrix4f proj = new Matrix4f();
    private final Matrix4f viewProj = new Matrix4f();
    private final Vector3f target = new Vector3f();
    private final Vector3f cameraPos = new Vector3f();

    public PointShadowPass(RenderContext render_context) {
        super(render_context);
        name = "PointShadowPass";
    }

    /** A mesh within a light's range, with its world-space box. */
    private record Caster(Model model, Mesh mesh, Vector3f min, Vector3f max) {}

    private final List<Caster> inRange = new java.util.ArrayList<>();

    // Which light each shadow map holds, and what it was drawn from. A light keeps its map while it stays
    // among the casters, so a static light's map can be reused across frames.
    private final PointLightSource[] slotLight = new PointLightSource[PointShadowMaps.MAX_SHADOWS];
    private final long[] slotSignature = new long[PointShadowMaps.MAX_SHADOWS];
    private final boolean[] slotValid = new boolean[PointShadowMaps.MAX_SHADOWS];
    private PointShadowMaps slotMaps;
    private final redegs.engine.graphics.system.render.ShadowSignature signature = new redegs.engine.graphics.system.render.ShadowSignature();
    private final Culling culling = new Culling();
    private final org.joml.FrustumIntersection faceFrustum = new org.joml.FrustumIntersection();

    @Override
    public void Execute(RenderContext ctx) {
        super.Execute(ctx);
        ctx.pointShadowLights.clear();
        ctx.pointShadowDrawn = ctx.pointShadowTotal = ctx.pointShadowCached = 0;
        if (!ctx.pointShadowsEnabled || ctx.pointShadows == null || ctx.camera == null) return;

        List<PointLightSource> casters = pickCasters(ctx);
        if (casters.isEmpty()) return;

        PointShadowMaps maps = ctx.pointShadows;
        if (maps != slotMaps) {   // new textures (e.g. a resolution change): nothing in them yet
            java.util.Arrays.fill(slotLight, null);
            java.util.Arrays.fill(slotValid, false);
            slotMaps = maps;
        }
        // Lights that had a map keep it; the others take the maps left free.
        int[] slotOf = new int[casters.size()];
        boolean[] taken = new boolean[PointShadowMaps.MAX_SHADOWS];
        for (int i = 0; i < casters.size(); i++) {
            slotOf[i] = -1;
            for (int s = 0; s < slotLight.length; s++) {
                if (slotLight[s] == casters.get(i)) { slotOf[i] = s; taken[s] = true; break; }
            }
        }
        for (int i = 0; i < casters.size(); i++) {
            if (slotOf[i] >= 0) continue;
            for (int s = 0; s < taken.length; s++) {
                if (!taken[s]) {
                    taken[s] = true;
                    slotOf[i] = s;
                    slotLight[s] = casters.get(i);
                    slotValid[s] = false;
                    break;
                }
            }
        }
        // The lighting pass finds a light's map by its index in this list.
        for (int s = 0; s < PointShadowMaps.MAX_SHADOWS; s++) ctx.pointShadowLights.add(null);
        boolean stateSet = false;
        for (int i = 0; i < casters.size(); i++) {
            PointLightSource light = casters.get(i);
            int slot = slotOf[i];
            Vector3f pos = light.position;
            float far = Math.max(light.reach(), 0.1f);   // area lights: range + the shape's size
            float near = Math.min(0.05f, far * 0.5f);

            // Meshes in reach of this light, with their world boxes (tested again per cube face below).
            inRange.clear();
            signature.reset().add(pos).add(far).add(ctx.frustumCulling ? 1 : 0);
            for (Model model : ctx.models) {
                Matrix4f m = model.getModelMatrix();   // updated by the geometry pass this frame
                boolean any = false;
                for (Mesh mesh : model.getMeshes()) {
                    culling.worldBox(mesh, m);
                    if (ctx.frustumCulling && !Culling.boxTouchesSphere(culling.min(), culling.max(), pos, far)) continue;
                    inRange.add(new Caster(model, mesh, new Vector3f(culling.min()), new Vector3f(culling.max())));
                    signature.addMesh(mesh);
                    if (ShadowShaders.animated(mesh)) signature.add(redegs.engine.graphics.ShaderGlobals.frame());
                    any = true;
                }
                if (any) signature.add(m);
            }
            ctx.pointShadowLights.set(slot, light);

            long sig = signature.get();
            if (light.isStatic && slotValid[slot] && slotSignature[slot] == sig) {
                ctx.pointShadowCached++;   // nothing it depends on changed: keep last frame's map
                continue;
            }
            slotSignature[slot] = sig;
            slotValid[slot] = true;

            if (!stateSet) {
                glEnable(GL_DEPTH_TEST);
                glDepthMask(true);
                // Both sides, so one-sided walls and ceilings block light from behind too.
                glDisable(GL_CULL_FACE);
                shader.use();
                stateSet = true;
            }
            proj.setPerspective((float) Math.toRadians(90.0), 1f, near, far);
            shader.setUniform3f("lightPos", pos);
            shader.setUniform1f("farPlane", far);

            for (int face = 0; face < 6; face++) {
                maps.bindFace(slot, face);
                glClear(GL_DEPTH_BUFFER_BIT);

                pos.add(FACE_DIR[face], target);
                proj.lookAt(pos, target, FACE_UP[face], viewProj);
                shader.setUniformMat4("lightViewProj", viewProj);
                faceFrustum.set(viewProj);

                Model current = null;
                custom.clear();
                for (Caster c : inRange) {
                    ctx.pointShadowTotal++;
                    if (ctx.frustumCulling && !faceFrustum.testAab(c.min, c.max)) continue;
                    ctx.pointShadowDrawn++;
                    redegs.engine.graphics.Material mat = ShadowShaders.material(c.mesh);
                    if (mat != null && mat.getShader().pointShadowProgram() != null) {
                        custom.add(new ShadowShaders.Draw(c.model, c.mesh, mat));
                        continue;
                    }
                    if (c.model != current) {
                        current = c.model;
                        shader.setUniformMat4("model", current.getModelMatrix());
                    }
                    c.mesh.DrawNoMaterials(shader);
                }
                if (!custom.isEmpty()) {
                    ShadowShaders.drawPoint(custom, viewProj, pos, far);
                    shader.use();
                }
            }
        }

        if (stateSet) {
            glEnable(GL_CULL_FACE);
            maps.unbind();
        }
    }

    /** Shadow-casting lights, nearest first (by distance to the edge of their range), capped at MAX_SHADOWS. */
    private List<PointLightSource> pickCasters(RenderContext ctx) {
        new Matrix4f(ctx.camera.getView()).invertAffine().getTranslation(cameraPos);

        List<PointLightSource> casters = new ArrayList<>();
        for (PointLightSource l : ctx.lights) {
            if (l.castShadows && l.reach() > 0 && l.intensity > 0) casters.add(l);
        }
        casters.sort(Comparator.comparingDouble(l -> l.position.distance(cameraPos) - l.reach()));
        return casters.size() > PointShadowMaps.MAX_SHADOWS
                ? new ArrayList<>(casters.subList(0, PointShadowMaps.MAX_SHADOWS))
                : casters;
    }
}
