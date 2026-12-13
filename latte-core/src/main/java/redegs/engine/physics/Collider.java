package redegs.engine.physics;

import com.google.gson.JsonObject;
import org.joml.Vector3f;
import redegs.engine.engine.gson.Save;
import redegs.engine.engine.system.component.Component;
import redegs.engine.engine.system.component.ComponentMeta;
import redegs.engine.engine.system.component.ComponentRegistry;
import redegs.engine.engine.system.script.LuaExpose;
import redegs.engine.graphics.Mesh;
import redegs.engine.graphics.Model;
import redegs.engine.graphics.Vertex;

import java.nio.FloatBuffer;

/**
 * A collision shape for the entity's Transform. On its own it is a static (immovable) collider;
 * add a {@link RigidBody} to make it kinematic or dynamic. Sizes are in local units and are
 * multiplied by the Transform's scale.
 */
@ComponentMeta(name = "Collider", category = "Physics", description = "Collision shape (static unless the entity has a Rigid Body).")
public class Collider extends Component {
    public enum Shape {
        BOX, SPHERE, CAPSULE,
        /** The entity's Model triangles. Exact, but static/kinematic only (use for level geometry). */
        MESH,
        /** Convex wrapper around the entity's Model vertices. Works for dynamic bodies. */
        CONVEX_HULL
    }

    public Shape shape = Shape.BOX;
    /** Box half size along each axis. */
    public Vector3f halfExtents = new Vector3f(0.5f);
    /** Sphere / capsule radius. */
    public float radius = 0.5f;
    /** Capsule: height of the straight middle part (total height = height + 2 * radius). */
    public float height = 1.0f;
    /** Shape centre relative to the Transform position (local units). */
    public Vector3f offset = new Vector3f();
    public float friction = 0.5f;
    /** Bounciness, 0..1. */
    public float restitution = 0.0f;
    /**
     * A trigger doesn't block anything: things pass through it, and scripts on both get
     * OnTriggerEnter/OnTriggerExit instead of OnCollisionEnter/Exit.
     */
    public boolean isTrigger = false;

    /** Goes up when the Model's shape changes, so MESH / CONVEX_HULL bodies are rebuilt. */
    transient int geometryVersion;

    /** The entity's Model changed shape: a MESH or CONVEX_HULL body is rebuilt on the next physics step. */
    public void geometryChanged() {
        geometryVersion++;
    }

    /** Jolt body id while playing (-1 = none). Managed by {@link PhysicsWorld}. */
    transient int bodyId = -1;

    public Collider(int entity) {
        super(entity);
        name = "ColliderComponent";
    }

    static {
        ComponentRegistry.register(Collider.class, Collider::new);
    }

    /** Settings that, when changed during play, require the body to be rebuilt. */
    String signature() {
        return shape + "|" + halfExtents.x + "," + halfExtents.y + "," + halfExtents.z + "|" + radius + "|" + height
                + "|" + offset.x + "," + offset.y + "," + offset.z + "|" + friction + "|" + restitution + "|" + isTrigger
                + (shape == Shape.MESH || shape == Shape.CONVEX_HULL ? "|g" + geometryVersion : "");
    }

    /**
     * Sizes the box/sphere/capsule to the bounds of the entity's Model (in local units, including the
     * model's origin offset). Returns false if the entity has no model.
     */
    @LuaExpose
    public boolean fitToModel() {
        Model model = entityGet(Model.class);
        if (model == null) return false;
        Vector3f min = new Vector3f(Float.MAX_VALUE), max = new Vector3f(-Float.MAX_VALUE);
        Vector3f origin = model.getOriginOffset();
        boolean any = false;
        Vector3f q = new Vector3f();
        for (Mesh mesh : model.getMeshes()) {
            for (int i = 0, n = mesh.getVertexCount(); i < n; i++) {
                mesh.getPosition(i, q).add(origin);
                min.min(q);
                max.max(q);
                any = true;
            }
        }
        if (!any) return false;
        Vector3f size = new Vector3f(max).sub(min);
        new Vector3f(min).add(max).mul(0.5f, offset);
        halfExtents.set(size).mul(0.5f);
        radius = Math.max(size.x, size.z) * 0.5f;
        height = Math.max(0f, size.y - 2f * radius);
        if (shape == Shape.SPHERE) radius = Math.max(radius, size.y * 0.5f);
        return true;
    }

    @LuaExpose
    public String getShape() {
        return shape.name();
    }

    @LuaExpose
    public void setShape(String name) {
        shape = Shape.valueOf(name.toUpperCase());
    }

    @LuaExpose
    public Vector3f getHalfExtents() {
        return halfExtents;
    }

    @LuaExpose
    public void setHalfExtents(float x, float y, float z) {
        halfExtents.set(x, y, z);
    }

    @LuaExpose
    public float getRadius() {
        return radius;
    }

    @LuaExpose
    public void setRadius(float radius) {
        this.radius = radius;
    }

    @LuaExpose
    public float getHeight() {
        return height;
    }

    @LuaExpose
    public void setHeight(float height) {
        this.height = height;
    }

    @LuaExpose
    public boolean getIsTrigger() {
        return isTrigger;
    }

    @LuaExpose
    public void setIsTrigger(boolean trigger) {
        isTrigger = trigger;
    }

    @Override
    public JsonObject Save() {
        JsonObject o = new JsonObject();
        o.addProperty("shape", shape.name());
        o.add("halfExtents", Save.Vec3ToJson(halfExtents));
        o.addProperty("radius", radius);
        o.addProperty("height", height);
        o.add("offset", Save.Vec3ToJson(offset));
        o.addProperty("friction", friction);
        o.addProperty("restitution", restitution);
        if (isTrigger) o.addProperty("isTrigger", true);
        return o;
    }

    @Override
    public void Load(JsonObject data) {
        if (data.has("shape")) shape = Shape.valueOf(data.get("shape").getAsString());
        if (data.has("halfExtents")) halfExtents = Save.JsonToVec3(data.getAsJsonObject("halfExtents"));
        if (data.has("radius")) radius = data.get("radius").getAsFloat();
        if (data.has("height")) height = data.get("height").getAsFloat();
        if (data.has("offset")) offset = Save.JsonToVec3(data.getAsJsonObject("offset"));
        if (data.has("friction")) friction = data.get("friction").getAsFloat();
        if (data.has("restitution")) restitution = data.get("restitution").getAsFloat();
        isTrigger = data.has("isTrigger") && data.get("isTrigger").getAsBoolean();
    }
}
