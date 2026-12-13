package redegs;

import org.lwjgl.glfw.GLFWErrorCallback;
import org.lwjgl.glfw.GLFWVidMode;
import org.lwjgl.opengl.GL;
import org.lwjgl.system.MemoryStack;
import redegs.engine.engine.components.Billboard;
import redegs.engine.engine.components.BoundingBox;
import redegs.engine.engine.components.ControllableCamera;
import redegs.engine.engine.events.KeyPressEvent;
import redegs.engine.engine.system.EntitySceneManager;
import redegs.engine.engine.system.Input;
import redegs.engine.engine.system.PerformanceMetricManager;
import redegs.engine.engine.system.component.ComponentBootstrapper;
import redegs.engine.engine.system.scene.Scene;
import redegs.engine.engine.system.scene.SceneLoader;
import redegs.engine.engine.system.script.Script;
import redegs.engine.engine.system.script.ScriptManager;
import redegs.engine.graphics.*;
import redegs.engine.graphics.lights.DirectionalLightSource;
import redegs.engine.graphics.lights.PointLightSource;
import redegs.engine.graphics.pipelines.DeferredPipeline;
import redegs.engine.graphics.system.render.Renderer;
import redegs.engine.physics.Physics;
import redegs.engine.util.GLException;

import java.io.IOException;
import java.nio.IntBuffer;
import java.util.ArrayList;
import java.util.List;

import static org.lwjgl.glfw.Callbacks.glfwFreeCallbacks;
import static org.lwjgl.glfw.GLFW.*;
import static org.lwjgl.opengl.ARBFramebufferSRGB.GL_FRAMEBUFFER_SRGB;
import static org.lwjgl.opengl.GL11.*;
import static org.lwjgl.opengl.GL30C.GL_FRAMEBUFFER;
import static org.lwjgl.opengl.GL30C.glBindFramebuffer;
import static org.lwjgl.opengl.GL43C.GL_DEBUG_OUTPUT;
import static org.lwjgl.opengl.GL43C.GL_DEBUG_OUTPUT_SYNCHRONOUS;
import static org.lwjgl.system.MemoryStack.stackPush;
import static org.lwjgl.system.MemoryUtil.NULL;
import static redegs.engine.util.Debug.glCheckError;

/**
 * The runtime: window, GL context, scene update and rendering. It knows nothing about the editor;
 * tools and games attach as {@link EngineLayer}s.
 *
 * <pre>
 *   Engine.getInstance().addLayer(myLayer).run();
 * </pre>
 */
public class Engine {
    public static final String VERSION = "0.5";

    private static Engine INSTANCE;
    private static long window = NULL;

    private final List<EngineLayer> layers = new ArrayList<>();

    private String title = "Latte " + VERSION;
    private boolean playing = false;
    private boolean renderToScreen = true;

    private int screenWidth = 1280;
    private int screenHeight = 720;

    private double last_time, delta_time;
    private final EntitySceneManager esm = EntitySceneManager.getInstance();
    private static Renderer<DeferredPipeline> renderer;
    private final SceneLoader loader = new SceneLoader();

    // ------------------------------------------------------------------
    // Setup
    // ------------------------------------------------------------------

    public Engine addLayer(EngineLayer layer) {
        layers.add(layer);
        return this;
    }

    public Engine setTitle(String title) {
        this.title = title;
        if (window != NULL) glfwSetWindowTitle(window, title);
        return this;
    }

    public Engine setWindowSize(int width, int height) {
        this.screenWidth = width;
        this.screenHeight = height;
        return this;
    }

    public void run() throws GLException {
        init();
        loop();
        shutdown();
    }

