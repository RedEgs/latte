package redegs.engine.graphics.buffers;

import redegs.engine.graphics.Shader;

import static org.lwjgl.opengl.GL11C.*;
import static org.lwjgl.opengl.GL12C.GL_CLAMP_TO_EDGE;
import static org.lwjgl.opengl.GL12C.GL_TEXTURE_WRAP_R;
import static org.lwjgl.opengl.GL13C.*;
import static org.lwjgl.opengl.GL14C.GL_TEXTURE_COMPARE_FUNC;
import static org.lwjgl.opengl.GL14C.GL_TEXTURE_COMPARE_MODE;
import static org.lwjgl.opengl.GL30C.*;
import static org.lwjgl.opengl.GL32C.GL_TEXTURE_CUBE_MAP_SEAMLESS;

/**
 * A fixed set of depth cubemaps for point-light shadows, plus the framebuffer used to render into them.
 * Each texel stores the distance from the light divided by the light's radius (see the point shadow shader),
 * and the textures use hardware depth comparison so the lighting shader samples them as samplerCubeShadow.
 */
public class PointShadowMaps {
    /** Point lights that can cast shadows at the same time (the closest ones to the camera). */
    public static final int MAX_SHADOWS = 4;

    private final int size;
    private final int fbo;
    private final int[] textures = new int[MAX_SHADOWS];

    public PointShadowMaps(int size) {
        this.size = size;
        glEnable(GL_TEXTURE_CUBE_MAP_SEAMLESS); // filter across cube faces (no seams in the soft edge)

        for (int i = 0; i < MAX_SHADOWS; i++) {
            int tex = glGenTextures();
            glBindTexture(GL_TEXTURE_CUBE_MAP, tex);
            for (int face = 0; face < 6; face++) {
                glTexImage2D(GL_TEXTURE_CUBE_MAP_POSITIVE_X + face, 0, GL_DEPTH_COMPONENT32F,
                        size, size, 0, GL_DEPTH_COMPONENT, GL_FLOAT, (java.nio.ByteBuffer) null);
            }
            glTexParameteri(GL_TEXTURE_CUBE_MAP, GL_TEXTURE_MIN_FILTER, GL_LINEAR);
            glTexParameteri(GL_TEXTURE_CUBE_MAP, GL_TEXTURE_MAG_FILTER, GL_LINEAR);
            glTexParameteri(GL_TEXTURE_CUBE_MAP, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE);
            glTexParameteri(GL_TEXTURE_CUBE_MAP, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE);
            glTexParameteri(GL_TEXTURE_CUBE_MAP, GL_TEXTURE_WRAP_R, GL_CLAMP_TO_EDGE);
            // Hardware comparison: texture() returns the lit fraction with 2x2 bilinear PCF for free.
            glTexParameteri(GL_TEXTURE_CUBE_MAP, GL_TEXTURE_COMPARE_MODE, GL_COMPARE_REF_TO_TEXTURE);
            glTexParameteri(GL_TEXTURE_CUBE_MAP, GL_TEXTURE_COMPARE_FUNC, GL_LEQUAL);
            textures[i] = tex;
        }
        glBindTexture(GL_TEXTURE_CUBE_MAP, 0);

        fbo = glGenFramebuffers();
        glBindFramebuffer(GL_FRAMEBUFFER, fbo);
        glFramebufferTexture2D(GL_FRAMEBUFFER, GL_DEPTH_ATTACHMENT, GL_TEXTURE_CUBE_MAP_POSITIVE_X, textures[0], 0);
        glDrawBuffer(GL_NONE);
        glReadBuffer(GL_NONE);
        int status = glCheckFramebufferStatus(GL_FRAMEBUFFER);
        if (status != GL_FRAMEBUFFER_COMPLETE) {
            System.err.println("(PointShadowMaps) Framebuffer incomplete: 0x" + Integer.toHexString(status));
        }
        glBindFramebuffer(GL_FRAMEBUFFER, 0);
    }

    public int getSize() {
        return size;
    }

    /** Binds the framebuffer with one face of one shadow map as its depth target. */
    public void bindFace(int shadow, int face) {
        glBindFramebuffer(GL_FRAMEBUFFER, fbo);
        glFramebufferTexture2D(GL_FRAMEBUFFER, GL_DEPTH_ATTACHMENT, GL_TEXTURE_CUBE_MAP_POSITIVE_X + face, textures[shadow], 0);
        glViewport(0, 0, size, size);
    }

    public void unbind() {
        glBindFramebuffer(GL_FRAMEBUFFER, 0);
    }

    /**
     * Binds every shadow map to consecutive texture units starting at {@code firstUnit}, as
     * {@code uniformName[0..MAX_SHADOWS-1]}. All of them are always bound (even unused ones) so no
     * samplerCubeShadow in the shader is ever left pointing at a 2D texture.
     */
    public void bindForSampling(Shader shader, String uniformName, int firstUnit) {
        for (int i = 0; i < MAX_SHADOWS; i++) {
            glActiveTexture(GL_TEXTURE0 + firstUnit + i);
            glBindTexture(GL_TEXTURE_CUBE_MAP, textures[i]);
            shader.setUniform1i(uniformName + "[" + i + "]", firstUnit + i);
        }
        glActiveTexture(GL_TEXTURE0);
    }

    public void destroy() {
        glDeleteFramebuffers(fbo);
        for (int t : textures) glDeleteTextures(t);
    }
}
