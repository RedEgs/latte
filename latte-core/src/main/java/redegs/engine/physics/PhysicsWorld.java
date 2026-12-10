package redegs.engine.physics;

import com.github.stephengold.joltjni.*;
import com.github.stephengold.joltjni.enumerate.EActivation;
import com.github.stephengold.joltjni.enumerate.EAllowedDofs;
import com.github.stephengold.joltjni.enumerate.EGroundState;
import com.github.stephengold.joltjni.enumerate.EMotionQuality;
import com.github.stephengold.joltjni.enumerate.EMotionType;
import com.github.stephengold.joltjni.enumerate.EOverrideMassProperties;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import redegs.engine.engine.components.ControllableCamera;
import redegs.engine.engine.system.Input;
import redegs.engine.engine.system.scene.Scene;
import redegs.engine.graphics.Mesh;
import redegs.engine.graphics.Model;
import redegs.engine.graphics.Transform;
import redegs.engine.graphics.Vertex;

import java.nio.FloatBuffer;
import java.nio.IntBuffer;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.lwjgl.glfw.GLFW.*;

/**
 * A Jolt physics system built from one scene's Collider / RigidBody / CharacterController components.
 * Bodies are created lazily as components appear, rebuilt when their settings change, and removed
 * when their component goes away, so scripts can add and remove physics objects at runtime.
 */
public class PhysicsWorld {
    static final float DEFAULT_GRAVITY = -9.81f;

    // Object layers: static things never need to be tested against each other.
    static final int LAYER_STATIC = 0;
    static final int LAYER_MOVING = 1;
    private static final int NUM_LAYERS = 2;
    private static final int BP_STATIC = 0;
    private static final int BP_MOVING = 1;
    private static final int NUM_BP_LAYERS = 2;

    private static final int MAX_BODIES = 10_240;
    private static final int MAX_BODY_PAIRS = 65_536;
    private static final int MAX_CONTACTS = 10_240;
    private static final float MAX_STEP = 1f / 60f;

    private final Scene scene;
    // Jolt objects referenced natively by the system: keep the Java wrappers alive as long as it is.
    private final BroadPhaseLayerInterfaceTable broadPhaseLayers;
    private final ObjectLayerPairFilterTable layerPairs;
    private final ObjectVsBroadPhaseLayerFilterTable objectVsBroadPhase;
    private final PhysicsSystem system;
    private final TempAllocatorImpl tempAllocator;
    private final JobSystemThreadPool jobSystem;
    private final BodyInterface bodies;

    private final BroadPhaseLayerFilter movingBroadPhaseFilter;
    private final ObjectLayerFilter movingLayerFilter;
    private final BodyFilter anyBody = new BodyFilter();
    private final ShapeFilter anyShape = new ShapeFilter();
    private final ExtendedUpdateSettings characterUpdate = new ExtendedUpdateSettings();
    private final Vector3f gravity = new Vector3f(0, DEFAULT_GRAVITY, 0);

    private final Map<Collider, BodyRecord> colliders = new IdentityHashMap<>();
    private final Map<CharacterController, CharacterRecord> characters = new IdentityHashMap<>();
    private final Set<ControllableCamera> drivenCameras = Collections.newSetFromMap(new IdentityHashMap<>());

    /** A body and what it was built from, so changes can be detected. */
    private static final class BodyRecord {
        final int bodyId;            // -1 if the shape could not be built
        final String signature;
        final EMotionType motion;
        final Vector3f lastPos = new Vector3f();
        final Vector3f lastRot = new Vector3f();

        BodyRecord(int bodyId, String signature, EMotionType motion) {
            this.bodyId = bodyId;
            this.signature = signature;
            this.motion = motion;
        }
    }

    /**
     * The CharacterVirtual wrapper itself is kept (not just a Ref): if it were garbage collected, jolt-jni's
     * cleaner thread would free the character, and remove its inner body from the system, while the main
     * thread is stepping. It is always closed explicitly, on the main thread, before the system goes away.
     */
    private static final class CharacterRecord {
        final CharacterVirtual character;
        final String signature;
        final Vector3f lastPos = new Vector3f();

