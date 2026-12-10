package redegs.engine.physics;

import org.joml.Vector3f;

/**
 * Result of {@link Physics#raycast}.
 *
 * @param entity   entity whose collider (or character) was hit
 * @param point    world-space hit point
 * @param normal   world-space surface normal at the hit point
 * @param distance distance from the ray origin
 */
public record RaycastHit(int entity, Vector3f point, Vector3f normal, float distance) {}
