package redegs.engine.engine.components;

import com.google.gson.JsonObject;
import org.joml.Vector3f;
import redegs.engine.engine.system.EntitySceneManager;
import redegs.engine.engine.system.component.Component;
import redegs.engine.engine.system.component.ComponentMeta;
import redegs.engine.engine.system.component.ComponentRegistry;
import redegs.engine.engine.system.script.LuaExpose;
import redegs.engine.graphics.*;

@ComponentMeta(name = "Billboard", category = "3D", description = "A 3D Camera-Fixed Quad with a Texture.")
public class Billboard extends Component  {
    protected Mesh mesh;
    protected Texture texture;
    protected Transform transform;

    protected boolean _ownsTransform;

    protected float size = 1.0f;
    protected boolean ylock = false;
    protected boolean ontop = true;

    public Billboard(Texture texture) {
        super(EntitySceneManager.getInstance().createEntity());
        init();
        this.texture = texture;
    }

    public Billboard(String path) {
        super(EntitySceneManager.getInstance().createEntity());
        init();
        this.texture = new Texture(path);
    }

    public Billboard(Texture texture, int entity) {
        super(entity);
        init();
        this.texture = texture;

    }

    public Billboard(String path, int entity) {
        super(entity);
        init();
        this.texture = new Texture(path);

    }

    public Billboard(int entity) {
        super(entity);
        init();
    }

    /** An editor-only icon: belongs to no entity and is never added to a scene (so it is never saved). */
    public static Billboard editorIcon(Texture texture) {
        return new Billboard(texture, null);
    }

    private Billboard(Texture texture, Void detached) {
        super(-1);
        this.name = "BillboardComponent";
        this.mesh = MeshPrimitives.quad();
        this.transform = new Transform(-1);
        this._ownsTransform = true;
        this.texture = texture;
        setPosition(transform.position);
    }

    public void init() {
        this.name = "BillboardComponent";
        this.mesh = MeshPrimitives.quad();
        this.texture = null;

        if (entityHas(Transform.class)) {
            this.transform = entityGet(Transform.class);
            _ownsTransform = false;

        } else {
            this.transform = new Transform(entity);
            EntitySceneManager.getInstance().addComponent(entity, this.transform);
            _ownsTransform = true;
        }
        setPosition(transform.position);
    }

    static {
        ComponentRegistry.register(
                Billboard.class,
                entity -> new Billboard(entity)
        );
    }

    @Override
    public JsonObject Save() {
        super.Save();
        JsonObject o = new JsonObject();
        o.add("texture", texture.Save());
        o.addProperty("size", size);
        o.addProperty("ylock", ylock);
        o.addProperty("ontop", ontop);

        return o;
    }

    @Override
    public void Load(JsonObject data) {
        super.Load(data);
        texture = Texture.fromJson(data.getAsJsonObject("texture"), entity);
        size = data.get("size").getAsFloat();
        ylock = data.get("ylock").getAsBoolean();
        ontop = data.get("ontop").getAsBoolean();
    }


    @Override
    public void OnUpdate() {
        super.OnUpdate();
        if (entityHas(Transform.class)) {
            this.transform = entityGet(Transform.class);
            this._ownsTransform = false;
        }
    }

    /** Frees the quad's GL objects (for editor icons that are thrown away). */
    public void destroyMesh() {
        if (mesh != null) mesh.destroy();
        mesh = null;
    }

    @Override
    public void Draw(Shader shader) {
        if (texture == null || mesh == null) return;

        transform.model_matrix.translation(transform.getWorldPosition());
        shader.setUniformMat4("model", transform.model_matrix);
        texture.use(0, shader, "tex");
        mesh.DrawNoMaterials(shader);
    }

    @LuaExpose
    public void setPosition(Vector3f pos) {
        this.transform.position.set(pos);

        transform.model_matrix.identity();
        transform.model_matrix.translate(
                this.transform.position.x,
                this.transform.position.y,
                this.transform.position.z
        );
    }

    /** World position (through any parents). */
    @LuaExpose
    public Vector3f getPosition() {
        return transform.getWorldPosition();
    }

    public Texture getTexture() {
        return texture;
    }

    public void setTexture(Texture texture) {
        this.texture = texture;
    }

    @LuaExpose
    public void setOntop(boolean value) {
        this.ontop = value;
    }

    @LuaExpose
    public boolean getOntop() {
        return this.ontop;
    }

    @LuaExpose
    public void setSize(float size) {
        this.size = size;
    }

    @LuaExpose
    public float getSize() {
        return size;
    }

    @LuaExpose
    public void setYLock(boolean value) {
        this.ylock = value;
    }

    @LuaExpose
    public boolean getYLock() {
        return ylock;
    }
}
