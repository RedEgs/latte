package redegs.engine.physics;

import com.google.gson.JsonObject;
import org.joml.Vector3f;
import redegs.engine.engine.system.component.Component;
import redegs.engine.engine.system.component.ComponentMeta;
import redegs.engine.engine.system.component.ComponentRegistry;
import redegs.engine.engine.system.script.LuaExpose;

/**
 * A walking character (capsule) that collides with the world: gravity, jumping, stairs, slopes,
 * and pushing dynamic bodies. Uses Jolt's CharacterVirtual.
 * <p>
 * The entity's Transform is the character's eye/head: the capsule stands {@link #eyeHeight} below it.
 * Put this on the same entity as the game camera for a first-person player. With {@link #playerInput}
 * on it reads WASD / Space / Shift and walks where the Transform's yaw (rotation.y) faces; otherwise a
 * script drives it with {@link #move}, {@link #moveWorld} and {@link #jump}.
 */
@ComponentMeta(name = "Character Controller", category = "Physics", description = "Walking capsule with gravity, jumping and stairs (first-person player or NPC).")
public class CharacterController extends Component {
    public float radius = 0.35f;
    /** Total capsule height (feet to top of head). */
    public float height = 1.8f;
    /** How far above the feet the Transform sits (camera height for a player). */
    public float eyeHeight = 1.6f;
    public float walkSpeed = 5.0f;
    public float sprintMultiplier = 1.6f;
    /** Upward speed when jumping (m/s). ~5 gives a jump of about 1.3 m. */
    public float jumpSpeed = 5.0f;
    /** Steepest walkable slope, degrees. */
    public float maxSlope = 50.0f;
    /** Tallest step the character walks up without jumping. */
    public float stepHeight = 0.4f;
    /** 0 = no steering in the air, 1 = full control. */
    public float airControl = 0.3f;
    public float gravityFactor = 1.0f;
    /** Read the keyboard (WASD, Space jump, Shift sprint). Turn off to drive it from a script. */
    public boolean playerInput = true;

    // Script control, consumed each frame.
    final transient Vector3f scriptMove = new Vector3f();
    transient boolean scriptMoveWorld = false;
    transient boolean jumpRequested = false;
    /** Runtime state, written by PhysicsWorld. */
    transient boolean grounded = false;
    final transient Vector3f velocity = new Vector3f();
    transient Vector3f teleportTo = null;

    public CharacterController(int entity) {
        super(entity);
        name = "CharacterControllerComponent";
    }

    static {
        ComponentRegistry.register(CharacterController.class, CharacterController::new);
    }

    String signature() {
        return radius + "|" + height + "|" + maxSlope;
    }

    /** Walk this frame, relative to where the Transform faces: x = right, z = forward (each -1..1). */
    @LuaExpose
    public void move(float x, float z) {
        scriptMove.set(x, 0, z);
        scriptMoveWorld = false;
    }

    /** Walk this frame along a world direction (x, z); length 1 = walk speed. */
    @LuaExpose
    public void moveWorld(float x, float z) {
        scriptMove.set(x, 0, z);
        scriptMoveWorld = true;
    }

    /** Jump if standing on the ground. */
    @LuaExpose
    public void jump() {
        jumpRequested = true;
    }

    @LuaExpose
    public boolean isGrounded() {
        return grounded;
    }

    @LuaExpose
    public Vector3f getVelocity() {
        return new Vector3f(velocity);
    }

    /** Moves the character instantly (the position is the Transform/eye position). */
    @LuaExpose
    public void teleport(Vector3f position) {
        teleportTo = new Vector3f(position);
    }

    @LuaExpose
    public float getWalkSpeed() {
        return walkSpeed;
    }

    @LuaExpose
    public void setWalkSpeed(float walkSpeed) {
        this.walkSpeed = walkSpeed;
    }

    @LuaExpose
    public float getJumpSpeed() {
        return jumpSpeed;
    }

    @LuaExpose
    public void setJumpSpeed(float jumpSpeed) {
        this.jumpSpeed = jumpSpeed;
    }

    @LuaExpose
    public boolean getPlayerInput() {
        return playerInput;
    }

    @LuaExpose
    public void setPlayerInput(boolean playerInput) {
        this.playerInput = playerInput;
    }

    @Override
    public JsonObject Save() {
        JsonObject o = new JsonObject();
        o.addProperty("radius", radius);
        o.addProperty("height", height);
        o.addProperty("eyeHeight", eyeHeight);
        o.addProperty("walkSpeed", walkSpeed);
        o.addProperty("sprintMultiplier", sprintMultiplier);
        o.addProperty("jumpSpeed", jumpSpeed);
        o.addProperty("maxSlope", maxSlope);
        o.addProperty("stepHeight", stepHeight);
        o.addProperty("airControl", airControl);
        o.addProperty("gravityFactor", gravityFactor);
        o.addProperty("playerInput", playerInput);
        return o;
    }

    @Override
    public void Load(JsonObject d) {
        if (d.has("radius")) radius = d.get("radius").getAsFloat();
        if (d.has("height")) height = d.get("height").getAsFloat();
        if (d.has("eyeHeight")) eyeHeight = d.get("eyeHeight").getAsFloat();
        if (d.has("walkSpeed")) walkSpeed = d.get("walkSpeed").getAsFloat();
        if (d.has("sprintMultiplier")) sprintMultiplier = d.get("sprintMultiplier").getAsFloat();
        if (d.has("jumpSpeed")) jumpSpeed = d.get("jumpSpeed").getAsFloat();
        if (d.has("maxSlope")) maxSlope = d.get("maxSlope").getAsFloat();
        if (d.has("stepHeight")) stepHeight = d.get("stepHeight").getAsFloat();
        if (d.has("airControl")) airControl = d.get("airControl").getAsFloat();
        if (d.has("gravityFactor")) gravityFactor = d.get("gravityFactor").getAsFloat();
        if (d.has("playerInput")) playerInput = d.get("playerInput").getAsBoolean();
    }
}