        CharacterRecord(CharacterVirtual character, String signature) {
            this.character = character;
            this.signature = signature;
        }
    }

    static {
        JoltNatives.load(); // before any field initializer creates a Jolt object
    }

    PhysicsWorld(Scene scene) {
        this.scene = scene;

        broadPhaseLayers = new BroadPhaseLayerInterfaceTable(NUM_LAYERS, NUM_BP_LAYERS);
        broadPhaseLayers.mapObjectToBroadPhaseLayer(LAYER_STATIC, BP_STATIC);
        broadPhaseLayers.mapObjectToBroadPhaseLayer(LAYER_MOVING, BP_MOVING);
        layerPairs = new ObjectLayerPairFilterTable(NUM_LAYERS);
        layerPairs.enableCollision(LAYER_MOVING, LAYER_STATIC);
        layerPairs.enableCollision(LAYER_MOVING, LAYER_MOVING);
        objectVsBroadPhase = new ObjectVsBroadPhaseLayerFilterTable(broadPhaseLayers, NUM_BP_LAYERS, layerPairs, NUM_LAYERS);

        system = new PhysicsSystem();
        system.init(MAX_BODIES, 0, MAX_BODY_PAIRS, MAX_CONTACTS, broadPhaseLayers, objectVsBroadPhase, layerPairs);
        system.setGravity(gravity.x, gravity.y, gravity.z);

        tempAllocator = new TempAllocatorImpl(16 * 1024 * 1024);
        int threads = Math.max(1, Runtime.getRuntime().availableProcessors() - 1);
        jobSystem = new JobSystemThreadPool(2048, 8, threads);
        bodies = system.getBodyInterface();

        movingBroadPhaseFilter = system.getDefaultBroadPhaseLayerFilter(LAYER_MOVING);
        movingLayerFilter = system.getDefaultLayerFilter(LAYER_MOVING);
    }

    Scene scene() {
        return scene;
    }

    // ------------------------------------------------------------------
    // Frame update
    // ------------------------------------------------------------------

    void update(float dt) {
        if (dt <= 0) return;
        syncColliders(dt);
        syncCharacters(dt);

        int steps = Math.max(1, (int) Math.ceil(dt / MAX_STEP));
        system.update(dt, steps, tempAllocator, jobSystem);

        writeBackDynamicBodies();
    }

    /** Creates/rebuilds/removes bodies to match the scene, and pushes Transform changes into Jolt. */
    private void syncColliders(float dt) {
        List<Collider> current = scene.getStore(Collider.class).toList();
        Set<Collider> alive = Collections.newSetFromMap(new IdentityHashMap<>());

        for (Collider c : current) {
            alive.add(c);
            RigidBody rb = scene.getComponent(c.getEntity(), RigidBody.class);
            Transform t = scene.getComponent(c.getEntity(), Transform.class);
            String sig = signatureOf(c, rb, t);

            BodyRecord rec = colliders.get(c);
            if (rec != null && !rec.signature.equals(sig)) {
                removeBody(rec);
                rec = null;
            }
            if (rec == null) {
                rec = createBody(c, rb, t, sig);
                colliders.put(c, rec);
                continue;
            }
            if (rec.bodyId < 0 || t == null) continue;

            // Kinematic bodies follow the Transform smoothly; others are teleported if a script moved them.
            if (rec.motion == EMotionType.Kinematic) {
                bodies.moveKinematic(rec.bodyId, toRVec3(t.position), toQuat(t.rotation), dt);
                rec.lastPos.set(t.position);
                rec.lastRot.set(t.rotation);
            } else if (changed(t.position, rec.lastPos) || changed(t.rotation, rec.lastRot)) {
                bodies.setPositionAndRotation(rec.bodyId, toRVec3(t.position), toQuat(t.rotation), EActivation.Activate);
                rec.lastPos.set(t.position);
                rec.lastRot.set(t.rotation);
            }
        }

        colliders.entrySet().removeIf(e -> {
            if (alive.contains(e.getKey())) return false;
            removeBody(e.getValue());
            e.getKey().bodyId = -1;
            return true;
        });
    }

