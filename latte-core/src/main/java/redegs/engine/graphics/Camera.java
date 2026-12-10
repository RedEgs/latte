package redegs.engine.graphics;

import com.google.gson.JsonObject;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Vector2f;
import org.joml.Vector3f;
import org.lwjgl.BufferUtils;
import redegs.Engine;
import redegs.engine.engine.events.KeyPressEvent;
import redegs.engine.engine.gson.Save;
import redegs.engine.engine.system.component.Component;
import redegs.engine.engine.system.component.ComponentMeta;
import redegs.engine.engine.system.component.ComponentRegistry;
import redegs.engine.engine.system.EntitySceneManager;
import redegs.engine.engine.system.script.LuaExpose;

import java.nio.IntBuffer;
import java.util.ArrayList;
import java.util.List;

import static org.lwjgl.glfw.GLFW.*;
import static org.lwjgl.glfw.GLFW.GLFW_CURSOR_DISABLED;

@redegs.engine.engine.system.component.UpdateOrder(100)   // after scripts and anything it follows
@ComponentMeta(name = "Camera", category = "Camera", description = "A scene camera.")
public class Camera extends Component {
    protected Matrix4f view;
    protected Matrix4f projection;
    protected Float fov; // degrees
    public static final float DEFAULT_FOV = 80.0f;

    protected boolean _ownsTransform = false;

    protected boolean mouse_locked = false;
    protected Transform transform;
    protected Integer width, height;

    public Camera(int width, int height) {
        super(EntitySceneManager.getInstance().createEntity());
        name = "CameraComponent";

        init(width, height);
    }

    public Camera(int width, int height, int entity) {
        super(entity);
        name = "CameraComponent";

        init(width, height);
    }

    public Camera(int entity) {
        this(Engine.getScreenWidth(), Engine.getScreenHeight(), entity);
    }

    /**
     * A camera that is not part of any scene (entity -1, its own Transform, nothing registered
     * with the EntitySceneManager). Used for the renderer's fallback camera and the editor camera.
     */
    protected Camera(int width, int height, boolean detached) {
        super(-1);
        name = "CameraComponent";
        view = new Matrix4f().identity();
        fov = DEFAULT_FOV;
        this.width = Math.max(width, 1);
        this.height = Math.max(height, 1);
        projection = perspectiveMatrix((float) Math.toRadians(fov), (float) this.width / this.height, 0.1f, 1000.0f);
        this.transform = new Transform(-1);
        _ownsTransform = true;
    }

    public static Camera detached(int width, int height) {
        return new Camera(width, height, true);
    }

    static {
        ComponentRegistry.register(
                Camera.class,
                entity -> new Camera(entity)
        );
    }

    @Override
    public JsonObject Save() {
        super.Save();
        JsonObject o = new JsonObject();
        o.addProperty("width", width);
        o.addProperty("height", height);
        o.addProperty("fov", fov);
        o.add("transform", transform.Save());
        return o;
    }

    @Override
    public void Load(JsonObject data) {
        super.Load(data);
        width = data.get("width").getAsInt();
        height = data.get("height").getAsInt();
        fov = loadFov(data);
        transform.Load(data.getAsJsonObject("transform"));
        setFov(fov);
    }

    /** Older scenes stored the FOV in radians; anything under ~pi is treated as radians. */
    protected static float loadFov(JsonObject data) {
        if (!data.has("fov") || data.get("fov").isJsonNull()) return DEFAULT_FOV;
        float value = data.get("fov").getAsFloat();
        return value < 3.2f ? (float) Math.toDegrees(value) : value;
    }

    private void init(int width, int height) {
        view = new Matrix4f().identity();
        projection = perspectiveDefaultMatrix(width, height);
        fov = DEFAULT_FOV;

        if (entityHas(Transform.class)) {
            this.transform = entityGet(Transform.class);
            _ownsTransform = false;
        } else {
            this.transform = new Transform(entity);
            EntitySceneManager.getInstance().addComponent(entity, this.transform);
            _ownsTransform = true;
        }

        this.width = width;
        this.height = height;
    }

