package redegs.engine.engine.system;

import redegs.engine.engine.events.KeyPressEvent;

import java.util.ArrayList;
import java.util.List;

import static org.lwjgl.glfw.GLFW.*;

/**
 * Game keyboard and mouse state. Fed by the engine only with events that reach the game (while playing,
 * and in the editor only while the viewport has focus / is under the mouse), so gameplay code never sees
 * input meant for the UI.
 *
 * Mouse positions are in game pixels: (0, 0) is the top-left of the game's image, whether that is the
 * whole window or the editor's viewport.
 */
public final class Input {
    private static final boolean[] down = new boolean[GLFW_KEY_LAST + 1];
    private static final boolean[] pressed = new boolean[GLFW_KEY_LAST + 1];
    private static final int BUTTONS = GLFW_MOUSE_BUTTON_LAST + 1;
    private static final boolean[] mouseDown = new boolean[BUTTONS];
    private static final boolean[] mousePressed = new boolean[BUTTONS];
    private static final boolean[] mouseReleased = new boolean[BUTTONS];
    private static double mouseX, mouseY, lastMouseX, lastMouseY, deltaX, deltaY, scrollX, scrollY;
    private static boolean mouseKnown;

    /** Where the game's image is, in window coordinates, and its size in game pixels. */
    private static float viewX, viewY, viewW = -1, viewH = -1, gameW = 1, gameH = 1;

    /** An input event, kept until scripts have been told about it (see ScriptManager). */
    public record Event(Type type, int code, double x, double y) {}
    public enum Type { KEY_PRESSED, KEY_RELEASED, MOUSE_DOWN, MOUSE_UP, SCROLL }
    private static final List<Event> events = new ArrayList<>();

    private Input() {}

    public static void onKey(KeyPressEvent event) {
        int key = event.key;
        if (key < 0 || key > GLFW_KEY_LAST) return;
        if (event.action == GLFW_PRESS) {
            if (!down[key]) pressed[key] = true;
            down[key] = true;
            events.add(new Event(Type.KEY_PRESSED, key, 0, 0));
        } else if (event.action == GLFW_RELEASE) {
            down[key] = false;
            events.add(new Event(Type.KEY_RELEASED, key, 0, 0));
        }
    }

    /** A mouse button changed (window coordinates come from the last cursor position). */
    public static void onMouseButton(int button, int action) {
        if (button < 0 || button >= BUTTONS) return;
        if (action == GLFW_PRESS) {
            if (!mouseDown[button]) mousePressed[button] = true;
            mouseDown[button] = true;
            events.add(new Event(Type.MOUSE_DOWN, button, mouseX, mouseY));
        } else if (action == GLFW_RELEASE) {
            if (mouseDown[button]) mouseReleased[button] = true;
            mouseDown[button] = false;
            events.add(new Event(Type.MOUSE_UP, button, mouseX, mouseY));
        }
    }

    public static void onScroll(double dx, double dy) {
        scrollX += dx;
        scrollY += dy;
        events.add(new Event(Type.SCROLL, 0, dx, dy));
    }

    /** The cursor moved, in window coordinates. Always tracked, so the position is right when play starts. */
    public static void onCursor(double windowX, double windowY) {
        double w = viewW > 0 ? viewW : gameW, h = viewH > 0 ? viewH : gameH;
        mouseX = (windowX - viewX) * gameW / Math.max(w, 1);
        mouseY = (windowY - viewY) * gameH / Math.max(h, 1);
        if (!mouseKnown) {
            lastMouseX = mouseX;
            lastMouseY = mouseY;
            mouseKnown = true;
        }
    }

    /**
     * Where the game image is drawn, in window coordinates, and how many game pixels it has. The standalone
     * game is the whole window; the editor's viewport is a panel inside it.
     */
    public static void setViewport(float x, float y, float width, float height, int gameWidth, int gameHeight) {
        viewX = x;
        viewY = y;
        viewW = width;
        viewH = height;
        gameW = Math.max(gameWidth, 1);
        gameH = Math.max(gameHeight, 1);
    }

    /** True while the key is held. */
    public static boolean isKeyDown(int key) {
        return key >= 0 && key <= GLFW_KEY_LAST && down[key];
    }

    /** True for one frame after the key went down. */
    public static boolean wasPressed(int key) {
        return key >= 0 && key <= GLFW_KEY_LAST && pressed[key];
    }

    public static boolean isMouseDown(int button) {
        return button >= 0 && button < BUTTONS && mouseDown[button];
    }

    /** True for one frame after the button went down. */
    public static boolean wasMousePressed(int button) {
        return button >= 0 && button < BUTTONS && mousePressed[button];
    }

    /** True for one frame after the button came up. */
    public static boolean wasMouseReleased(int button) {
        return button >= 0 && button < BUTTONS && mouseReleased[button];
    }

    public static double mouseX() { return mouseX; }
    public static double mouseY() { return mouseY; }
    /** How far the mouse moved since the last frame, in game pixels. */
    public static double mouseDeltaX() { return deltaX; }
    public static double mouseDeltaY() { return deltaY; }
    /** Wheel movement this frame (y: up is positive). */
    public static double scrollX() { return scrollX; }
    public static double scrollY() { return scrollY; }
    public static int gameWidth() { return (int) gameW; }
    public static int gameHeight() { return (int) gameH; }

    /** True if the cursor is over the game image. */
    public static boolean mouseInside() {
        return mouseX >= 0 && mouseY >= 0 && mouseX < gameW && mouseY < gameH;
    }

    /** Events since the scripts were last told; they take them once per frame. */
    public static List<Event> takeEvents() {
        if (events.isEmpty()) return List.of();
        List<Event> copy = new ArrayList<>(events);
        events.clear();
        return copy;
    }

    /** Called by the engine at the start of each frame's update, after events were polled. */
    public static void beginFrame() {
        deltaX = mouseX - lastMouseX;
        deltaY = mouseY - lastMouseY;
        lastMouseX = mouseX;
        lastMouseY = mouseY;
    }

    /** Called by the engine at the end of each frame. */
    public static void endFrame() {
        java.util.Arrays.fill(pressed, false);
        java.util.Arrays.fill(mousePressed, false);
        java.util.Arrays.fill(mouseReleased, false);
        scrollX = scrollY = 0;
    }

    /** Forget everything (e.g. when play stops, so no key stays stuck down). */
    public static void clear() {
        java.util.Arrays.fill(down, false);
        java.util.Arrays.fill(pressed, false);
        java.util.Arrays.fill(mouseDown, false);
        java.util.Arrays.fill(mousePressed, false);
        java.util.Arrays.fill(mouseReleased, false);
        scrollX = scrollY = deltaX = deltaY = 0;
        events.clear();
    }
}