    private void writeBackDynamicBodies() {
        RVec3 pos = new RVec3();
        Quat rot = new Quat();
        Matrix4f m = new Matrix4f();
        Vector3f euler = new Vector3f();
        for (Map.Entry<Collider, BodyRecord> e : colliders.entrySet()) {
            BodyRecord rec = e.getValue();
            if (rec.bodyId < 0 || rec.motion != EMotionType.Dynamic) continue;
            if (!bodies.isActive(rec.bodyId)) continue; // asleep: nothing moved
            Transform t = scene.getComponent(e.getKey().getEntity(), Transform.class);
            if (t == null) continue;

            bodies.getPositionAndRotation(rec.bodyId, pos, rot);
            t.position.set((float) pos.xx(), (float) pos.yy(), (float) pos.zz());
            // Matrix-based extraction: JOML's Quaternionf.getEulerAnglesXYZ doesn't invert rotateXYZ (1.10.9).
            m.rotation(new Quaternionf(rot.getX(), rot.getY(), rot.getZ(), rot.getW())).getEulerAnglesXYZ(euler);
            t.rotation.set((float) Math.toDegrees(euler.x), (float) Math.toDegrees(euler.y), (float) Math.toDegrees(euler.z));
            rec.lastPos.set(t.position);
            rec.lastRot.set(t.rotation);
        }
    }

    // ------------------------------------------------------------------
    // Bodies
    // ------------------------------------------------------------------

    private String signatureOf(Collider c, RigidBody rb, Transform t) {
        String scale = t == null ? "1,1,1" : t.scale.x + "," + t.scale.y + "," + t.scale.z;
        return c.signature() + "#" + (rb == null ? "static" : rb.signature()) + "#" + scale;
    }

    private BodyRecord createBody(Collider c, RigidBody rb, Transform t, String sig) {
        int entity = c.getEntity();
        Vector3f scale = t == null ? new Vector3f(1) : t.scale;

        EMotionType motion = rb == null ? EMotionType.Static : switch (rb.motion) {
            case STATIC -> EMotionType.Static;
            case KINEMATIC -> EMotionType.Kinematic;
            case DYNAMIC -> EMotionType.Dynamic;
        };
        if (c.shape == Collider.Shape.MESH && motion == EMotionType.Dynamic) {
            System.err.println("(Physics) Entity " + entity + ": MESH colliders can't be dynamic (no volume/mass); "
                    + "using KINEMATIC. Use CONVEX_HULL or a primitive for falling objects.");
            motion = EMotionType.Kinematic;
        }

        ShapeRefC shape = buildShape(c, scale);
        if (shape == null) {
            c.bodyId = -1;
            return new BodyRecord(-1, sig, motion);
        }

        Vector3f p = t == null ? new Vector3f() : t.position;
        Vector3f r = t == null ? new Vector3f() : t.rotation;
        int layer = motion == EMotionType.Static ? LAYER_STATIC : LAYER_MOVING;
        BodyCreationSettings bcs = new BodyCreationSettings(shape, toRVec3(p), toQuat(r), motion, layer);
        bcs.setFriction(c.friction);
        bcs.setRestitution(c.restitution);
        bcs.setUserData(entity);
        if (rb != null) {
            bcs.setGravityFactor(rb.gravityFactor);
            bcs.setLinearDamping(rb.linearDamping);
            bcs.setAngularDamping(rb.angularDamping);
            if (rb.continuous) bcs.setMotionQuality(EMotionQuality.LinearCast);
            if (rb.lockRotation) {
                bcs.setAllowedDofs(EAllowedDofs.TranslationX | EAllowedDofs.TranslationY | EAllowedDofs.TranslationZ);
            }
            if (motion == EMotionType.Dynamic) {
                bcs.setOverrideMassProperties(EOverrideMassProperties.CalculateInertia);
                bcs.setMassPropertiesOverride(new MassProperties().setMass(Math.max(rb.mass, 0.001f)));
            }
        }

        int id = bodies.createAndAddBody(bcs, motion == EMotionType.Static ? EActivation.DontActivate : EActivation.Activate);
        if (id == -1) {
            System.err.println("(Physics) Entity " + entity + ": out of bodies (max " + MAX_BODIES + ")");
        }
        c.bodyId = id;
        BodyRecord rec = new BodyRecord(id, sig, motion);
        rec.lastPos.set(p);
        rec.lastRot.set(r);
        return rec;
    }

