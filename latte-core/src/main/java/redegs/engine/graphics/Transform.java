package redegs.engine.graphics;

import com.google.gson.JsonObject;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import redegs.engine.engine.system.EntitySceneManager;
import redegs.engine.engine.system.scene.Scene;
import redegs.engine.engine.gson.Save;
import redegs.engine.engine.system.script.LuaExpose;
import redegs.engine.engine.system.component.Component;
import redegs.engine.engine.system.component.ComponentMeta;
import redegs.engine.engine.system.component.ComponentRegistry;

import java.util.ArrayList;
import java.util.List;

@ComponentMeta(name = "Transform", category = "3D", description = "Manages position, rotation and scale of an entity.")
public class Transform extends Component {
    /** Deeper parent chains than this are treated as broken (guards against loops in hand-edited files). */
    private static final int MAX_DEPTH = 64;

    /**
     * Entity whose Transform this one is relative to, or -1 for none. With a parent, position,
     * rotation and scale are local (relative to the parent); without one they are the world values.
     * Change it with {@link #setParent} so loops are refused.
     */
    public int parent = -1;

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
        if (parent >= 0) o.addProperty("parent", parent);
        return o;
    }

    @Override
    public void Load(JsonObject data) {
        super.Load(data);

        position = Save.JsonToVec3(data.getAsJsonObject("position"));
        rotation = Save.JsonToVec3(data.getAsJsonObject("rotation"));
        scale    = Save.JsonToVec3(data.getAsJsonObject("scale"));
        parent   = data.has("parent") ? data.get("parent").getAsInt() : -1;
        updateModelMatrix(); // rebuild derived state immediately after load
    }

    public void updateModelMatrix() {
        model_matrix.set(getWorldMatrix()).translate(originOffset);
    }

    // ------------------------------------------------------------------
    // Hierarchy
    // ------------------------------------------------------------------

    /** T(position) * R(rotation, XYZ degrees) * S(scale): this Transform relative to its parent. */
    public Matrix4f getLocalMatrix(Matrix4f dest) {
        return dest.translation(position)
                .rotateXYZ((float) Math.toRadians(rotation.x), (float) Math.toRadians(rotation.y), (float) Math.toRadians(rotation.z))
                .scale(scale);
    }

    /** The parent's Transform, or null (no parent, or the parent entity has no Transform / was deleted). */
    public Transform getParentTransform() {
        if (parent < 0 || parent == entity || entity < 0) return null;
        try {
            return EntitySceneManager.getInstance().getComponent(parent, Transform.class);
        } catch (RuntimeException e) {
            return null;
        }
    }

    public boolean hasParent() {
        return getParentTransform() != null;
    }

    /** Parent's world matrix times the local one; a new matrix, recomputed on every call. */
    public Matrix4f getWorldMatrix() {
        return worldMatrix(new Matrix4f(), 0);
    }

    private Matrix4f worldMatrix(Matrix4f dest, int depth) {
        getLocalMatrix(dest);
        Transform p = depth < MAX_DEPTH ? getParentTransform() : null;
        if (p != null) p.worldMatrix(new Matrix4f(), depth + 1).mul(dest, dest);
        return dest;
    }

    /** World matrix of the parent (identity without one). */
    public Matrix4f getParentWorldMatrix() {
        Transform p = getParentTransform();
        return p == null ? new Matrix4f() : p.getWorldMatrix();
    }

    @LuaExpose
    public Vector3f getWorldPosition() {
        if (!hasParent()) return new Vector3f(position);
        return getWorldMatrix().getTranslation(new Vector3f());
    }

    /** World rotation as XYZ Euler angles in degrees (same convention as {@link #rotation}). */
    @LuaExpose
    public Vector3f getWorldRotation() {
        if (!hasParent()) return new Vector3f(rotation);
        Vector3f e = getWorldMatrix().normalize3x3().getEulerAnglesXYZ(new Vector3f());
        return e.set((float) Math.toDegrees(e.x), (float) Math.toDegrees(e.y), (float) Math.toDegrees(e.z));
    }

    public void setWorldPosition(Vector3f world) {
        if (!hasParent()) { position.set(world); return; }
        getParentWorldMatrix().invert().transformPosition(world, position);
    }

    @LuaExpose
    public void setWorldPosition(float x, float y, float z) {
        setWorldPosition(new Vector3f(x, y, z));
    }

    /** Sets the rotation so the world rotation becomes {@code degrees} (XYZ Euler). */
    public void setWorldRotation(Vector3f degrees) {
        if (!hasParent()) { rotation.set(degrees); return; }
        Matrix3f parentRot = getParentWorldMatrix().normalize3x3().get3x3(new Matrix3f());
        Matrix3f world = new Matrix3f().rotateXYZ((float) Math.toRadians(degrees.x), (float) Math.toRadians(degrees.y), (float) Math.toRadians(degrees.z));
        Vector3f e = parentRot.transpose().mul(world).getEulerAnglesXYZ(new Vector3f());
        rotation.set((float) Math.toDegrees(e.x), (float) Math.toDegrees(e.y), (float) Math.toDegrees(e.z));
    }

    @LuaExpose
    public int getParent() {
        return hasParent() ? parent : -1;
    }

    /** Parents this entity to {@code newParent} (-1 for none), keeping where it is in the world. */
    @LuaExpose
    public boolean setParent(int newParent) {
        return setParent(newParent, true);
    }

    /**
     * Parents this entity to {@code newParent} (-1 for none). With {@code keepWorld}, the local values
     * are recomputed so the entity doesn't move; otherwise they are kept and it moves with the new parent.
     * Returns false (and changes nothing) if that would put the entity inside itself.
     */
    public boolean setParent(int newParent, boolean keepWorld) {
        if (newParent < 0) newParent = -1;
        if (newParent == entity && newParent >= 0) return false;
        // Refuse loops: the new parent must not be this entity or one of its descendants.
        Transform t = newParent >= 0 ? EntitySceneManager.getInstance().getComponent(newParent, Transform.class) : null;
        if (newParent >= 0 && t == null) return false;
        for (int depth = 0; t != null && depth < MAX_DEPTH; depth++) {
            if (t == this) return false;
            t = t.getParentTransform();
        }

        Matrix4f world = keepWorld ? getWorldMatrix() : null;
        parent = newParent;
        if (keepWorld) {
            Matrix4f local = getParentWorldMatrix().invert().mul(world);
            local.getTranslation(position);
            local.getScale(scale);
            Vector3f e = local.normalize3x3(new Matrix4f()).getEulerAnglesXYZ(new Vector3f());
            rotation.set((float) Math.toDegrees(e.x), (float) Math.toDegrees(e.y), (float) Math.toDegrees(e.z));
        }
        updateModelMatrix();
        return true;
    }

    /** Entities whose Transform has {@code entity} as parent, in id order. */
    public static List<Integer> childrenOf(Scene scene, int entity) {
        List<Integer> out = new ArrayList<>();
        if (scene == null || entity < 0) return out;
        for (Transform t : scene.getStore(Transform.class).toList()) {
            if (t.parent == entity && t.getEntity() != entity) out.add(t.getEntity());
        }
        out.sort(null);
        return out;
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