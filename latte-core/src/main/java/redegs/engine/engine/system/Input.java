package redegs.engine.engine.system;

import redegs.engine.engine.events.KeyPressEvent;

import static org.lwjgl.glfw.GLFW.*;

/**
 * Game keyboard state. Fed by the engine only with key events that reach the game (while playing,
 * and in the editor only while the viewport has focus), so gameplay code never sees keys meant for the UI.
 */
public final class Input {
    private static final boolean[] down = new boolean[GLFW_KEY_LAST + 1];
    private static final boolean[] pressed = new boolean[GLFW_KEY_LAST + 1];

    private Input() {}

    public static void onKey(KeyPressEvent event) {
        int key = event.key;
        if (key < 0 || key > GLFW_KEY_LAST) return;
        if (event.action == GLFW_PRESS) {
            if (!down[key]) pressed[key] = true;
            down[key] = true;
        } else if (event.action == GLFW_RELEASE) {
            down[key] = false;
        }
    }

    /** True while the key is held. */
    public static boolean isKeyDown(int key) {
        return key >= 0 && key <= GLFW_KEY_LAST && down[key];
    }

    /** True for one frame after the key went down. */
    public static boolean wasPressed(int key) {
        return key >= 0 && key <= GLFW_KEY_LAST && pressed[key];
    }

    /** Called by the engine at the end of each frame. */
    public static void endFrame() {
        java.util.Arrays.fill(pressed, false);
    }

    /** Forget everything (e.g. when play stops, so no key stays stuck down). */
    public static void clear() {
        java.util.Arrays.fill(down, false);
        java.util.Arrays.fill(pressed, false);
    }
}