    private void removeBody(BodyRecord rec) {
        if (rec.bodyId < 0) return;
        bodies.removeBody(rec.bodyId);
        bodies.destroyBody(rec.bodyId);
    }

    /** Builds the Jolt shape for a collider, with the Transform's scale baked in. Null (and a message) on failure. */
    private ShapeRefC buildShape(Collider c, Vector3f scale) {
        Vector3f s = new Vector3f(Math.abs(scale.x), Math.abs(scale.y), Math.abs(scale.z));
        float horizontal = Math.max(s.x, s.z);
        ShapeSettings settings;

        switch (c.shape) {
            case BOX -> {
                Vec3 he = new Vec3(Math.max(c.halfExtents.x * s.x, 0.001f),
                        Math.max(c.halfExtents.y * s.y, 0.001f),
                        Math.max(c.halfExtents.z * s.z, 0.001f));
                float minHalf = Math.min(he.getX(), Math.min(he.getY(), he.getZ()));
                settings = new BoxShapeSettings(he, Math.min(0.05f, minHalf * 0.5f));
            }
            case SPHERE -> settings = new SphereShapeSettings(Math.max(c.radius * Math.max(horizontal, s.y), 0.001f));
            case CAPSULE -> settings = new CapsuleShapeSettings(
                    Math.max(c.height * 0.5f * s.y, 0.001f), Math.max(c.radius * horizontal, 0.001f));
            case MESH -> settings = meshSettings(c, s);
            case CONVEX_HULL -> settings = hullSettings(c, s);
            default -> settings = null;
        }
        if (settings == null) return null;

        // The model shapes already include its origin offset; the collider offset moves any shape.
        Vector3f off = new Vector3f(c.offset).mul(s);
        if (off.lengthSquared() > 1e-10f) {
            settings = new RotatedTranslatedShapeSettings(new Vec3(off.x, off.y, off.z), Quat.sIdentity(), settings);
        }

        ShapeResult result = settings.create();
        if (result.hasError()) {
            System.err.println("(Physics) Entity " + c.getEntity() + ": could not build " + c.shape + " shape: " + result.getError());
            return null;
        }
        return result.get();
    }

    private ShapeSettings meshSettings(Collider c, Vector3f s) {
        Model model = scene.getComponent(c.getEntity(), Model.class);
        if (model == null) {
            System.err.println("(Physics) Entity " + c.getEntity() + ": MESH collider needs a Model on the same entity");
            return null;
        }
        List<Mesh> meshes = model.getMeshes();
        int total = 0;
        for (Mesh mesh : meshes) total += mesh.getVertices().size();

        // Size the list once: VertexList.pushBack reallocates and copies the whole buffer on every call,
        // which made a big map's collider take minutes to build.
        VertexList vertices = new VertexList();
        vertices.resize(total);
        IndexedTriangleList triangles = new IndexedTriangleList();
        Vector3f origin = model.getOriginOffset();
        int base = 0;
        for (Mesh mesh : meshes) {
            List<Vertex> verts = mesh.getVertices();
            for (int i = 0; i < verts.size(); i++) {
                FloatBuffer p = verts.get(i).Position;
                vertices.set(base + i, (p.get(0) + origin.x) * s.x, (p.get(1) + origin.y) * s.y, (p.get(2) + origin.z) * s.z);
            }
            IntBuffer idx = mesh.getIndices();
            if (idx != null) {
                for (int i = 0; i + 2 < idx.limit(); i += 3) {
                    triangles.pushBack(new IndexedTriangle(base + idx.get(i), base + idx.get(i + 1), base + idx.get(i + 2)));
                }
            } else {
                for (int i = 0; i + 2 < verts.size(); i += 3) {
                    triangles.pushBack(new IndexedTriangle(base + i, base + i + 1, base + i + 2));
                }
            }
            base += verts.size();
        }
        if (triangles.size() == 0) {
            System.err.println("(Physics) Entity " + c.getEntity() + ": MESH collider model has no triangles");
            return null;
        }
        MeshShapeSettings mesh = new MeshShapeSettings(vertices, triangles);
        mesh.sanitize(); // drops degenerate/duplicate triangles that would make the build fail
        return mesh;
    }

