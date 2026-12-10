package redegs.engine.physics;

import com.google.gson.JsonObject;
import org.joml.Vector3f;
import redegs.engine.engine.system.component.Component;
import redegs.engine.engine.system.component.ComponentMeta;
import redegs.engine.engine.system.component.ComponentRegistry;
import redegs.engine.engine.system.script.LuaExpose;

/**
 * Makes the entity's {@link Collider} move. Needs a Collider on the same entity.
 * <ul>
 *   <li>STATIC: never moves (same as a Collider alone).</li>
 *   <li>KINEMATIC: follows the Transform (move it from a script); pushes dynamic bodies but isn't pushed.</li>
 *   <li>DYNAMIC: simulated (gravity, collisions); the Transform follows the body.</li>
 * </ul>
 * Forces and velocities only do something while playing.
 */
@ComponentMeta(name = "Rigid Body", category = "Physics", description = "Moves the Collider: kinematic or simulated (dynamic).")
public class RigidBody extends Component {
    public enum Motion { STATIC, KINEMATIC, DYNAMIC }

    public Motion motion = Motion.DYNAMIC;
    /** Mass in kg (dynamic only). */
    public float mass = 1.0f;
    /** Multiplier on world gravity (0 = floats). */
    public float gravityFactor = 1.0f;
    public float linearDamping = 0.05f;
    public float angularDamping = 0.05f;
    /** Stops the body from tipping over or spinning (it still moves). */
    public boolean lockRotation = false;
    /** Continuous collision detection, so fast bodies (projectiles) don't pass through thin walls. */
    public boolean continuous = false;

    public RigidBody(int entity) {
        super(entity);
        name = "RigidBodyComponent";
    }

    static {
        ComponentRegistry.register(RigidBody.class, RigidBody::new);
    }

    String signature() {
        return motion + "|" + mass + "|" + gravityFactor + "|" + linearDamping + "|" + angularDamping
                + "|" + lockRotation + "|" + continuous;
    }

    private int body() {
        PhysicsWorld world = Physics.world();
        if (world == null) return -1;
        Collider c = entityGet(Collider.class);
        return c == null ? -1 : c.bodyId;
    }

    @LuaExpose
    public void addImpulse(Vector3f impulse) {
        int id = body();
        if (id >= 0) Physics.world().addImpulse(id, impulse);
    }

    @LuaExpose
    public void addForce(Vector3f force) {
        int id = body();
        if (id >= 0) Physics.world().addForce(id, force);
    }

    @LuaExpose
    public Vector3f getVelocity() {
        int id = body();
        return id >= 0 ? Physics.world().getVelocity(id) : new Vector3f();
    }

    @LuaExpose
    public void setVelocity(Vector3f velocity) {
        int id = body();
        if (id >= 0) Physics.world().setVelocity(id, velocity);
    }

    @LuaExpose
    public String getMotion() {
        return motion.name();
    }

    @LuaExpose
    public void setMotion(String name) {
        motion = Motion.valueOf(name.toUpperCase());
    }

    @LuaExpose
    public float getMass() {
        return mass;
    }

    @LuaExpose
    public void setMass(float mass) {
        this.mass = mass;
    }

    @LuaExpose
    public float getGravityFactor() {
        return gravityFactor;
    }

    @LuaExpose
    public void setGravityFactor(float gravityFactor) {
        this.gravityFactor = gravityFactor;
    }

    @Override
    public JsonObject Save() {
        JsonObject o = new JsonObject();
        o.addProperty("motion", motion.name());
        o.addProperty("mass", mass);
        o.addProperty("gravityFactor", gravityFactor);
        o.addProperty("linearDamping", linearDamping);
        o.addProperty("angularDamping", angularDamping);
        o.addProperty("lockRotation", lockRotation);
        o.addProperty("continuous", continuous);
        return o;
    }

    @Override
    public void Load(JsonObject data) {
        if (data.has("motion")) motion = Motion.valueOf(data.get("motion").getAsString());
        if (data.has("mass")) mass = data.get("mass").getAsFloat();
        if (data.has("gravityFactor")) gravityFactor = data.get("gravityFactor").getAsFloat();
        if (data.has("linearDamping")) linearDamping = data.get("linearDamping").getAsFloat();
        if (data.has("angularDamping")) angularDamping = data.get("angularDamping").getAsFloat();
        if (data.has("lockRotation")) lockRotation = data.get("lockRotation").getAsBoolean();
        if (data.has("continuous")) continuous = data.get("continuous").getAsBoolean();
    }
}