    @Override
    public void OnUpdate() {

    }



    public void onKeyPress(KeyPressEvent event) {}


    public void rotateViewByAngle(Float angle, Vector3f vec) {
        this.view.rotate(angle, vec);
    }

    /**
     * Translates the camera's transform by the given offset and
     * rebuilds the view matrix to reflect the new position.
     */
    @LuaExpose
    public void translateViewPosition(Vector3f pos) {
        this.transform.position.add(pos);
        updateViewMatrix();
    }

    @LuaExpose
    public void setFov(Float fov, Integer width, Integer height) {
        this.fov = fov;
        this.width = width;
        this.height = height;

        Float rfov = (float) Math.toRadians(fov);
        float aspectRatio = (float) width / height;
        float nearPlane = 0.1f;
        float farPlane = 1000.0f;

        this.projection = perspectiveMatrix(rfov, aspectRatio, nearPlane, farPlane);
    }

    @LuaExpose
    public void setFov(Float fov) {
        this.setFov(fov, this.width, this.height);
    }

    @LuaExpose
    public Float getFov() {
        return fov;
    }

    /** Rebuilds the projection for a new render-target size, keeping the FOV. */
    public void setViewportSize(int width, int height) {
        if (width < 1 || height < 1) return;
        if (this.width != null && this.height != null && this.width == width && this.height == height) return;
        setFov(fov, width, height);
    }

    public boolean ownsTransform() {
        return _ownsTransform;
    }

    public Matrix4f getProjection() {
        return projection;
    }

    public Matrix4f getView() {
        return view;
    }

    public static Matrix4f perspectiveMatrix(float fov, float aspect_ratio, float near_plane, float far_plane) {
        Matrix4f mat = new Matrix4f().identity();
        mat.perspective(fov, aspect_ratio, near_plane, far_plane);
        return mat;
    }

    public static Matrix4f perspectiveDefaultMatrix(int width, int height) {
        float fov = (float) Math.toRadians(80.0f);
        float aspectRatio = (float) width / height;
        float nearPlane = 0.1f;
        float farPlane = 1000.0f;

        return perspectiveMatrix(fov, aspectRatio, nearPlane, farPlane);
    }

    /**
     * Sets the camera's position (stored on the Transform component)
     * and rebuilds the view matrix.
     */
    @LuaExpose
    public void setPosition(Vector3f pos) {
        this.transform.position.set(pos);
        updateViewMatrix();
    }

    @LuaExpose
    public Transform getTransform() {
        return this.transform;
    }

    /** World position. Without a parent this is the Transform's own (live) position vector. */
    @LuaExpose
    public Vector3f getPosition() {
        return transform.parent < 0 ? this.transform.position : this.transform.getWorldPosition();
    }

    public Matrix3f getNormalMatrix() {
        // Extract the 3x3 rotation/scale part from the view matrix
        // For view matrix, we want the inverse transpose of the view's rotation
        Matrix3f normalMatrix = new Matrix3f();
        this.view.get3x3(normalMatrix);
        return normalMatrix.invert().transpose();
    }

    public Matrix4f getStaticViewMatrix() {
        return new Matrix4f(new Matrix3f(view));
    }

    /**
     * Rebuilds the view matrix from the transform's position.
     * Subclasses (e.g. ControllableCamera) can override this to
     * incorporate rotation/front/up vectors as well.
     */
    protected void updateViewMatrix() {
        Vector3f eye = getPosition();
        view.identity();
        view.translate(-eye.x, -eye.y, -eye.z);
    }

    /** Debug frustum lines (editor), created on first use. */
    private transient Mesh wireframe;

