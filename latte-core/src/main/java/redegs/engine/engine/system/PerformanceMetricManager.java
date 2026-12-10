package redegs.engine.engine.system;

import org.lwjgl.glfw.GLFW;

/** Frame timing statistics. Core only records numbers; tools (the editor) decide how to show them. */
public class PerformanceMetricManager {
    private static PerformanceMetricManager INSTANCE;

    private double lastTime = 0;
    private int frameCount = 0;
    private int fps = 0;

    public static final int FRAMETIME_HISTORY_SIZE = 100;
    private final float[] frametimeHistory = new float[FRAMETIME_HISTORY_SIZE];
    private int frametimeOffset = 0;
    private double lastFrameTime = 0;

    public static PerformanceMetricManager getInstance() {
        if (INSTANCE == null) {
            INSTANCE = new PerformanceMetricManager();
        }
        return INSTANCE;
    }

    /** Call once per frame. */
    public void tick() {
        double currentTime = GLFW.glfwGetTime();
        frameCount++;

        if (lastFrameTime > 0) {
            frametimeHistory[frametimeOffset] = (float) ((currentTime - lastFrameTime) * 1000.0);
            frametimeOffset = (frametimeOffset + 1) % FRAMETIME_HISTORY_SIZE;
        }
        lastFrameTime = currentTime;

        if (currentTime - lastTime >= 1.0) {
            fps = frameCount;
            frameCount = 0;
            lastTime = currentTime;
        }
    }

    public int getFps() {
        return fps;
    }

    /** Circular buffer of frame times in milliseconds; read from {@link #getFrametimeOffset()}. */
    public float[] getFrametimeHistory() {
        return frametimeHistory;
    }

    public int getFrametimeOffset() {
        return frametimeOffset;
    }

    public float getLastFrametime() {
        return frametimeHistory[(frametimeOffset - 1 + FRAMETIME_HISTORY_SIZE) % FRAMETIME_HISTORY_SIZE];
    }
}
