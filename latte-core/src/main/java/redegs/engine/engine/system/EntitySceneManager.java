package redegs.engine.engine.system;

import redegs.engine.engine.components.ControllableCamera;
import redegs.engine.engine.system.component.Component;
import redegs.engine.engine.system.component.ComponentStore;
import redegs.engine.engine.system.component.PendingEntityStaging;
import redegs.engine.engine.system.scene.EntityInfo;
import redegs.engine.engine.system.scene.Scene;
import redegs.engine.engine.system.scene.SceneRegistry;
import redegs.engine.engine.system.scene.SceneRenderSync;
import redegs.engine.graphics.system.render.Renderer;

import java.util.*;
import java.util.function.Function;


public final class EntitySceneManager {
    private static EntitySceneManager INSTANCE;

    private final SceneRegistry sceneRegistry = new SceneRegistry();
    private final PendingEntityStaging staging = new PendingEntityStaging();

    /** Length of one gameplay/physics step, in seconds. Steps run at this rate whatever the frame rate. */
    public static float FIXED_TIMESTEP = 1f / 60f;
    /** Most steps in one frame; after a long stall the rest is dropped (the game slows instead of freezing). */
    public static int MAX_STEPS_PER_FRAME = 5;
    /** Time not yet simulated, carried to the next frame (always less than one step after a frame). */
    private double accumulator = 0;
    private float interpolationAlpha = 0;

    private Renderer current_renderer;
    private SceneRenderSync renderSync;

    /** Scene being built by SceneLoader; entity/component calls go to it instead of the current scene. */
    private Scene loadingScene;

    public EntitySceneManager() {}

    /**
     * While a scene is loading, components that look up siblings (e.g. Model finding its Transform)
     * must see the scene being built, not whichever scene is currently shown.
     */
    public void beginLoading(Scene scene) {
        loadingScene = scene;
    }

    public void endLoading() {
        loadingScene = null;
    }

    /** How far the current frame is between the last fixed step and the next (0..1). */
    public float getInterpolationAlpha() {
        return interpolationAlpha;
    }

    private Scene activeScene() {
        return loadingScene != null ? loadingScene : sceneRegistry.getCurrentScene();
    }

    public static EntitySceneManager getInstance() {
        if (INSTANCE == null) {
            INSTANCE = new EntitySceneManager();
        }
        return INSTANCE;
    }

    // ------------------------------------------------------------------
    // Frame execution
    // ------------------------------------------------------------------

    public void Execute(double delta_time, double elapsed_time) {
        Scene scene = sceneRegistry.getCurrentScene();

        if (scene != null) {
            // Procedural meshes whose recipe changed are rebuilt first, so physics and rendering see the new shape.
            redegs.engine.graphics.procedural.ProceduralMesh.syncAll(scene);
            // Fixed steps first (OnFixedUpdate, then physics), as many as the elapsed time covers, then the
            // per-frame OnUpdate. Physics-driven Transforms are shown blended between the last two steps.
            redegs.engine.physics.Physics.beginFrame(scene);
            int steps = 0;
            if (redegs.Engine.isPlaying()) {
                accumulator += delta_time;
                while (accumulator >= FIXED_TIMESTEP && steps < MAX_STEPS_PER_FRAME) {
                    scene.FixedUpdate(FIXED_TIMESTEP);
                    redegs.engine.physics.Physics.step(FIXED_TIMESTEP);
                    accumulator -= FIXED_TIMESTEP;
                    steps++;
                }
                if (accumulator >= FIXED_TIMESTEP) accumulator %= FIXED_TIMESTEP; // fell behind: drop the backlog
                interpolationAlpha = (float) (accumulator / FIXED_TIMESTEP);
            } else {
                accumulator = 0;
                interpolationAlpha = 0;
            }
            redegs.engine.physics.Physics.endFrame(interpolationAlpha, steps);

            redegs.engine.engine.system.script.ScriptManager.preUpdate(scene);   // OnEnable/OnDisable, input events
            scene.Update(delta_time, elapsed_time);
            redegs.engine.engine.system.script.ScriptManager.lateUpdate(scene);
            if (renderSync != null) {
                renderSync.sync(scene);
            }
        } else {
            System.err.println("No scenes exist.");
        }

        if (current_renderer != null) {
            current_renderer.Execute(delta_time, elapsed_time);
        } else {
            System.err.println("No renderer has been set.");
        }
    }

    // ------------------------------------------------------------------
    // Scene management
    // ------------------------------------------------------------------

    public void AddScene(Scene scene, String name) {
        boolean wasEmpty = sceneRegistry.getCurrentScene() == null;
        sceneRegistry.addScene(name, scene);

        // If this is the first scene ever added, treat it as activation.
        if (wasEmpty && sceneRegistry.getCurrentScene() == scene) {
            activateScene(scene, name);
        }
    }

    /** Adds a scene, replacing any scene already registered under that name (e.g. reopening a file). */
    public void ReplaceScene(String name, Scene scene) {
        Scene previous = sceneRegistry.getScene(name);
        boolean wasCurrent = sceneRegistry.getCurrentScene() != null
                && sceneRegistry.getCurrentScene() == previous;
        sceneRegistry.putScene(name, scene);
        if (previous != null && previous != scene) previous.dispose();   // e.g. the played scene after Stop
        if (wasCurrent || sceneRegistry.getCurrentScene() == scene) {
            sceneRegistry.setCurrentScene(name);
            activateScene(scene, name);
        }
    }

    /**
     * Drops every loaded scene except the current one, freeing their GPU resources. For the editor,
     * where opening a scene replaces the previous one instead of keeping both loaded.
     */
    public void unloadOtherScenes() {
        for (Scene s : sceneRegistry.removeAllExcept(sceneRegistry.getCurrentScene())) s.dispose();
    }

