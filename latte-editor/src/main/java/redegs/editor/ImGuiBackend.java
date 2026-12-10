package redegs.editor;

import imgui.ImGui;
import imgui.ImGuiIO;
import imgui.extension.imguizmo.ImGuizmo;
import imgui.flag.ImGuiConfigFlags;
import imgui.gl3.ImGuiImplGl3;
import imgui.glfw.ImGuiImplGlfw;
import redegs.Engine;

import static org.lwjgl.opengl.ARBFramebufferSRGB.GL_FRAMEBUFFER_SRGB;
import static org.lwjgl.opengl.GL11.*;
import static org.lwjgl.opengl.GL30C.GL_FRAMEBUFFER;
import static org.lwjgl.opengl.GL30C.glBindFramebuffer;

/** Owns the Dear ImGui context and its GLFW/OpenGL backends. Only the editor uses ImGui. */
final class ImGuiBackend {
    private final ImGuiImplGlfw glfw = new ImGuiImplGlfw();
    private final ImGuiImplGl3 gl3 = new ImGuiImplGl3();
    static final String INI_FILE = "editor.ini";
    private boolean firstRun;

    /** True when no saved layout existed at startup. */
    boolean isFirstRun() {
        return firstRun;
    }

    void init(long window) {
        ImGui.createContext();

        ImGuiIO io = ImGui.getIO();
        io.addConfigFlags(ImGuiConfigFlags.DockingEnable);
        io.addConfigFlags(ImGuiConfigFlags.NavEnableKeyboard);
        // Editor window layout. If it doesn't exist yet the editor builds its default layout.
        firstRun = !java.nio.file.Files.exists(java.nio.file.Path.of(INI_FILE));
        io.setIniFilename(INI_FILE);

        // Installs ImGui's GLFW callbacks; they chain to the engine's key callback set before this.
        glfw.init(window, true);
        gl3.init("#version 330");

        ImGui.styleColorsDark();
    }

    void beginFrame() {
        glfw.newFrame();
        gl3.newFrame();
        ImGui.newFrame();
        ImGuizmo.beginFrame();
    }

    void endFrame() {
        ImGui.render();

        // The scene may have left its own framebuffer bound; the UI draws to the window.
        glBindFramebuffer(GL_FRAMEBUFFER, 0);
        glViewport(0, 0, Engine.getScreenWidth(), Engine.getScreenHeight());
        // ImGui colours are already sRGB-encoded, and the viewport texture is shown as stored.
        glDisable(GL_FRAMEBUFFER_SRGB);
        gl3.renderDrawData(ImGui.getDrawData());
        glEnable(GL_FRAMEBUFFER_SRGB);
    }

    void dispose() {
        gl3.shutdown();
        glfw.shutdown();
        ImGui.destroyContext();
    }
}
