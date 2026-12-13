package redegs;

import redegs.engine.engine.events.KeyPressEvent;

/**
 * Something that plugs into the engine loop without the engine knowing about it:
 * the editor is one layer, the standalone game launcher is another.
 *
 * Per frame: onUpdate -> (scene update + render) -> onRender -> swap buffers.
 */
public interface EngineLayer {
    /** Called once, after the window, GL context and renderer exist. */
    default void onAttach(Engine engine) {}

    /** Before the scene updates and renders. */
    default void onUpdate(double deltaTime) {}

    /** After the scene has rendered (e.g. draw UI on top of it). */
    default void onRender() {}

    /** Return true to consume the event so lower layers and the game don't see it. */
    default boolean onKey(KeyPressEvent event) { return false; }

    /** A mouse button (GLFW action). Return true to keep it from the game (e.g. the click was on the UI). */
    default boolean onMouseButton(int button, int action) { return false; }

    /** Mouse wheel. Return true to keep it from the game. */
    default boolean onScroll(double dx, double dy) { return false; }

    /** The window's framebuffer changed size (never called with 0, e.g. while minimised). */
    default void onResize(int width, int height) {}

    /** Called once when the engine shuts down. */
    default void onDetach() {}
}