    private ShapeSettings hullSettings(Collider c, Vector3f s) {
        Model model = scene.getComponent(c.getEntity(), Model.class);
        if (model == null) {
            System.err.println("(Physics) Entity " + c.getEntity() + ": CONVEX_HULL collider needs a Model on the same entity");
            return null;
        }
        List<Mesh> meshes = model.getMeshes();
        int total = 0;
        for (Mesh mesh : meshes) total += mesh.getVertices().size();
        List<Vec3> points = new ArrayList<>(total);
        Vector3f origin = model.getOriginOffset();
        for (Mesh mesh : meshes) {
            for (Vertex v : mesh.getVertices()) {
                FloatBuffer p = v.Position;
                points.add(new Vec3((p.get(0) + origin.x) * s.x, (p.get(1) + origin.y) * s.y, (p.get(2) + origin.z) * s.z));
            }
        }
        if (points.size() < 4) {
            System.err.println("(Physics) Entity " + c.getEntity() + ": CONVEX_HULL needs at least 4 vertices");
            return null;
        }
        return new ConvexHullShapeSettings(points);
    }

    // ------------------------------------------------------------------
    // Characters
    // ------------------------------------------------------------------

    private void syncCharacters(float dt) {
        List<CharacterController> current = scene.getStore(CharacterController.class).toList();
        Set<CharacterController> alive = Collections.newSetFromMap(new IdentityHashMap<>());

        for (CharacterController cc : current) {
            alive.add(cc);
            Transform t = scene.getComponent(cc.getEntity(), Transform.class);
            if (t == null) continue;

            CharacterRecord rec = characters.get(cc);
            if (rec != null && !rec.signature.equals(cc.signature())) {
                rec.character.close();
                rec = null;
            }
            if (rec == null) {
                rec = createCharacter(cc, t);
                characters.put(cc, rec);
            }
            updateCharacter(cc, rec, t, dt);
        }

        characters.entrySet().removeIf(e -> {
            if (alive.contains(e.getKey())) return false;
            e.getValue().character.close();
            return true;
        });
    }

    private CharacterRecord createCharacter(CharacterController cc, Transform t) {
        float r = Math.max(cc.radius, 0.05f);
        float h = Math.max(cc.height, 2f * r + 0.01f);
        // Capsule standing on the character's position (its feet).
        CapsuleShapeSettings capsule = new CapsuleShapeSettings((h - 2f * r) * 0.5f, r);
        ShapeRefC shape = new RotatedTranslatedShapeSettings(new Vec3(0, h * 0.5f, 0), Quat.sIdentity(), capsule).create().get();

        CharacterVirtualSettings settings = new CharacterVirtualSettings();
        settings.setShape(shape);
        settings.setUp(new Vec3(0, 1, 0));
        settings.setMaxSlopeAngle((float) Math.toRadians(cc.maxSlope));
        // Only contacts in the lower sphere of the capsule count as standing on something.
        settings.setSupportingVolume(new Plane(new Vec3(0, 1, 0), -r));
        settings.setEnhancedInternalEdgeRemoval(true); // no snagging on the seams between level triangles
        // A body that moves with the character, so raycasts and rigid bodies can hit it.
        settings.setInnerBodyShape(shape);
        settings.setInnerBodyLayer(LAYER_MOVING);

        Vector3f feet = new Vector3f(t.position).sub(0, cc.eyeHeight, 0);
        CharacterVirtual character = new CharacterVirtual(settings, toRVec3(feet), Quat.sIdentity(), cc.getEntity(), system);
        CharacterRecord rec = new CharacterRecord(character, cc.signature());
        rec.lastPos.set(t.position);
        return rec;
    }

