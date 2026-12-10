package redegs.engine.graphics.passes;

import org.joml.Vector3f;
import org.lwjgl.system.MemoryStack;
import redegs.engine.graphics.Mesh;
import redegs.engine.graphics.MeshPrimitives;
import redegs.engine.graphics.Shader;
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
            vec3 randomVec = normalize(texture(texNoise, TexCoords * noiseScale).xyz);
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
                occlusion += (sampleDepth >= samplePos.z + bias ? 1.0 : 0.0) * rangeCheck;
            }
            FragColor = 1.0 - occlusion  / 64.0;
        }
        """;

    private static final String BLUR_FRAGMENT = """
        #version 330 core
        out float FragColor;
        in vec2 TexCoords;
        uniform sampler2D ssaoInput;

        // 4x4 box blur: exactly removes the 4x4 noise tile pattern.
        void main() {
            vec2 texel = 1.0 / vec2(textureSize(ssaoInput, 0));
            float result = 0.0;
            for (int x = -2; x < 2; ++x)
                for (int y = -2; y < 2; ++y)
                    result += texture(ssaoInput, TexCoords + vec2(x, y) * texel).r;
            FragColor = result / 16.0;
        }
        """;

    // Same full-screen-quad vertex shader as the lighting pass.
    private final Shader ssaoShader = new Shader(SSAO_FRAGMENT, Shader.VertexShader_lighting);
    private final Shader blurShader = new Shader(BLUR_FRAGMENT, Shader.VertexShader_lighting);
    private final Mesh quad = MeshPrimitives.quadScreen();

    private final List<Vector3f> kernel = new ArrayList<>(KERNEL_SIZE);
    private final int noiseTexture;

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
            // Lighting still samples the blurred target: make it "no occlusion".
            ctx.ssaoBlur.bind();
            glClearColor(1f, 1f, 1f, 1f);
            glClear(GL_COLOR_BUFFER_BIT);
            ctx.ssaoBlur.unbind();
            return;
        }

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
        quad.DrawNoMaterials(ssaoShader);

        // 2. Blur away the noise pattern
        ctx.ssaoBlur.bind();
        glClear(GL_COLOR_BUFFER_BIT);
        blurShader.use();
        ctx.ssao.getColorTexture(0).use(0, blurShader, "ssaoInput");
        quad.DrawNoMaterials(blurShader);
        ctx.ssaoBlur.unbind();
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
