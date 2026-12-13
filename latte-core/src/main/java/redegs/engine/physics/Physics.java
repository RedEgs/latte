package redegs.engine.physics;

import org.joml.Vector3f;
import redegs.Engine;
import redegs.engine.engine.system.scene.Scene;

/**
 * Owns the physics world. Physics only runs while playing: the world is built from the scene's
 * colliders when play starts (or the scene changes) and thrown away when play stops, so the editor
 * never simulates and Stop restores everything exactly.
 */
public final class Physics {
    private static PhysicsWorld world;

    private Physics() {}

    /** The running world, or null when not playing. */
    public static PhysicsWorld world() {
        return world;
    }

    /**
     * Once per rendered frame, before the fixed steps: creates the world when play starts (and destroys
     * it when play stops or the scene changes), and latches input that only lasts one frame.
     */
    public static void beginFrame(Scene scene) {
        if (!Engine.isPlaying() || scene == null) {
            shutdown();
            return;
        }
        if (world == null || world.scene() != scene) {
            shutdown();
            world = new PhysicsWorld(scene);
        }
        world.latchInput();
    }

    /** One fixed step (called 0..n times per frame by the engine, after OnFixedUpdate). */
    public static void step(float dt) {
        if (world != null) world.update(dt);
    }

    /**
     * Once per rendered frame, after the fixed steps: moves physics-driven Transforms between the last
     * two steps ({@code alpha} in 0..1) so motion stays smooth when the frame rate isn't the step rate.
     */
    public static void endFrame(float alpha, int steps) {
        if (world == null) return;
        if (steps > 0) world.clearFrameRequests();
        world.interpolate(alpha);
    }

    public static void shutdown() {
        if (world != null) {
            world.destroy();
            world = null;
        }
    }

    /**
     * Casts a ray and returns the closest hit, or null. Only works while playing.
     *
     * @param ignoreEntity entity to skip (e.g. the shooter's own character), or -1
     */
    public static RaycastHit raycast(Vector3f origin, Vector3f direction, float maxDistance, int ignoreEntity) {
        return world == null ? null : world.raycast(origin, direction, maxDistance, ignoreEntity);
    }

    /** Gravity a new physics world starts with (from the project settings). */
    private static final Vector3f defaultGravity = new Vector3f(0, PhysicsWorld.DEFAULT_GRAVITY, 0);

    public static Vector3f getDefaultGravity() {
        return new Vector3f(defaultGravity);
    }

    public static void setDefaultGravity(Vector3f gravity) {
        defaultGravity.set(gravity);
    }

    public static Vector3f getGravity() {
        return world == null ? new Vector3f(defaultGravity) : world.getGravity();
    }

    public static void setGravity(Vector3f gravity) {
        if (world != null) world.setGravity(gravity);
    }
}
