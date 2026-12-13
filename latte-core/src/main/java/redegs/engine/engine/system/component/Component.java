package redegs.engine.engine.system.component;

import com.google.gson.JsonObject;
import org.joml.Vector3f;
import redegs.engine.engine.system.EntitySceneManager;
import redegs.engine.engine.system.script.LuaExpose;
import redegs.engine.graphics.Shader;
import redegs.engine.graphics.lights.DirectionalLightSource;

public class Component {
    protected String name;
    protected int entity;

    /** Cached Lua wrapper for this component (built once by ScriptAPI, collected with the component). */
    private transient Object scriptHandle;

    public Component(int entity) {
        this.entity = entity;
        this.name = "GenericComponent";
    }

    static {
        ComponentRegistry.register(
                Component.class,
                entity -> new Component(entity)
        );
    }

    public void OnUpdate() {}
    /** Called at a fixed rate while playing (EntitySceneManager.FIXED_TIMESTEP), before each physics step. */
    public void OnFixedUpdate(float dt) {}
    /** Check if the entity this component belongs to also has another component type. */
    protected <T> boolean entityHas(Class<T> type) {
        return EntitySceneManager.getInstance().hasComponent(entity, type);
    }

    /** Get a sibling component from the same entity. */
    protected <T> T entityGet(Class<T> type) {
        return EntitySceneManager.getInstance().getComponent(entity, type);
    }




    public void OnDelete() {}

    /**
     * Frees GPU/native objects this component owns itself (never shared assets such as cached meshes
     * or textures). Called when the entity is destroyed, when the component is removed, and when its
     * whole scene is thrown away (stopping play, opening another scene). Must be safe to call twice.
     */
    public void releaseResources() {}

    public void Draw(Shader shader) {}

    public JsonObject Save() {
        return new JsonObject();
    }

    /**
     * Puts an existing component back into the state {@code data} (from Save()) describes: undo/redo
     * and multi-entity editing. Default: Load. Components whose Load is expensive (it reloads files)
     * override this to skip the work when the file didn't change.
     */
    public void restore(JsonObject data) {
        Load(data);
    }

    /** Restore this component's state from JSON produced by Save(). Default: no-op. */
    public void Load(JsonObject data) {
        // no-op by default — components with no save-worthy state don't need to override
    }

    @LuaExpose
    public String getName(){
        return name;
    };

    @LuaExpose
    public int getEntity() {
        return this.entity;
    }

    public Object getScriptHandle() {
        return scriptHandle;
    }

    public void setScriptHandle(Object scriptHandle) {
        this.scriptHandle = scriptHandle;
    }

}
