package redegs.engine.graphics.passes;

import org.joml.Matrix4f;
import org.joml.Vector3f;
import redegs.engine.graphics.Model;
import redegs.engine.graphics.Shader;
import redegs.engine.graphics.buffers.PointShadowMaps;
import redegs.engine.graphics.lights.PointLightSource;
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
    private final Matrix4f proj = new Matrix4f();
    private final Matrix4f viewProj = new Matrix4f();
    private final Vector3f target = new Vector3f();
    private final Vector3f cameraPos = new Vector3f();

    public PointShadowPass(RenderContext render_context) {
        super(render_context);
        name = "PointShadowPass";
    }

    @Override
    public void Execute(RenderContext ctx) {
        super.Execute(ctx);
        ctx.pointShadowLights.clear();
        if (!ctx.pointShadowsEnabled || ctx.pointShadows == null || ctx.camera == null) return;

        List<PointLightSource> casters = pickCasters(ctx);
        if (casters.isEmpty()) return;

        PointShadowMaps maps = ctx.pointShadows;
        glEnable(GL_DEPTH_TEST);
        glDepthMask(true);
        // Both sides, so one-sided walls and ceilings block light from behind too.
        glDisable(GL_CULL_FACE);
        shader.use();

        for (int i = 0; i < casters.size(); i++) {
            PointLightSource light = casters.get(i);
            Vector3f pos = light.position;
            float far = Math.max(light.radius, 0.1f);
            float near = Math.min(0.05f, far * 0.5f);
            proj.setPerspective((float) Math.toRadians(90.0), 1f, near, far);

            shader.setUniform3f("lightPos", pos);
            shader.setUniform1f("farPlane", far);

            for (int face = 0; face < 6; face++) {
                maps.bindFace(i, face);
                glClear(GL_DEPTH_BUFFER_BIT);

                pos.add(FACE_DIR[face], target);
                proj.lookAt(pos, target, FACE_UP[face], viewProj);
                shader.setUniformMat4("lightViewProj", viewProj);

                for (Model model : ctx.models) {
                    model.DrawNoMaterials(shader);
                }
            }
            ctx.pointShadowLights.add(light);
        }

        glEnable(GL_CULL_FACE);
        maps.unbind();
    }

    /** Shadow-casting lights, nearest first (by distance to the edge of their range), capped at MAX_SHADOWS. */
    private List<PointLightSource> pickCasters(RenderContext ctx) {
        new Matrix4f(ctx.camera.getView()).invertAffine().getTranslation(cameraPos);

        List<PointLightSource> casters = new ArrayList<>();
        for (PointLightSource l : ctx.lights) {
            if (l.castShadows && l.radius > 0 && l.intensity > 0) casters.add(l);
        }
        casters.sort(Comparator.comparingDouble(l -> l.position.distance(cameraPos) - l.radius));
        return casters.size() > PointShadowMaps.MAX_SHADOWS
                ? new ArrayList<>(casters.subList(0, PointShadowMaps.MAX_SHADOWS))
                : casters;
    }
}
