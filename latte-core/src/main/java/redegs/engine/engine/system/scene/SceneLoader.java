package redegs.engine.engine.system.scene;

import com.google.gson.*;
import redegs.engine.engine.system.EntitySceneManager;
import redegs.engine.engine.system.asset.AssetManager;
import redegs.engine.engine.system.component.Component;
import redegs.engine.engine.system.component.ComponentRegistry;

import java.io.FileNotFoundException;
import java.io.FileReader;
import java.io.FileWriter;
import java.io.IOException;
import java.io.Reader;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class SceneLoader {
    private final Map<String, Class<? extends Component>> registry = new HashMap<>();

    public void register(Class<? extends Component> type) {
        registry.put(type.getSimpleName(), type);
    }

    /**
     * Scene file format. 1 (no "version" field): every id up to the highest written, deleted ones as
     * entries without components. 2: only living entities, each with its id, plus name/active/tags.
     */
    public static final int FORMAT_VERSION = 2;

    public Scene LoadScene(String path) throws FileNotFoundException {
        try (Reader reader = new FileReader(path)) {
            return fromJson(JsonParser.parseReader(reader).getAsJsonObject(), true);
        } catch (FileNotFoundException e) {
            throw e;
        } catch (IOException e) {
            throw new RuntimeException("Failed to read scene " + path, e);
        }
    }

    public void SaveScene(Scene scene, String path) throws IOException {
        Gson gson = new GsonBuilder().setPrettyPrinting().create();
        try (FileWriter writer = new FileWriter(path)) {
            gson.toJson(toJson(scene), writer);
        }
    }

    /** Serialises the scene (and the shared asset table) to the same JSON a scene file holds. */
    public JsonObject toJson(Scene scene) {
        JsonArray entitiesJson = new JsonArray();

        for (int entity : scene.entityIds()) {
            entitiesJson.add(entityEntryToJson(scene, entity));
        }

        JsonObject root = new JsonObject();
        root.addProperty("version", FORMAT_VERSION);
        root.add("assets", AssetManager.Save());
        root.add("entities", entitiesJson);
        return root;
    }

    /**
     * Builds a scene from JSON.
     *
     * @param reloadAssets true when opening a file (asset table is replaced); false when restoring an
     *                     in-memory snapshot, so meshes/textures already on the GPU are reused.
     */
    public Scene fromJson(JsonObject root, boolean reloadAssets) {
        Scene scene = new Scene();
        for (Step step : loadSteps(root, scene, reloadAssets)) step.run().run();
        return scene;
    }

    /** One piece of building a scene. {@code label} says what it is (shown while loading). */
    public record Step(String label, Runnable run) {}

    /**
     * {@link #fromJson} as many small steps (one per asset and per entity), to be run in order on the GL
     * thread, possibly over several frames (see {@link SceneLoading}). The first step clears the asset table
     * when {@code reloadAssets}.
     */
    public List<Step> loadSteps(JsonObject root, Scene scene, boolean reloadAssets) {
        List<Step> steps = new ArrayList<>();
        if (reloadAssets) {
            steps.add(new Step("Clearing old assets", AssetManager::clear));
            if (root.has("assets") && root.get("assets").isJsonObject()) {
                List<Runnable> assetSteps = new ArrayList<>();
                AssetManager.loadSteps(root.getAsJsonObject("assets"), assetSteps);
                for (int i = 0; i < assetSteps.size(); i++) {
                    steps.add(new Step(String.format("Loading assets (%d/%d)", i + 1, assetSteps.size()), assetSteps.get(i)));
                }
            }
        }
        if (!root.has("entities")) return steps;

        EntitySceneManager esm = EntitySceneManager.getInstance();
        int version = root.has("version") ? root.get("version").getAsInt() : 1;
        List<Integer> deletedSlots = new ArrayList<>();
        JsonArray entities = root.getAsJsonArray("entities");
        for (int i = 0; i < entities.size(); i++) {
            JsonObject eo = entities.get(i).getAsJsonObject();
            String label = String.format("Creating entities (%d/%d)", i + 1, entities.size());
            steps.add(new Step(label, () -> {
                esm.beginLoading(scene);
                try {
                    loadEntity(scene, eo, version, deletedSlots);
                } finally {
                    esm.endLoading();
                }
            }));
        }
        steps.add(new Step("Finishing", () -> {
            esm.beginLoading(scene);
            try {
                for (int id : deletedSlots) scene.destroyEntity(id);
                scene.flushDestroyed();
            } finally {
                esm.endLoading();
            }
        }));
        return steps;
    }

    /** One entry of a scene's "entities": id, name/active/tags (only when set) and components. */
    public JsonObject entityEntryToJson(Scene scene, int entity) {
        JsonObject eo = new JsonObject();
        eo.addProperty("id", entity);
        EntityInfo info = scene.getEntityInfo(entity);
        if (info != null) {
            if (info.getName() != null) eo.addProperty("name", info.getName());
            if (!info.isActive()) eo.addProperty("active", false);
            if (!info.getTags().isEmpty()) {
                JsonArray tags = new JsonArray();
                info.getTags().forEach(tags::add);
                eo.add("tags", tags);
            }
        }
        eo.add("components", entityToJson(scene, entity));
        return eo;
    }

    private static void applyEntityInfo(Scene scene, int entity, JsonObject eo) {
        EntityInfo info = scene.getEntityInfo(entity);
        if (info == null) return;
        if (eo.has("name") && eo.get("name").isJsonPrimitive()) info.setName(eo.get("name").getAsString());
        if (eo.has("active") && eo.get("active").isJsonPrimitive()) info.setActive(eo.get("active").getAsBoolean());
        if (eo.has("tags") && eo.get("tags").isJsonArray()) {
            for (JsonElement t : eo.getAsJsonArray("tags")) if (t.isJsonPrimitive()) info.addTag(t.getAsString());
        }
    }

    /** Serialises one entity's components (the "components" object of an entry of a scene's "entities"). */
    public JsonObject entityToJson(Scene scene, int entity) {
        JsonObject compsJson = new JsonObject();
        for (Object o : scene.getComponents(entity)) {
            if (o instanceof Component c) {
                compsJson.add(c.getClass().getSimpleName(), c.Save());
            }
        }
        return compsJson;
    }

    /**
     * Creates a new entity (new id) in {@code scene} from JSON made by {@link #entityEntryToJson} (name,
     * tags etc. are copied too) or by {@link #entityToJson} (components only). Returns its id.
     */
    public int instantiateEntity(Scene scene, JsonObject json) {
        EntitySceneManager esm = EntitySceneManager.getInstance();
        esm.beginLoading(scene);
        try {
            int entity = scene.createEntity();
            boolean entry = json.has("components") && json.get("components").isJsonObject();
            if (entry) applyEntityInfo(scene, entity, json);
            loadComponents(scene, entity, entry ? json.getAsJsonObject("components") : json);
            return entity;
        } finally {
            esm.endLoading();
        }
    }

    /**
     * Puts entity {@code id} into the state {@code entry} describes (from {@link #entityEntryToJson}), or
     * deletes it when {@code entry} is null: undo/redo. The id is kept. Components that are already as
     * described are left alone; changed ones are updated in place ({@link Component#restore}); missing
     * ones are created and extra ones removed. Children aren't touched.
     */
    public void restoreEntity(Scene scene, int id, JsonObject entry) {
        if (entry == null) {
            scene.destroyEntityOnly(id);
            return;
        }
        EntitySceneManager esm = EntitySceneManager.getInstance();
        esm.beginLoading(scene);
        try {
            if (!scene.isAlive(id)) scene.reviveEntity(id);
            EntityInfo info = scene.getEntityInfo(id);
            info.setName(entry.has("name") && entry.get("name").isJsonPrimitive() ? entry.get("name").getAsString() : null);
            info.setActive(!entry.has("active") || entry.get("active").getAsBoolean());
            List<String> tags = new ArrayList<>();
            if (entry.has("tags") && entry.get("tags").isJsonArray()) {
                for (JsonElement t : entry.getAsJsonArray("tags")) if (t.isJsonPrimitive()) tags.add(t.getAsString());
            }
            info.setTags(tags);

            JsonObject comps = entry.has("components") && entry.get("components").isJsonObject()
                    ? entry.getAsJsonObject("components") : new JsonObject();
            // Remove the components that shouldn't be there.
            for (Object o : new ArrayList<>(scene.getComponents(id))) {
                if (o instanceof Component c && !comps.has(c.getClass().getSimpleName())) {
                    c.OnDelete();
                    c.releaseResources();
                    scene.removeComponent(id, c.getClass());
                }
            }
            // Update or add the rest (Transform first: others look it up).
            List<String> names = new ArrayList<>(comps.keySet());
            names.sort((a, b) -> a.equals("Transform") ? -1 : b.equals("Transform") ? 1 : 0);
            for (String name : names) {
                Class<? extends Component> clazz = resolve(name);
                if (clazz == null || !comps.get(name).isJsonObject()) continue;
                JsonObject data = comps.getAsJsonObject(name);
                Component existing = (Component) scene.getComponent(id, clazz);
                if (existing != null) {
                    if (!existing.Save().equals(data)) existing.restore(data);
                } else {
                    Component c = instantiate(clazz, id);
                    c.Load(data);
                    scene.addComponent(id, c);
                }
            }
        } finally {
            esm.endLoading();
        }
    }

    private void loadEntity(Scene scene, JsonObject eo, int version, List<Integer> deletedSlots) {
        JsonObject comps = eo.getAsJsonObject("components");
        int entity;
        if (version >= 2) {
            // Ids are kept: parents and scripts refer to entities by id.
            entity = scene.createEntityWithId(eo.get("id").getAsInt());
            applyEntityInfo(scene, entity, eo);
        } else {
            // Old files list every id in order; ones without components were deleted entities.
            entity = scene.createEntity();
            if (comps == null || comps.isEmpty()) {
                deletedSlots.add(entity);
                return;
            }
        }
        if (comps != null) loadComponents(scene, entity, comps);
    }

    private void loadComponents(Scene scene, int entity, JsonObject comps) {
        // Transform is always loaded before anything that depends on it (e.g. Model)
        List<Map.Entry<String, JsonElement>> componentList = new ArrayList<>(comps.entrySet());
        componentList.sort((a, b) -> {
            if (a.getKey().equals("Transform")) return -1;
            if (b.getKey().equals("Transform")) return 1;
            return 0;
        });

        for (Map.Entry<String, JsonElement> entry : componentList) {
            Class<? extends Component> clazz = resolve(entry.getKey());
            if (clazz == null) {
                System.err.println("(SceneLoader) Skipping unknown component type: " + entry.getKey());
                continue;
            }

            Component c = instantiate(clazz, entity);
            c.Load(comps.getAsJsonObject(entry.getKey()));
            scene.addComponent(entity, c);
        }
    }

    private Class<? extends Component> resolve(String simpleName) {
        Class<? extends Component> clazz = registry.get(simpleName);
        if (clazz != null) return clazz;

        for (ComponentRegistry.Entry e : ComponentRegistry.all()) {
            if (e.type().getSimpleName().equals(simpleName)) {
                registry.put(simpleName, e.type());
                return e.type();
            }
        }
        return null;
    }

    private Component instantiate(Class<? extends Component> clazz, int entity) {
        try {
            return clazz.getDeclaredConstructor(int.class).newInstance(entity);
        } catch (Exception e) {
            throw new RuntimeException("Failed to instantiate " + clazz.getSimpleName(), e);
        }
    }
}
