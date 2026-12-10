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

    /** Called once per frame by the engine, after scripts and components have updated. */
    public static void update(Scene scene, float dt) {
        if (!Engine.isPlaying() || scene == null) {
            shutdown();
            return;
        }
        if (world == null || world.scene() != scene) {
            shutdown();
            world = new PhysicsWorld(scene);
        }
        world.update(dt);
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

    public static Vector3f getGravity() {
        return world == null ? new Vector3f(0, PhysicsWorld.DEFAULT_GRAVITY, 0) : world.getGravity();
    }

    public static void setGravity(Vector3f gravity) {
        if (world != null) world.setGravity(gravity);
    }
}
