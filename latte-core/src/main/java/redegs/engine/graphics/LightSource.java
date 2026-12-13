package redegs.engine.graphics;

import com.google.gson.JsonObject;
import org.joml.Vector3f;
import redegs.engine.engine.gson.Save;
import redegs.engine.engine.system.EntitySceneManager;
import redegs.engine.engine.system.component.Component;
import redegs.engine.engine.system.script.LuaExpose;

public class LightSource extends Component {
    public Vector3f position;
    public Vector3f color;
    public float intensity;
    /**
     * Static lights keep their shadow map and redraw it only when the light, or something in its range,
     * moves or changes. Dynamic lights redraw it every frame (for shadows of things the engine can't see
     * change, like animated meshes; or to keep the cost the same every frame).
     */
    public boolean isStatic = false;

    protected Transform transform;
    protected boolean _ownsTransform = false;


    public LightSource(Vector3f position, Vector3f color, float intensity, int entity) {
        super(entity);
        init(position, color, intensity);
    }

    public LightSource(Vector3f position, Vector3f color, float intensity) {
        super(EntitySceneManager.getInstance().createEntity());
        init(position, color, intensity);
    }

    private void init(Vector3f position, Vector3f color, float intensity) {
        name = "LightSourceComponent";

        this.position = position;
        this.color = color;
        this.intensity = intensity;

        if (entityHas(Transform.class)) {
            // Added to an entity that is already placed: the light goes where the entity is
            // (it used to move the entity to the light's default position, the origin).
            this.transform = entityGet(Transform.class);
            _ownsTransform = false;
            this.position.set(transform.getWorldPosition());
        } else {
            this.transform = new Transform(entity);
            EntitySceneManager.getInstance().addComponent(entity, this.transform);
            _ownsTransform = true;
            this.transform.position.set(position);
        }
    }

    @Override
    public JsonObject Save() {
        super.Save();
        JsonObject o = new JsonObject();
        o.add("position", Save.Vec3ToJson(position));
        o.add("color", Save.Vec3ToJson(color));
        o.addProperty("intensity", intensity);
        return o;
    }

    @Override
    public void Load(JsonObject data) {
        super.Load(data);
        position = Save.JsonToVec3(data.getAsJsonObject("position"));
        color = Save.JsonToVec3(data.getAsJsonObject("color"));
        intensity = data.get("intensity").getAsFloat();
    }



    public boolean ownsTransform() {
        return _ownsTransform;
    }

    @LuaExpose
    public Transform getTransform() {
        return transform;
    }

    @LuaExpose
    public Vector3f getPosition() {
        return position;
    }

    @LuaExpose
    public void setPosition(float x, float y, float z) {
        position.set(x, y, z);
        transform.position.set(position);
    }

    @LuaExpose
    public Vector3f getColor() {
        return color;
    }

    @LuaExpose
    public void setColor(float r, float g, float b) {
        color.set(r, g, b);
    }

    @LuaExpose
    public boolean getStatic() {
        return isStatic;
    }

    @LuaExpose
    public void setStatic(boolean isStatic) {
        this.isStatic = isStatic;
    }

    @LuaExpose
    public float getIntensity() {
        return intensity;
    }

    @LuaExpose
    public void setIntensity(float intensity) {
        this.intensity = intensity;
    }

    @Override
    public void OnUpdate() {
        super.OnUpdate();
        if (entityHas(Transform.class)) {
            this.transform = entityGet(Transform.class);
            this._ownsTransform = false;
        }

        position.set(transform.getWorldPosition());
    }
}