    private void init() throws GLException {
        ComponentBootstrapper.scanAndRegister();
        GLFWErrorCallback.createPrint(System.err).set();

        if (!glfwInit())
            throw new IllegalStateException("Unable to initialize GLFW");

        glfwDefaultWindowHints();
        glfwWindowHint(GLFW_VISIBLE, GLFW_FALSE);
        glfwWindowHint(GLFW_RESIZABLE, GLFW_TRUE);
        glfwWindowHint(GLFW_CONTEXT_VERSION_MAJOR, 3);
        glfwWindowHint(GLFW_CONTEXT_VERSION_MINOR, 3);
        glfwWindowHint(GLFW_OPENGL_DEBUG_CONTEXT, GLFW_TRUE);
        glfwWindowHint(GLFW_OPENGL_PROFILE, GLFW_OPENGL_CORE_PROFILE);
        glfwWindowHint(GLFW_OPENGL_FORWARD_COMPAT, GLFW_TRUE);
        // The renderer outputs sRGB (GL_FRAMEBUFFER_SRGB); ask for a window that can store it.
        glfwWindowHint(GLFW_SRGB_CAPABLE, GLFW_TRUE);

        window = glfwCreateWindow(screenWidth, screenHeight, title, NULL, NULL);
        if (window == NULL)
            throw new RuntimeException("Failed to create the GLFW window");

        try (MemoryStack stack = stackPush()) {
            IntBuffer pWidth = stack.mallocInt(1);
            IntBuffer pHeight = stack.mallocInt(1);
            glfwGetWindowSize(window, pWidth, pHeight);
            GLFWVidMode vidmode = glfwGetVideoMode(glfwGetPrimaryMonitor());
            if (vidmode != null) {
                glfwSetWindowPos(window,
                        (vidmode.width() - pWidth.get(0)) / 2,
                        (vidmode.height() - pHeight.get(0)) / 2);
            }

            // The framebuffer can differ from the window size (HiDPI).
            glfwGetFramebufferSize(window, pWidth, pHeight);
            screenWidth = Math.max(pWidth.get(0), 1);
            screenHeight = Math.max(pHeight.get(0), 1);
        }

        glfwMakeContextCurrent(window);
        glfwSwapInterval(0);
        glfwShowWindow(window);

        glfwSetKeyCallback(window, (w, key, scancode, action, mods) ->
                dispatchKey(new KeyPressEvent(key, scancode, action, mods)));
        glfwSetFramebufferSizeCallback(window, (w, width, height) -> onFramebufferResize(width, height));
        // Mouse for the game (UI layers installed later, like ImGui, chain to these and can keep events).
        glfwSetMouseButtonCallback(window, (w, button, action, mods) -> dispatchMouseButton(button, action));
        glfwSetScrollCallback(window, (w, dx, dy) -> dispatchScroll(dx, dy));
        glfwSetCursorPosCallback(window, (w, x, y) -> Input.onCursor(x, y));
        updateInputViewport();

        GL.createCapabilities();
        redegs.engine.graphics.TextureCache.detectSupport();
        glViewport(0, 0, screenWidth, screenHeight);
        glEnable(GL_DEPTH_TEST);
        glEnable(GL_DEBUG_OUTPUT);
        glEnable(GL_DEBUG_OUTPUT_SYNCHRONOUS);
        glEnable(GL_FRAMEBUFFER_SRGB);
        glEnable(GL_CULL_FACE);

        loader.register(Transform.class);
        loader.register(Cubemap.class);
        loader.register(DirectionalLightSource.class);
        loader.register(ControllableCamera.class);
        loader.register(Camera.class);
        loader.register(Texture.class);
        loader.register(Model.class);
        loader.register(PointLightSource.class);
        loader.register(redegs.engine.graphics.lights.AreaLightSource.class);
        loader.register(Billboard.class);
        loader.register(BoundingBox.class);
        loader.register(Script.class);

        renderer = new Renderer<>(DeferredPipeline::new);
        esm.setRenderer(renderer);
        esm.AddScene(new Scene(), "main");
        renderer.setOffscreen(!renderToScreen);
        renderer.resize(screenWidth, screenHeight);
        renderer.BuildPipeline();

        glCheckError();
        for (EngineLayer layer : layers) {
            layer.onAttach(this);
        }
    }

    private void loop() throws GLException {
        PerformanceMetricManager metrics = PerformanceMetricManager.getInstance();

        while (!glfwWindowShouldClose(window)) {
            calculateDT();
            metrics.tick();
            Input.beginFrame();
            redegs.engine.engine.system.scene.SceneLoading.update();   // a background scene load, if any

            for (EngineLayer layer : layers) {
                layer.onUpdate(delta_time);
            }

            glBindFramebuffer(GL_FRAMEBUFFER, 0);
            glViewport(0, 0, screenWidth, screenHeight);
            glClearColor(0.1f, 0.1f, 0.1f, 0.0f);
            glClear(GL_COLOR_BUFFER_BIT | GL_DEPTH_BUFFER_BIT);

            esm.Execute(delta_time, glfwGetTime());

            for (EngineLayer layer : layers) {
                layer.onRender();
            }

            Input.endFrame();
            glCheckError();
            glfwSwapBuffers(window);
            glfwPollEvents();
        }
    }

    private void shutdown() {
        for (int i = layers.size() - 1; i >= 0; i--) {
            layers.get(i).onDetach();
        }
        glfwFreeCallbacks(window);
        glfwDestroyWindow(window);
        glfwTerminate();
        GLFWErrorCallback callback = glfwSetErrorCallback(null);
        if (callback != null) callback.free();
    }