    private void updateCharacter(CharacterController cc, CharacterRecord rec, Transform t, float dt) {
        CharacterVirtual ch = rec.character;

        // Teleports: from a script (teleport()) or anything else that moved the Transform.
        Vector3f target = cc.teleportTo != null ? cc.teleportTo : (changed(t.position, rec.lastPos) ? t.position : null);
        if (target != null) {
            ch.setPosition(toRVec3(new Vector3f(target).sub(0, cc.eyeHeight, 0)));
            ch.setLinearVelocity(0, 0, 0);
            cc.teleportTo = null;
        }

        // Wanted horizontal velocity.
        float yaw = (float) Math.toRadians(t.rotation.y);
        Vector3f forward = new Vector3f((float) Math.cos(yaw), 0, (float) Math.sin(yaw));
        Vector3f right = new Vector3f(-forward.z, 0, forward.x);
        Vector3f wish = new Vector3f();
        float speed = cc.walkSpeed;
        boolean jump = cc.jumpRequested;

        ControllableCamera camera = scene.getComponent(cc.getEntity(), ControllableCamera.class);
        if (cc.playerInput) {
            float f = (Input.isKeyDown(GLFW_KEY_W) ? 1 : 0) - (Input.isKeyDown(GLFW_KEY_S) ? 1 : 0);
            float s = (Input.isKeyDown(GLFW_KEY_D) ? 1 : 0) - (Input.isKeyDown(GLFW_KEY_A) ? 1 : 0);
            wish.fma(f, forward).fma(s, right);
            if (Input.isKeyDown(GLFW_KEY_LEFT_SHIFT)) speed *= cc.sprintMultiplier;
            jump |= Input.wasPressed(GLFW_KEY_SPACE);
            if (camera != null) {
                camera.externalMovement = true; // the camera keeps mouse look; we do the walking
                drivenCameras.add(camera);
            }
        }
        if (cc.scriptMove.lengthSquared() > 0) {
            if (cc.scriptMoveWorld) wish.add(cc.scriptMove.x, 0, cc.scriptMove.z);
            else wish.fma(cc.scriptMove.z, forward).fma(cc.scriptMove.x, right);
        }
        if (wish.lengthSquared() > 1f) wish.normalize();
        wish.mul(speed);
        cc.scriptMove.zero();
        cc.jumpRequested = false;

        // Velocity: ground movement is instant, air movement only steers a little.
        ch.updateGroundVelocity();
        Vec3 v = ch.getLinearVelocity();
        Vec3 ground = ch.getGroundVelocity();
        boolean onGround = ch.getGroundState() == EGroundState.OnGround;
        float vx, vy, vz;
        if (onGround && v.getY() - ground.getY() < 0.1f) {
            vx = ground.getX() + wish.x;
            vz = ground.getZ() + wish.z;
            vy = ground.getY() + (jump ? cc.jumpSpeed : 0f);
        } else {
            float k = Math.min(1f, cc.airControl * 8f * dt);
            vx = v.getX() + (wish.x - v.getX()) * k;
            vz = v.getZ() + (wish.z - v.getZ()) * k;
            vy = v.getY();
        }
        float g = gravity.y * cc.gravityFactor;
        vy += g * dt;
        ch.setLinearVelocity(vx, vy, vz);

        characterUpdate.setWalkStairsStepUp(new Vec3(0, cc.stepHeight, 0));
        characterUpdate.setStickToFloorStepDown(new Vec3(0, -Math.max(cc.stepHeight, 0.1f), 0));
        ch.extendedUpdate(dt, new Vec3(gravity.x * cc.gravityFactor, g, gravity.z * cc.gravityFactor),
                characterUpdate, movingBroadPhaseFilter, movingLayerFilter, anyBody, anyShape, tempAllocator);

        // Back to the Transform (eye position).
        RVec3 feet = ch.getPosition();
        t.position.set((float) feet.xx(), (float) feet.yy() + cc.eyeHeight, (float) feet.zz());
        rec.lastPos.set(t.position);
        Vec3 nv = ch.getLinearVelocity();
        cc.velocity.set(nv.getX(), nv.getY(), nv.getZ());
        cc.grounded = ch.getGroundState() == EGroundState.OnGround;
        if (camera != null) camera.refreshView(); // no one-frame lag between moving and seeing it
    }

