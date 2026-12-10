package redegs.editor;

import imgui.ImGui;
import imgui.ImGuiIO;
import imgui.flag.ImGuiKey;
import org.joml.Vector3f;
import redegs.engine.graphics.Camera;

/**
 * The camera the editor looks through while not playing. It is not part of the scene, so it is
 * never saved and never seen by scripts. Hold the right mouse button over the viewport to fly
 * (WASD, Q/E down/up, Shift faster, mouse wheel changes speed).
 */
public class EditorCamera extends Camera {
    private float yaw = -90f;
    private float pitch = -15f;
    private float speed = 6f;
    private float sensitivity = 0.15f;

    private final Vector3f front = new Vector3f(0, 0, -1);
    private final Vector3f right = new Vector3f(1, 0, 0);
    private final Vector3f up = new Vector3f(0, 1, 0);
    private static final Vector3f WORLD_UP = new Vector3f(0, 1, 0);

    public EditorCamera(int width, int height) {
        super(width, height, true);
        name = "EditorCamera";
        transform.position.set(0, 3, 10);
        updateVectors();
        updateViewMatrix();
    }

    /** @param flying true while the user holds the right mouse button over the viewport */
    public void update(float dt, boolean flying, boolean hovered) {
        ImGuiIO io = ImGui.getIO();

        if (hovered && io.getMouseWheel() != 0 && flying) {
            speed = Math.clamp(speed * (io.getMouseWheel() > 0 ? 1.2f : 1f / 1.2f), 0.5f, 200f);
        }

        if (flying) {
            yaw += io.getMouseDeltaX() * sensitivity;
            pitch -= io.getMouseDeltaY() * sensitivity;
            pitch = Math.clamp(pitch, -89f, 89f);
            updateVectors();

            float v = speed * dt * (ImGui.isKeyDown(ImGuiKey.LeftShift) ? 3f : 1f);
            Vector3f p = transform.position;
            if (ImGui.isKeyDown(ImGuiKey.W)) p.fma(v, front);
            if (ImGui.isKeyDown(ImGuiKey.S)) p.fma(-v, front);
            if (ImGui.isKeyDown(ImGuiKey.D)) p.fma(v, right);
            if (ImGui.isKeyDown(ImGuiKey.A)) p.fma(-v, right);
            if (ImGui.isKeyDown(ImGuiKey.E)) p.fma(v, WORLD_UP);
            if (ImGui.isKeyDown(ImGuiKey.Q)) p.fma(-v, WORLD_UP);
        }

        updateViewMatrix();
    }

    /** Moves the camera so a point (e.g. the selected entity) is in front of it. */
    public void focus(Vector3f target, float distance) {
        transform.position.set(target).fma(-Math.max(distance, 1f), front);
        updateViewMatrix();
    }

    private void updateVectors() {
        double y = Math.toRadians(yaw), p = Math.toRadians(pitch);
        front.set((float) (Math.cos(y) * Math.cos(p)), (float) Math.sin(p), (float) (Math.sin(y) * Math.cos(p))).normalize();
        front.cross(WORLD_UP, right).normalize();
        right.cross(front, up).normalize();
    }

    @Override
    protected void updateViewMatrix() {
        Vector3f center = new Vector3f(transform.position).add(front);
        view.identity().lookAt(transform.position, center, up);
    }

    /** Yaw/pitch in degrees, same convention as ControllableCamera (rotation.y / rotation.x). */
    public float getYaw() {
        return yaw;
    }

    public float getPitch() {
        return pitch;
    }

    public void setView(Vector3f position, float yaw, float pitch) {
        transform.position.set(position);
        this.yaw = yaw;
        this.pitch = Math.clamp(pitch, -89f, 89f);
        updateVectors();
        updateViewMatrix();
    }

    public float getSpeed() {
        return speed;
    }
}
