package redegs.engine.graphics.passes;

import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.lwjgl.system.MemoryStack;
import redegs.engine.graphics.Mesh;
import redegs.engine.graphics.MeshPrimitives;
import redegs.engine.graphics.Shader;
import redegs.engine.graphics.Texture;
import redegs.engine.graphics.buffers.FrameBuffer;
import redegs.engine.graphics.system.render.RenderContext;
import redegs.engine.graphics.system.render.RenderPass;

import java.nio.FloatBuffer;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import static org.lwjgl.opengl.GL30C.*;

/**
 * Screen-space ambient occlusion. Reads the G-buffer, writes an occlusion factor (1 = open, 0 = fully
 * occluded) to {@code ctx.ssao}, then blurs it into {@code ctx.ssaoBlur}, which the lighting pass
 * multiplies into the ambient term.
 */
public class SSAOPass extends RenderPass {
    private static final int KERNEL_SIZE = 64;
    private static final int NOISE_SIZE = 4;

    private static final String SSAO_FRAGMENT = """
        #version 330 core
        out float FragColor;
        in vec2 TexCoords;

        uniform sampler2D gPosition;   // world space
        uniform sampler2D gNormal;     // world space, geometric (smooth vertex) normal
        uniform sampler2D texNoise;

        uniform vec3 samples[64];
        uniform mat4 projection;
        uniform mat4 view;
        uniform vec2 noiseScale;       // viewport size / noise size
        uniform float radius;
        uniform float bias;
        uniform float screenHeight;
        uniform vec2 frameRotation;    // (cos, sin): turns the noise each frame for the temporal filter

        // Pixels where no geometry was drawn hold the clear colour, not a unit normal.
        bool hasGeometry(vec2 uv) {
            vec3 n = texture(gNormal, uv).xyz;
            return dot(n, n) > 0.5;
        }

        void main() {
            if (!hasGeometry(TexCoords)) { FragColor = 1.0; return; }

            // The G-buffer is in world space; SSAO works in view space.
            vec3 fragPos = (view * vec4(texture(gPosition, TexCoords).xyz, 1.0)).xyz;
            vec3 normal  = normalize(mat3(view) * texture(gNormal, TexCoords).xyz);
            

            // Random rotation around the normal (tiled noise) -> TBN basis for the hemisphere.
            vec3 randomVec = texture(texNoise, TexCoords * noiseScale).xyz;
            randomVec.xy = mat2(frameRotation.x, frameRotation.y, -frameRotation.y, frameRotation.x) * randomVec.xy;
            randomVec = normalize(randomVec);
            vec3 tangent   = normalize(randomVec - normal * dot(randomVec, normal));
            vec3 bitangent = cross(normal, tangent);
            mat3 TBN       = mat3(tangent, bitangent, normal);

            float occlusion = 0.0;
            for (int i = 0; i < 64; ++i) {
                vec3 samplePos = fragPos + TBN * samples[i] * radius;

                // Project the sample to find where it lands on screen.
                vec4 offset = projection * vec4(samplePos, 1.0);
                offset.xyz  = offset.xyz / offset.w * 0.5 + 0.5;
                if (offset.x < 0.0 || offset.x > 1.0 || offset.y < 0.0 || offset.y > 1.0) continue;
                if (!hasGeometry(offset.xy)) continue;

                float sampleDepth = (view * vec4(texture(gPosition, offset.xy).xyz, 1.0)).z;
                // Ignore geometry far in front of the sample (avoids dark halos around edges).
                float rangeCheck = smoothstep(0.0, 1.0, radius / abs(fragPos.z - sampleDepth));
                float b = bias * (1.0 + 0.05 * -fragPos.z);
                occlusion += (sampleDepth >= samplePos.z + b ? 1.0 : 0.0) * rangeCheck;
            }
            float ao = occlusion / 64.0;
            // How many pixels the sampling radius covers at this depth.
            float radiusPx = radius * projection[1][1] / -fragPos.z * 0.5 * screenHeight;
            ao *= smoothstep(2.0, 8.0, radiusPx);       // gone below 2 px, full strength from 8 px
            FragColor = 1.0 - ao;
        }
        """;

    private static final String BLUR_FRAGMENT = """
        #version 330 core
        out float FragColor;
        in vec2 TexCoords;
        uniform sampler2D ssaoInput;
        uniform sampler2D gPosition;
        uniform mat4 view;
        
        float viewZ(vec2 uv) { return (view * vec4(texture(gPosition, uv).xyz, 1.0)).z; }


        void main() {
            vec2 texel = 1.0 / vec2(textureSize(ssaoInput, 0));
            float zc = viewZ(TexCoords);
            float sum = 0.0, wsum = 0.0;
            for (int x = -2; x < 2; ++x)
              for (int y = -2; y < 2; ++y) {
                  vec2 uv = TexCoords + vec2(x, y) * texel;
                  // Taps more than ~5% farther or nearer than the centre count for nothing.
                  float w = max(0.0, 1.0 - abs(viewZ(uv) - zc) / (0.05 * abs(zc)));
                  sum  += texture(ssaoInput, uv).r * w;
                  wsum += w;
              }
            FragColor = wsum > 0.0 ? sum / wsum : texture(ssaoInput, TexCoords).r;
        }
        """;

