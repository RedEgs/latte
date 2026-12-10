package redegs.engine.engine.components;

import com.google.gson.JsonObject;
import org.joml.Vector3f;
import redegs.Engine;
import redegs.engine.engine.events.KeyPressEvent;
import redegs.engine.engine.system.component.ComponentMeta;
import redegs.engine.engine.system.component.ComponentRegistry;
import redegs.engine.engine.system.script.LuaExpose;
import redegs.engine.graphics.Camera;

import static org.lwjgl.glfw.GLFW.*;

@ComponentMeta(name = "Controllable Camera", category = "Camera", description = "A camera controlled by keyboard and mouse.")
public class ControllableCamera extends Camera {
    protected Vector3f front = new Vector3f(0, 0, -1);
    protected Vector3f up = new Vector3f(0, 1, 0);
    protected Vector3f right = new Vector3f(1, 0, 0);
    protected Vector3f worldUp = new Vector3f(0, 1, 0);

    public Float speed = 5.0f;
    public Boolean disableInput = false;
    /**
     * Set while a CharacterController on this entity does the walking: the camera keeps mouse look
     * but ignores its own fly keys.
     */
    public transient boolean externalMovement = false;

    private double mouseX = 0.0, mouseY = 0.0;

    private transient boolean first_mouse = true;
    private float mouse_sensitivity = 0.1f;
    private transient boolean[] keys = new boolean[GLFW_KEY_LAST + 1];

    public ControllableCamera(int width, int height) {
        super(width, height);
        name = "ControllableCameraComponent";
        init();
    }

    public ControllableCamera(int width, int height, int entity) {
        super(width, height, entity);
        name = "ControllableCameraComponent";
        init();

    }

    public ControllableCamera(int entity) {
        super(Engine.getScreenWidth(), Engine.getScreenHeight(), entity);
        name = "ControllableCameraComponent";
        init();
    }

    public ControllableCamera() {
        super(Engine.getScreenWidth(), Engine.getScreenHeight());
        name = "ControllableCameraComponent";
        init();
    }

    static {
        ComponentRegistry.register(
                ControllableCamera.class,
                entity -> new ControllableCamera(entity)
        );
    }

    private void init() {
        transform.rotation.y = -90.0f;
        transform.rotation.x = 0.0f;

        updateVectors();      // initializes front/up/right
        updateViewMatrix();   // now safe, fields are set

        // Grab the mouse once play starts (not while it is just sitting in a scene in the editor).
        lockOnPlay = true;
        first_mouse = true;
    }

    private transient boolean lockOnPlay = true;

    @Override
    public JsonObject Save() {
        JsonObject o = new JsonObject();
        o.addProperty("width", width);
        o.addProperty("height", height);
        o.addProperty("fov", fov);
        o.addProperty("speed", speed);
        o.addProperty("sensitivity", mouse_sensitivity);
        o.add("transform", transform.Save());
        return o;
    }

    @Override
    public void Load(JsonObject data) {
        width = data.get("width").getAsInt();
        height = data.get("height").getAsInt();
        fov = data.get("fov").getAsFloat();
        fov = loadFov(data);
        speed = data.get("speed").getAsFloat();
        mouse_sensitivity = data.get("sensitivity").getAsFloat();
        transform.Load(data.getAsJsonObject("transform"));
        setFov(fov);
        updateVectors();
    }

    @Override
    public void OnUpdate() {
        double dt = Engine.getDeltaTime();
        if (!Engine.isPlaying()) {
            // In the editor (not playing) the game camera just sits in the scene.
            updateViewMatrix();
            return;
        }
        if (lockOnPlay) {
            lockOnPlay = false;
            lockMouse();
        }
        if (mouse_locked && !disableInput) {
            if (!externalMovement) handleKeyboard(dt);
            handleMouse(dt);
        }
        updateViewMatrix();
    }