    private void calculateDT() {
        double current_time = glfwGetTime();
        delta_time = current_time - last_time;
        last_time = current_time;
        if (delta_time > 0.1) {
            delta_time = 0.1;
        }
    }

    private void dispatchMouseButton(int button, int action) {
        for (int i = layers.size() - 1; i >= 0; i--) {
            if (layers.get(i).onMouseButton(button, action)) return;
        }
        if (playing) Input.onMouseButton(button, action);
    }

    private void dispatchScroll(double dx, double dy) {
        for (int i = layers.size() - 1; i >= 0; i--) {
            if (layers.get(i).onScroll(dx, dy)) return;
        }
        if (playing) Input.onScroll(dx, dy);
    }

    /** Rendering to the window: the game's mouse coordinates are the window's (scaled to framebuffer pixels). */
    private void updateInputViewport() {
        if (!renderToScreen || window == NULL) return;
        try (MemoryStack stack = stackPush()) {
            IntBuffer w = stack.mallocInt(1), h = stack.mallocInt(1);
            glfwGetWindowSize(window, w, h);
            Input.setViewport(0, 0, w.get(0), h.get(0), screenWidth, screenHeight);
        }
    }

    private void dispatchKey(KeyPressEvent event) {
        // Top-most layer first; a layer can consume the event (e.g. the editor while typing).
        for (int i = layers.size() - 1; i >= 0; i--) {
            if (layers.get(i).onKey(event)) return;
        }
        if (playing) {
            Input.onKey(event);
            Scene scene = esm.GetScene();
            if (scene != null && scene.camera != null) {
                scene.camera.onKeyPress(event);
            }
        }
    }

    private void onFramebufferResize(int width, int height) {
        if (width <= 0 || height <= 0) return; // minimised
        screenWidth = width;
        screenHeight = height;
        if (renderToScreen) {
            renderer.resize(width, height);
            updateInputViewport();
        }
        for (EngineLayer layer : layers) {
            layer.onResize(width, height);
        }
    }

    // ------------------------------------------------------------------
    // Play state
    // ------------------------------------------------------------------

    /** Starts gameplay in the current scene: scripts build and OnStart runs. */
    public static void beginPlay() {
        getInstance().playing = true;
        ScriptManager.buildAllScripts();
    }

    /** Stops gameplay: scripts stop receiving callbacks. */
    public static void endPlay() {
        ScriptManager.stopAll();
        getInstance().playing = false;
        Input.clear();
        Physics.shutdown();
        if (window != NULL) {
            glfwSetInputMode(window, GLFW_CURSOR, GLFW_CURSOR_NORMAL);
        }
    }

    public static boolean isPlaying() {
        return getInstance().playing;
    }

    // ------------------------------------------------------------------
    // Scenes
    // ------------------------------------------------------------------

    /** Loads a scene file and makes it the current scene. */
    /**
     * Loads a scene and makes it current before returning; the window doesn't redraw meanwhile. Prefer
     * {@link redegs.engine.engine.system.scene.SceneLoading#start}, which loads in the background.
     */
    public static Scene loadScene(String path) throws IOException {
        return redegs.engine.engine.system.scene.SceneLoading.loadNow(path);
    }

    // ------------------------------------------------------------------
    // Rendering target
    // ------------------------------------------------------------------

    /**
     * true (default): the scene renders straight to the window.
     * false: it renders into an offscreen texture (see Renderer.getOutputTexture()) whose size the
     * caller controls with Renderer.resize(); the editor shows it inside a viewport panel.
     */
    public void setRenderToScreen(boolean renderToScreen) {
        this.renderToScreen = renderToScreen;
        if (renderer != null) {
            renderer.setOffscreen(!renderToScreen);
            if (renderToScreen) renderer.resize(screenWidth, screenHeight);
        }
    }

    // ------------------------------------------------------------------
    // Accessors
    // ------------------------------------------------------------------

    public static Engine getInstance() {
        if (INSTANCE == null) {
            INSTANCE = new Engine();
        }
        return INSTANCE;
    }

    public static int getScreenWidth() {
        return getInstance().screenWidth;
    }

    public static int getScreenHeight() {
        return getInstance().screenHeight;
    }

    public static double getDeltaTime() {
        return getInstance().delta_time;
    }

    public static long getWindow() {
        return window;
    }

    public static SceneLoader getSceneLoader() {
        return getInstance().loader;
    }

    public static Renderer<DeferredPipeline> getRenderer() {
        return renderer;
    }

    /** Standalone entry point: an empty window running the engine with no layers. */
    public static void main(String[] args) throws Exception {
        Engine.getInstance().run();
    }
}