    public void SetScene(String name) {
        Scene scene = sceneRegistry.getScene(name);
        if (scene != null) {
            sceneRegistry.setCurrentScene(name);
            activateScene(scene, name);
        }
    }

    /** Shared logic for "a scene just became the active one". */
    private void activateScene(Scene scene, String name) {
        if (current_renderer != null) {
            // Forget the previous scene's camera and selection; renderSync picks up this scene's.
            current_renderer.clearSceneCamera();
            current_renderer.selectModel(null);
        }

        if (!staging.isEmpty()) {
            scene.mergeTemporaryStore(staging.getNextEntity(), staging.getStores());
            staging.clear();
        }

        if (renderSync != null) {
            renderSync.sync(scene);
        }
    }

    public Scene GetScene(String name) {
        return sceneRegistry.getScene(name);
    }

    public Scene GetScene() {
        return sceneRegistry.getCurrentScene();
    }

    public String GetSceneName() {
        return sceneRegistry.getCurrentSceneName();
    }

    // ------------------------------------------------------------------
    // Renderer
    // ------------------------------------------------------------------

    public void setRenderer(Renderer renderer) {
        this.current_renderer = renderer;
        this.renderSync = new SceneRenderSync(renderer);
    }

    public Renderer getRenderer() {
        return this.current_renderer;
    }

    // ------------------------------------------------------------------
    // Entity / component facade
    // ------------------------------------------------------------------

    public int createEntity() {
        Scene scene = activeScene();
        return (scene != null) ? scene.createEntity() : staging.createEntity();
    }

    @SafeVarargs
    public final <T> int createEntity(T... components) {
        Scene scene = activeScene();
        if (scene != null) {
            return scene.createEntity(components);
        }

        int entity = staging.createEntity();
        for (T c : components) {
            staging.addComponent(entity, c);
        }
        return entity;
    }

    /**
     * Destroys the entity and everything parented under it. During play this is deferred to the end of
     * the current update (the entity is treated as gone straight away); in the editor it is immediate.
     */
    public void deleteEntity(int entity) {
        Scene scene = activeScene();
        if (scene != null) {
            scene.destroyEntity(entity);
            return;
        }

        for (var comp : staging.getComponents(entity)) {
            if (comp instanceof Component c) c.OnDelete();
            staging.getStore(comp.getClass()).remove(entity);
        }
    }

    public boolean isAlive(int entity) {
        Scene scene = activeScene();
        return scene != null ? scene.isAlive(entity) : entity >= 0 && entity < staging.getNextEntity();
    }

    /** Name, active flag and tags of an entity; null if there is no scene or the id was never used. */
    public EntityInfo getEntityInfo(int entity) {
        Scene scene = activeScene();
        return scene != null ? scene.getEntityInfo(entity) : null;
    }

    /** Ids of all living entities, ascending. */
    public List<Integer> entityIds() {
        Scene scene = activeScene();
        if (scene != null) return scene.entityIds();
        List<Integer> ids = new ArrayList<>();
        for (int i = 0; i < staging.getNextEntity(); i++) ids.add(i);
        return ids;
    }

    public int findByName(String name) {
        Scene scene = activeScene();
        return scene != null ? scene.findByName(name) : -1;
    }

    public List<Integer> findAllByTag(String tag) {
        Scene scene = activeScene();
        return scene != null ? scene.findAllByTag(tag) : List.of();
    }

    public boolean isActiveInHierarchy(int entity) {
        Scene scene = activeScene();
        return scene == null || scene.isActiveInHierarchy(entity);
    }

    /** Every component of this type or a subclass, in entity id order. */
    public <T> List<T> getAll(Class<T> type) {
        Scene scene = activeScene();
        return scene != null ? scene.getAll(type) : staging.getStore(type).toList();
    }

    @SuppressWarnings("unchecked")
    public <T> void addComponent(int entity, T component) {
        Scene scene = activeScene();
        if (scene != null) {
            scene.addComponent(entity, component);
        } else {
            staging.addComponent(entity, component);
        }
    }


    public <T> T getOrAddComponent(int entity, T component) {
        @SuppressWarnings("unchecked")
        Class<T> type = (Class<T>) component.getClass();
        T existing = getComponent(entity, type);
        if (existing != null) return existing;
        addComponent(entity, component);
        return component;
    }

    /** The entity's component of this type or a subclass of it (e.g. PointLightSource finds an AreaLightSource). */
    public <T> T getComponent(int entity, Class<T> type) {
        Scene scene = activeScene();
        if (scene != null) {
            return scene.getComponent(entity, type);
        }
        return staging.getStore(type).get(entity);
    }

    public <T> boolean hasComponent(int entity, Class<T> type) {
        return getComponent(entity, type) != null;
    }

    public <T> void removeComponent(int entity, Class<T> type) {
        Scene scene = activeScene();
        if (scene != null) {
            scene.removeComponent(entity, type);
        } else {
            staging.getStore(type).remove(entity);
        }
    }


    /** One more than the highest entity id used (includes dead ids). Prefer {@link #entityIds()}. */
    public int getEntities() {
        Scene scene = activeScene();
        return (scene != null) ? scene.getEntities() : staging.getNextEntity();
    }

    /** The entity's components, Transform first (see {@link Scene#getComponents}). */
    public List<?> getComponents(int entity) {
        Scene scene = activeScene();
        return scene != null ? scene.getComponents(entity) : staging.getComponents(entity);
    }

    public HashMap<Class<?>, ComponentStore<?>> getStores() {
        Scene scene = activeScene();
        if (scene != null) {
            return scene.getStores();
        }
        return staging.getStores();
    }
}