    /**
     * Temporal filter: blends this frame's AO with last frame's, found by reprojecting the pixel's world
     * position with last frame's camera. The history also stores each pixel's world position, so history
     * from a different surface (disocclusion, moving objects) is detected and thrown away.
     */
    private static final String TEMPORAL_FRAGMENT = """
        #version 330 core
        out vec4 FragColor;            // r = AO, gba = world position (for next frame's check)
        in vec2 TexCoords;
        uniform sampler2D aoCurrent;   // this frame, blurred
        uniform sampler2D aoHistory;   // last frame's output
        uniform sampler2D gPosition;
        uniform mat4 prevViewProj;
        uniform vec3 cameraPos;
        uniform float blend;           // weight of the new frame
        uniform int historyValid;

        void main() {
            vec3 world = texture(gPosition, TexCoords).xyz;
            float current = texture(aoCurrent, TexCoords).r;
            float result = current;

            if (historyValid == 1) {
                vec4 prev = prevViewProj * vec4(world, 1.0);
                if (prev.w > 0.0) {
                    vec2 uv = prev.xy / prev.w * 0.5 + 0.5;
                    if (all(greaterThanEqual(uv, vec2(0.0))) && all(lessThanEqual(uv, vec2(1.0)))) {
                        vec4 h = texture(aoHistory, uv);
                        // Same surface as last frame? Tolerance grows with distance (less precision far away).
                        float tolerance = 0.05 + 0.01 * distance(world, cameraPos);
                        if (distance(h.gba, world) < tolerance) result = mix(h.r, current, blend);
                    }
                }
            }
            FragColor = vec4(result, world);
        }
        """;

    // Same full-screen-quad vertex shader as the lighting pass.
    private final Shader ssaoShader = new Shader(SSAO_FRAGMENT, Shader.VertexShader_lighting);
    private final Shader blurShader = new Shader(BLUR_FRAGMENT, Shader.VertexShader_lighting);
    private final Shader temporalShader = new Shader(TEMPORAL_FRAGMENT, Shader.VertexShader_lighting);
    private final Mesh quad = MeshPrimitives.quadScreen();

    private final List<Vector3f> kernel = new ArrayList<>(KERNEL_SIZE);
    private final int noiseTexture;

    /** Two RGBA32F targets, swapped each frame: one is written, the other is last frame's history. */
    private final FrameBuffer[] history = new FrameBuffer[2];
    private int current = 0;
    private boolean historyValid = false;
    private int frame = 0;
    private final Matrix4f prevViewProj = new Matrix4f();
    private final Matrix4f viewProj = new Matrix4f();

    public SSAOPass(RenderContext render_context) {
        super(render_context);
        name = "SSAOPass";

        // Fixed seed: the same kernel every run.
        Random random = new Random(0);
        generateSampleKernel(random);
        noiseTexture = generateNoiseTexture(random);

        // The kernel never changes, so upload it once.
        ssaoShader.use();
        for (int i = 0; i < KERNEL_SIZE; i++) {
            ssaoShader.setUniform3f("samples[" + i + "]", kernel.get(i));
        }
    }

