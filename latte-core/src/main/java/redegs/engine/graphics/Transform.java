package redegs.engine.graphics;

import com.google.gson.JsonObject;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import redegs.engine.engine.gson.Save;
import redegs.engine.engine.system.script.LuaExpose;
import redegs.engine.engine.system.component.Component;
import redegs.engine.engine.system.component.ComponentMeta;
import redegs.engine.engine.system.component.ComponentRegistry;

@ComponentMeta(name = "Transform", category = "3D", description = "Manages position, rotation and scale of an entity.")
public class Transform extends Component {

    public Vector3f position = new Vector3f();
    public Vector3f rotation = new Vector3f();
    public Vector3f scale = new Vector3f(1, 1, 1);


    protected final Vector3f originOffset = new Vector3f(0, 0, 0);
    public Matrix4f model_matrix = new Matrix4f().identity();

    public Transform(int entity) {
        super(entity);
        this.name = "Transform";
    }

    static {

        ComponentRegistry.register(
                Transform.class,
                entity -> new Transform(entity)
        );
    }

    @Override
    public JsonObject Save() {
        super.Save();
        JsonObject o = new JsonObject();
        o.add("position", Save.Vec3ToJson(position));
        o.add("rotation", Save.Vec3ToJson(rotation));
        o.add("scale", Save.Vec3ToJson(scale));
        return o;
    }

    @Override
    public void Load(JsonObject data) {
        super.Load(data);

        position = Save.JsonToVec3(data.getAsJsonObject("position"));
        rotation = Save.JsonToVec3(data.getAsJsonObject("rotation"));
        scale    = Save.JsonToVec3(data.getAsJsonObject("scale"));
        updateModelMatrix(); // rebuild derived state immediately after load
    }

    public void updateModelMatrix() {
        model_matrix.identity()
                .translate(position)
                .rotateXYZ(
                        (float) Math.toRadians(rotation.x),
                        (float) Math.toRadians(rotation.y),
                        (float) Math.toRadians(rotation.z)
                )
                .scale(scale)
                .translate(originOffset);
    }

    public void setPosition(Vector3f pos) {
        this.position.set(pos);
    }








    @LuaExpose
    public void setPosition(float x, float y, float z) {
        setPosition(new Vector3f(x, y, z));
    }

    @LuaExpose
    public Vector3f getPosition() {
        return this.position;
    }

    @LuaExpose
    public void setRotation(float x, float y, float z) {
        this.rotation.set(new Vector3f(x, y, z));
    }

    @LuaExpose
    public Vector3f getRotation() {
        return this.rotation;
    }

    @LuaExpose
    public void setScale(float x, float y, float z) {
        this.scale.set(new Vector3f(x, y, z));
    }

    @LuaExpose
    public Vector3f getScale() {
        return this.scale;
    }
}