    public Mesh toWireframeMesh() {
        Vector3f[] frustumCorners = frustumCorners(this, 10.0f);
        List<Vertex> vertices = new ArrayList<>();

        Vector3f zero = new Vector3f(0f, 0f, 0f);
        Vector2f zero2 = new Vector2f(0f, 0f);

        for (Vector3f corner: frustumCorners) {
            vertices.add(Vertex.createVertex(corner, zero, zero2, zero, zero));
        }

        final int[] edgeIndices = {
                0,1, 1,3, 3,2, 2,0,   // near rectangle
                4,5, 5,7, 7,6, 6,4,   // far rectangle
                0,4, 1,5, 2,6, 3,7    // sides
        };

        // One frustum mesh per camera, reused: only the corner positions are re-uploaded.
        if (wireframe == null) {
            IntBuffer indices = BufferUtils.createIntBuffer(edgeIndices.length);
            for (int i : edgeIndices) indices.put(i);
            indices.flip();
            wireframe = new Mesh(vertices, indices, new ArrayList<>());
        } else {
            wireframe.updateVertices(vertices);
        }
        return wireframe;


    }

    public static Vector3f[] frustumCorners(Camera cam, float displayFar) {
        Matrix4f invViewProj = new Matrix4f(cam.getProjection()).mul(cam.getView()).invert();
        Vector3f[] c = new Vector3f[8];
        for (int i = 0; i < 8; i++) {
            c[i] = invViewProj.transformProject(new Vector3f(
                    (i & 1) == 0 ? -1 : 1,
                    (i & 2) == 0 ? -1 : 1,
                    (i & 4) == 0 ? -1 : 1));
        }
        // Your far plane is at 1000, which would draw lines across the whole map. Pull the far
        // corners back along their edges to a readable distance.
        float near = 0.1f, far = 1000f;   // what Camera.setFov uses
        float t = (displayFar - near) / (far - near);
        for (int i = 0; i < 4; i++) c[i + 4] = new Vector3f(c[i]).lerp(c[i + 4], t);
        return c;
    }

    public Mesh toWireframeMesh() {
        Vector3f[] frustumCorners = frustumCorners(this, 10.0f);
        List<Vertex> vertices = new ArrayList<>();

        Vector3f zero = new Vector3f(0f, 0f, 0f);
        Vector2f zero2 = new Vector2f(0f, 0f);

        for (Vector3f corner: frustumCorners) {
            vertices.add(Vertex.createVertex(corner, zero, zero2, zero, zero));
        }

        final int[] edgeIndices = {
                0,1, 1,3, 3,2, 2,0,   // near rectangle
                4,5, 5,7, 7,6, 6,4,   // far rectangle
                0,4, 1,5, 2,6, 3,7    // sides
        };

        IntBuffer indices = BufferUtils.createIntBuffer(edgeIndices.length);
        for (int i : edgeIndices) indices.put(i);
        indices.flip();

        Mesh mesh = new Mesh(vertices, indices, new ArrayList<>());
        return mesh;


    }

    public static Vector3f[] frustumCorners(Camera cam, float displayFar) {
        Matrix4f invViewProj = new Matrix4f(cam.getProjection()).mul(cam.getView()).invert();
        Vector3f[] c = new Vector3f[8];
        for (int i = 0; i < 8; i++) {
            c[i] = invViewProj.transformProject(new Vector3f(
                    (i & 1) == 0 ? -1 : 1,
                    (i & 2) == 0 ? -1 : 1,
                    (i & 4) == 0 ? -1 : 1));
        }
        // Your far plane is at 1000, which would draw lines across the whole map. Pull the far
        // corners back along their edges to a readable distance.
        float near = 0.1f, far = 1000f;   // what Camera.setFov uses
        float t = (displayFar - near) / (far - near);
        for (int i = 0; i < 4; i++) c[i + 4] = new Vector3f(c[i]).lerp(c[i + 4], t);
        return c;
    }

    @LuaExpose
    public void unlockMouse() {
        glfwSetInputMode(Engine.getWindow(), GLFW_CURSOR, GLFW_CURSOR_NORMAL);
        mouse_locked = false;
    }

    @LuaExpose
    public void lockMouse() {
        glfwSetInputMode(Engine.getWindow(), GLFW_CURSOR, GLFW_CURSOR_DISABLED);
        mouse_locked = true;
    }

    @LuaExpose
    public void toggleMouseLock() {
        if (mouse_locked) {
            unlockMouse();
        } else {
            lockMouse();
        }
    }
}
