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

        for (int entity = 0; entity < scene.getEntities(); entity++) {
            JsonObject eo = new JsonObject();
            eo.addProperty("id", entity);

            eo.add("components", entityToJson(scene, entity));
            entitiesJson.add(eo);
        }

        JsonObject root = new JsonObject();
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

        if (reloadAssets) {
            AssetManager.clear();
            if (root.has("assets") && root.get("assets").isJsonObject()) {
                AssetManager.Load(root.getAsJsonObject("assets"));
            }
        }

        if (!root.has("entities")) return scene;

        EntitySceneManager esm = EntitySceneManager.getInstance();
        esm.beginLoading(scene);
        try {
            loadEntities(root, scene);
        } finally {
            esm.endLoading();
        }
        return scene;
    }

    /** Serialises one entity's components, in the same format as an entry of a scene's "entities". */
    public JsonObject entityToJson(Scene scene, int entity) {
        JsonObject compsJson = new JsonObject();
        for (Object o : scene.getComponents(entity)) {
            if (o instanceof Component c) {
                compsJson.add(c.getClass().getSimpleName(), c.Save());
            }
        }
        return compsJson;
    }

    /** Creates a new entity in {@code scene} from JSON made by {@link #entityToJson}. Returns its id. */
    public int instantiateEntity(Scene scene, JsonObject components) {
        EntitySceneManager esm = EntitySceneManager.getInstance();
        esm.beginLoading(scene);
        try {
            int entity = scene.createEntity();
            loadComponents(scene, entity, components);
            return entity;
        } finally {
            esm.endLoading();
        }
    }

    private void loadEntities(JsonObject root, Scene scene) {
        for (JsonElement el : root.getAsJsonArray("entities")) {
            JsonObject eo = el.getAsJsonObject();
            int entity = scene.createEntity();

            JsonObject comps = eo.getAsJsonObject("components");
            if (comps == null) continue;
            loadComponents(scene, entity, comps);
        }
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
