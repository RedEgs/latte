package redegs.engine.graphics.lights;

import com.google.gson.JsonObject;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import redegs.engine.engine.gson.Save;
import redegs.engine.engine.system.EntitySceneManager;
import redegs.engine.engine.system.component.Component;
import redegs.engine.engine.system.component.ComponentMeta;
import redegs.engine.engine.system.component.ComponentRegistry;
import redegs.engine.engine.system.script.LuaExpose;
import redegs.engine.graphics.Transform;

@ComponentMeta(name = "Directional Light", category = "Lighting", description = "A directional light source.")
public class DirectionalLightSource extends Component {


    public Vector3f direction;
    public Vector3f ambient;
    public Vector3f diffuse;
    public Vector3f specular;
    /** Static: the sun's shadow cascades are redrawn only when they move (the camera or the sun turns) or a caster changes. */
    public boolean isStatic = false;

    protected Transform transform;
    private boolean _ownsTransform = false;


    public DirectionalLightSource(Vector3f direction, Vector3f ambient, Vector3f diffuse, Vector3f specular, int entity) {
        super(entity);
        name = "DirectionalLightSourceComponent";

        this.direction = direction;
        this.ambient = ambient;
        this.diffuse = diffuse;
        this.specular = specular;

        if (entityHas(Transform.class)) {
            this.transform = entityGet(Transform.class);
            _ownsTransform = false;
        } else {
            this.transform = new Transform(entity);
            _ownsTransform = true;
        }

        initRotationFromDirection();
    }

    public DirectionalLightSource(Vector3f direction, Vector3f ambient, Vector3f diffuse, Vector3f specular) {
        super(EntitySceneManager.getInstance().createEntity());
        name = "DirectionalLightSourceComponent";

        this.direction = direction;
        this.ambient = ambient;
        this.diffuse = diffuse;
        this.specular = specular;

        if (entityHas(Transform.class)) {
            this.transform = entityGet(Transform.class);
            _ownsTransform = false;
        } else {
            this.transform = new Transform(entity);
            _ownsTransform = true;
        }
        initRotationFromDirection();
    }

    public DirectionalLightSource(int entity) {
        super(entity);
        name = "DirectionalLightSourceComponent";

        this.direction = new Vector3f(0, 0, 0);
        this.ambient = new Vector3f(0, 0, 0);;
        this.diffuse = new Vector3f(0, 0, 0);;
        this.specular = new Vector3f(0, 0, 0);;

        if (entityHas(Transform.class)) {
            this.transform = entityGet(Transform.class);
            _ownsTransform = false;
        } else {
            this.transform = new Transform(entity);
            _ownsTransform = true;
        }
        initRotationFromDirection();
    }

    public DirectionalLightSource() {
        super(EntitySceneManager.getInstance().createEntity());
        name = "DirectionalLightSourceComponent";

        this.direction = new Vector3f(0, 0, 0);
        this.ambient = new Vector3f(0, 0, 0);;
        this.diffuse = new Vector3f(0, 0, 0);;
        this.specular = new Vector3f(0, 0, 0);;

        if (entityHas(Transform.class)) {
            this.transform = entityGet(Transform.class);
            _ownsTransform = false;
        } else {
            this.transform = new Transform(entity);
            _ownsTransform = true;
        }
        initRotationFromDirection();
    }

    static {
        ComponentRegistry.register(
                DirectionalLightSource.class,
                entity -> new DirectionalLightSource(new Vector3f(0), new Vector3f(.5f), new Vector3f(.5f), new Vector3f(.5f), entity)
        );
    }

    @LuaExpose
    public boolean getStatic() {
        return isStatic;
    }

    @LuaExpose
    public void setStatic(boolean isStatic) {
        this.isStatic = isStatic;
    }

    @Override
    public JsonObject Save() {
        super.Save();
        JsonObject o = new JsonObject();
        o.add("direction", Save.Vec3ToJson(direction));
        o.add("ambient", Save.Vec3ToJson(ambient));
        o.add("diffuse", Save.Vec3ToJson(diffuse));
        o.add("specular", Save.Vec3ToJson(specular));
        o.addProperty("static", isStatic);
        return o;
    }

    @Override
    public void Load(JsonObject data) {
        super.Load(data);
        direction = Save.JsonToVec3(data.getAsJsonObject("direction"));
        // The rotation drives the direction every frame, so bring it in line with what was saved.
        initRotationFromDirection();
        ambient = Save.JsonToVec3(data.getAsJsonObject("ambient"));
        diffuse    = Save.JsonToVec3(data.getAsJsonObject("diffuse"));
        specular    = Save.JsonToVec3(data.getAsJsonObject("specular"));
        isStatic = data.has("static") && data.get("static").getAsBoolean();

    }