    public void onKeyPress(KeyPressEvent event) {
        super.onKeyPress(event);

        if (event.key < 0 || event.key > GLFW_KEY_LAST) return;

        if (event.action == GLFW_PRESS) {
            if (event.key < 349 && event.key > 0)
                keys[event.key] = true;
            else
                return;

            if (event.key == GLFW_KEY_TAB) {
                toggleMouseLock();
            }

        } else if (event.action == GLFW_RELEASE) {
            if (event.key == -1) return;
            keys[event.key] = false;
        }
    }


    /** Rebuilds the view matrix from the Transform now (e.g. after physics moved it). */
    public void refreshView() {
        updateViewMatrix();
    }

    private void handleKeyboard(double delta_time) {
        Float curr_speed = speed * (float) delta_time;

        // Move forward/backward relative to where camera is facing
        if (keys[GLFW_KEY_W]) {
            transform.position.fma(curr_speed, front);
        }

        if (keys[GLFW_KEY_S]) {
            transform.position.fma(-curr_speed, front);
        }

        if (keys[GLFW_KEY_D]) {
            transform.position.fma(curr_speed, right);
        }

        if (keys[GLFW_KEY_A]) {
            transform.position.fma(-curr_speed, right);
        }

        // Vertical movement (world up, not camera up)
        if (keys[GLFW_KEY_SPACE]) transform.position.y -= curr_speed;
        if (keys[GLFW_KEY_LEFT_SHIFT]) transform.position.y += curr_speed;
    }

    private void handleMouse(double delta_time) {
        double[] xpos = new double[1];
        double[] ypos = new double[1];

        glfwGetCursorPos(Engine.getWindow(), xpos, ypos);

        if (first_mouse) {
            mouseX = xpos[0];
            mouseY = ypos[0];
            first_mouse = false;
            return;
        }

        double xoffset = xpos[0] - mouseX;
        double yoffset = mouseY - ypos[0];
        mouseX = xpos[0];
        mouseY = ypos[0];

        xoffset *= mouse_sensitivity;
        yoffset *= mouse_sensitivity;

        // yaw -> rotation.y, pitch -> rotation.x
        transform.rotation.y += (float) xoffset;
        transform.rotation.x += (float) yoffset;

        if (transform.rotation.x > 89.0f) transform.rotation.x = 89.0f;
        if (transform.rotation.x < -89.0f) transform.rotation.x = -89.0f;

        updateVectors();
    }

    private void updateVectors() {
        float yaw = transform.rotation.y;
        float pitch = transform.rotation.x;

        front.x = (float) (Math.cos(Math.toRadians(yaw))
                * Math.cos(Math.toRadians(pitch)));
        front.y = (float) Math.sin(Math.toRadians(pitch));
        front.z = (float) (Math.sin(Math.toRadians(yaw))
                * Math.cos(Math.toRadians(pitch)));

        front.normalize();

        front.cross(worldUp, right);
        right.normalize();

        right.cross(front, up);
        up.normalize();
    }

    @Override
    protected void updateViewMatrix() {
        // Re-derive the look direction from the Transform every frame, so rotations set from
        // scripts or the inspector take effect (not only mouse movement).
        updateVectors();
        Vector3f eye = getPosition();   // world position, through any parents
        Vector3f center = new Vector3f(eye).add(front);

        view.identity();
        view.lookAt(eye, center, up);
    }

    // Getter/setter for mouse sensitivity
    @LuaExpose
    public void setMouseSensitivity(float sensitivity) {
        this.mouse_sensitivity = sensitivity;
    }


    public float getMouseSensitivity() {
        return mouse_sensitivity;
    }

    // Reset mouse position (useful when regaining focus)
    @LuaExpose
    public void resetMousePosition() {
        first_mouse = true;
    }

    @Override
    public void lockMouse() {
        super.lockMouse();
        first_mouse = true;
    }

    @LuaExpose
    public void disableInput(){
        this.disableInput = true;
    }

    @LuaExpose
    public void enableInput() {
        this.disableInput = false;
    }
}