    @Override
    public void Execute(RenderContext ctx) {
        super.Execute(ctx);

        if (!ctx.ssaoEnabled) {
            // Lighting still samples the AO: make it "no occlusion".
            ctx.ssaoBlur.bind();
            glClearColor(1f, 1f, 1f, 1f);
            glClear(GL_COLOR_BUFFER_BIT);
            ctx.ssaoBlur.unbind();
            ctx.ssaoResult = ctx.ssaoBlur.getColorTexture(0);
            historyValid = false;
            return;
        }
        frame++;
        // Golden-angle steps: every frame samples new directions, evenly spread over time.
        double angle = ctx.ssaoTemporal && ctx.ssaoTemporalJitter ? frame * 2.399963 : 0.0;

        // 1. Raw occlusion
        ctx.ssao.bind(); // also sets the viewport
        glClearColor(1f, 1f, 1f, 1f);
        glClear(GL_COLOR_BUFFER_BIT);

        ssaoShader.use(); // the program must be bound before its uniforms are set
        ctx.gbuffer.getColorTexture(0).use(0, ssaoShader, "gPosition");
        // The geometric normal: normal-map detail would make the sampling hemisphere (and the AO) shimmer.
        ctx.gbuffer.getColorTexture(3).use(1, ssaoShader, "gNormal");
        glActiveTexture(GL_TEXTURE2);
        glBindTexture(GL_TEXTURE_2D, noiseTexture);
        ssaoShader.setUniform1i("texNoise", 2);
        ssaoShader.setUniformMat4("projection", ctx.camera.getProjection());
        ssaoShader.setUniformMat4("view", ctx.camera.getView());
        ssaoShader.setUniform2f("noiseScale", (float) ctx.width / NOISE_SIZE, (float) ctx.height / NOISE_SIZE);
        ssaoShader.setUniform1f("radius", ctx.ssaoRadius);
        ssaoShader.setUniform1f("bias", ctx.ssaoBias);
        ssaoShader.setUniform1f("screenHeight", ctx.height);
        ssaoShader.setUniform2f("frameRotation", (float) Math.cos(angle), (float) Math.sin(angle));
        quad.DrawNoMaterials(ssaoShader);

        // 2. Blur away the noise pattern
        ctx.ssaoBlur.bind();
        glClear(GL_COLOR_BUFFER_BIT);
        blurShader.use();
        ctx.ssao.getColorTexture(0).use(0, blurShader, "ssaoInput");
        ctx.gbuffer.getColorTexture(0).use(1, blurShader, "gPosition");
        blurShader.setUniformMat4("view", ctx.camera.getView());
        quad.DrawNoMaterials(blurShader);
        ctx.ssaoBlur.unbind();

        // 3. Temporal filter
        if (!ctx.ssaoTemporal) {
            ctx.ssaoResult = ctx.ssaoBlur.getColorTexture(0);
            historyValid = false;
            return;
        }
        ensureHistory(ctx.width, ctx.height);
        FrameBuffer out = history[current], prev = history[1 - current];
        viewProj.set(ctx.camera.getProjection()).mul(ctx.camera.getView());

        out.bind();
        temporalShader.use();
        ctx.ssaoBlur.getColorTexture(0).use(0, temporalShader, "aoCurrent");
        prev.getColorTexture(0).use(1, temporalShader, "aoHistory");
        ctx.gbuffer.getColorTexture(0).use(2, temporalShader, "gPosition");
        temporalShader.setUniformMat4("prevViewProj", prevViewProj);
        temporalShader.setUniform3f("cameraPos", new Matrix4f(ctx.camera.getView()).invertAffine().getTranslation(new Vector3f()));
        temporalShader.setUniform1f("blend", Math.max(0.01f, Math.min(1f, ctx.ssaoTemporalBlend)));
        temporalShader.setUniform1i("historyValid", historyValid ? 1 : 0);
        quad.DrawNoMaterials(temporalShader);
        out.unbind();

        ctx.ssaoResult = out.getColorTexture(0);
        prevViewProj.set(viewProj);
        historyValid = true;
        current = 1 - current;
    }

    /** (Re)creates the history targets at the render size; a resize throws the history away. */
    private void ensureHistory(int width, int height) {
        if (history[0] != null && history[0].getWidth() == width && history[0].getHeight() == height) return;
        for (int i = 0; i < 2; i++) {
            if (history[i] != null) history[i].destroyWithAttachments();
            // POSITION = RGBA32F with nearest filtering: full precision for the stored world position.
            history[i] = new FrameBuffer(width, height);
            history[i].addColorAttachment(new Texture(width, height, Texture.AttachmentType.POSITION));
            history[i].completeAttachments();
            history[i].validate();
        }
        historyValid = false;
    }

    /** Samples in a hemisphere around +Z (tangent space), denser near the centre. */
    private void generateSampleKernel(Random random) {
        for (int i = 0; i < KERNEL_SIZE; i++) {
            Vector3f sample = new Vector3f(
                    random.nextFloat() * 2f - 1f,
                    random.nextFloat() * 2f - 1f,
                    random.nextFloat());
            sample.normalize().mul(random.nextFloat());

            float scale = (float) i / KERNEL_SIZE;
            sample.mul(lerp(0.1f, 1.0f, scale * scale));
            kernel.add(sample);
        }
    }

    /** 4x4 random rotations around Z, tiled over the screen. */
    private static int generateNoiseTexture(Random random) {
        int id = glGenTextures();
        try (MemoryStack stack = MemoryStack.stackPush()) {
            FloatBuffer noise = stack.mallocFloat(NOISE_SIZE * NOISE_SIZE * 3);
            for (int i = 0; i < NOISE_SIZE * NOISE_SIZE; i++) {
                noise.put(random.nextFloat() * 2f - 1f)
                     .put(random.nextFloat() * 2f - 1f)
                     .put(0f);
            }
            noise.flip();

            glBindTexture(GL_TEXTURE_2D, id);
            glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA32F, NOISE_SIZE, NOISE_SIZE, 0, GL_RGB, GL_FLOAT, noise);
        }
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_NEAREST);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_NEAREST);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_REPEAT);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_REPEAT);
        glBindTexture(GL_TEXTURE_2D, 0);
        return id;
    }

    private static float lerp(float a, float b, float f) {
        return a + f * (b - a);
    }
}