    /**
     * Derives an initial yaw/pitch (stored in transform.rotation.y / .x)
     * from the given direction vector, so the inspector starts in sync.
     */
    private void initRotationFromDirection() {
        // A zero or NaN direction would make the rotation NaN, and the light would stay broken
        // (OnUpdate rebuilds the direction from the rotation). Fall back to a sun shining down at an angle.
        if (!direction.isFinite() || direction.lengthSquared() < 1e-8f) {
            direction.set(-0.4f, -1f, -0.3f);
        }
        direction.normalize();
        Vector3f d = new Vector3f(direction);

        float pitch = (float) Math.toDegrees(Math.asin(d.y));
        float yaw = (float) Math.toDegrees(Math.atan2(d.z, d.x));

        transform.rotation.x = pitch;
        transform.rotation.y = yaw;
    }

    /**
     * Recomputes the direction vector from transform.rotation
     * (rotation.y = yaw, rotation.x = pitch), matching the same
     * convention used by ControllableCamera.
     */
    @Override
    public void OnUpdate() {
        super.OnUpdate();
        // The direction follows the transform's rotation (previously only while the inspector was open).
        updateDirectionFromRotation();
    }

    public boolean ownsTransform() {
        return _ownsTransform;
    }

    public void updateDirectionFromRotation() {
        float yaw = transform.rotation.y;
        float pitch = transform.rotation.x;

        float x = (float) (Math.cos(Math.toRadians(yaw)) * Math.cos(Math.toRadians(pitch)));
        float y = (float) Math.sin(Math.toRadians(pitch));
        float z = (float) (Math.sin(Math.toRadians(yaw)) * Math.cos(Math.toRadians(pitch)));

        direction.set(x, y, z).normalize();
    }


    @LuaExpose
    public Transform getTransform() {
        return transform;
    }

    @LuaExpose
    public Vector3f getDirection() {
        return direction;
    }

    @LuaExpose
    public void setDirection(float x, float y, float z) {
        direction.set(x, y, z).normalize();
        initRotationFromDirection();
    }

    @LuaExpose
    public Vector3f getAmbient() {
        return ambient;
    }

    @LuaExpose
    public void setAmbient(float r, float g, float b) {
        ambient.set(r, g, b);
    }

    @LuaExpose
    public Vector3f getDiffuse() {
        return diffuse;
    }

    @LuaExpose
    public void setDiffuse(float r, float g, float b) {
        diffuse.set(r, g, b);
    }

    @LuaExpose
    public Vector3f getSpecular() {
        return specular;
    }

    @LuaExpose
    public void setSpecular(float r, float g, float b) {
        specular.set(r, g, b);
    }

    /** How far the sun's shadow volume reaches towards the light, in multiples of halfSize (catches tall casters). */
    public static final float SHADOW_DEPTH_TOWARDS_LIGHT = 3f;
    /** How far it reaches past the center, away from the light (covers the corners of the box). */
    public static final float SHADOW_DEPTH_AWAY = 2f;

    /**
     * The sun's shadow matrix: an orthographic box of +-halfSize around {@code center} (normally the camera),
     * looking along the light's direction. The box is moved in whole shadow-map texels so shadow edges don't
     * shimmer while the camera moves.
     */
    public static Matrix4f calculateLightSpaceMatrix(Vector3f direction, Vector3f center, float halfSize, int mapSize) {
        Vector3f dir = new Vector3f(direction);
        if (!dir.isFinite() || dir.lengthSquared() < 1e-8f) dir.set(-0.4f, -1f, -0.3f);
        dir.normalize();
        // lookAt breaks down when the up vector is parallel to the view direction (sun straight overhead).
        Vector3f up = Math.abs(dir.y) > 0.99f ? new Vector3f(0, 0, 1) : new Vector3f(0, 1, 0);

        // Rotation only: light space looks down -z along the light's direction.
        Matrix4f view = new Matrix4f().lookAt(new Vector3f(), dir, up);
        Vector3f c = view.transformPosition(new Vector3f(center));

        float texel = 2f * halfSize / mapSize;
        c.x = (float) Math.floor(c.x / texel) * texel;
        c.y = (float) Math.floor(c.y / texel) * texel;

        float depth = -c.z; // distance of the center along the light direction
        return new Matrix4f()
                .ortho(c.x - halfSize, c.x + halfSize, c.y - halfSize, c.y + halfSize,
                        depth - SHADOW_DEPTH_TOWARDS_LIGHT * halfSize, depth + SHADOW_DEPTH_AWAY * halfSize)
                .mul(view);
    }
}