    // ------------------------------------------------------------------
    // Queries and forces
    // ------------------------------------------------------------------

    RaycastHit raycast(Vector3f origin, Vector3f direction, float maxDistance, int ignoreEntity) {
        if (direction.lengthSquared() < 1e-12f || maxDistance <= 0) return null;
        Vector3f d = new Vector3f(direction).normalize().mul(maxDistance);
        // Closed here (on the main thread) rather than left to the cleaner thread.
        try (RRayCast ray = new RRayCast(toRVec3(origin), new Vec3(d.x, d.y, d.z));
             RayCastSettings settings = new RayCastSettings();
             AllHitCastRayCollector hits = new AllHitCastRayCollector()) {
            system.getNarrowPhaseQuery().castRay(ray, settings, hits);
            hits.sort(); // nearest first

            for (int i = 0; i < hits.countHits(); i++) {
                RayCastResult hit = hits.get(i);
                int bodyId = hit.getBodyId();
                int entity = (int) bodies.getUserData(bodyId);
                if (entity == ignoreEntity) continue;

                float f = hit.getFraction();
                Vector3f point = new Vector3f(origin).fma(f, d);
                Vector3f normal = new Vector3f(0, 1, 0);
                try (BodyLockRead lock = new BodyLockRead(system.getBodyLockInterface(), bodyId)) {
                    if (lock.succeeded()) {
                        Vec3 n = lock.getBody().getWorldSpaceSurfaceNormal(hit.getSubShapeId2(), toRVec3(point));
                        normal.set(n.getX(), n.getY(), n.getZ());
                    }
                }
                return new RaycastHit(entity, point, normal, f * maxDistance);
            }
            return null;
        }
    }

    void addImpulse(int bodyId, Vector3f impulse) {
        bodies.addImpulse(bodyId, impulse.x, impulse.y, impulse.z);
    }

    void addForce(int bodyId, Vector3f force) {
        bodies.addForce(bodyId, force.x, force.y, force.z);
    }

    Vector3f getVelocity(int bodyId) {
        Vec3 v = bodies.getLinearVelocity(bodyId);
        return new Vector3f(v.getX(), v.getY(), v.getZ());
    }

    void setVelocity(int bodyId, Vector3f velocity) {
        bodies.setLinearVelocity(bodyId, velocity.x, velocity.y, velocity.z);
    }

    Vector3f getGravity() {
        return new Vector3f(gravity);
    }

    void setGravity(Vector3f g) {
        gravity.set(g);
        system.setGravity(g.x, g.y, g.z);
    }

    // ------------------------------------------------------------------

    void destroy() {
        for (ControllableCamera camera : drivenCameras) camera.externalMovement = false;
        drivenCameras.clear();
        for (CharacterRecord rec : characters.values()) rec.character.close();
        characters.clear();
        for (Map.Entry<Collider, BodyRecord> e : colliders.entrySet()) {
            removeBody(e.getValue());
            e.getKey().bodyId = -1;
        }
        colliders.clear();
        system.close();
        jobSystem.close();
        tempAllocator.close();
    }

    private static boolean changed(Vector3f a, Vector3f b) {
        return Math.abs(a.x - b.x) > 1e-4f || Math.abs(a.y - b.y) > 1e-4f || Math.abs(a.z - b.z) > 1e-4f;
    }

    private static RVec3 toRVec3(Vector3f v) {
        return new RVec3(v.x, v.y, v.z);
    }

    /** Transform rotation (XYZ Euler, degrees, as rotateXYZ) to a Jolt quaternion. */
    private static Quat toQuat(Vector3f eulerDeg) {
        Quaternionf q = new Quaternionf().rotateXYZ((float) Math.toRadians(eulerDeg.x),
                (float) Math.toRadians(eulerDeg.y), (float) Math.toRadians(eulerDeg.z));
        return new Quat(q.x, q.y, q.z, q.w);
    }
}
