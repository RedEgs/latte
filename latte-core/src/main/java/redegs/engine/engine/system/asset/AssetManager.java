package redegs.engine.engine.system.asset;

import redegs.engine.engine.system.project.Project;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import redegs.engine.graphics.Material;
import redegs.engine.graphics.Texture;

import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

public class AssetManager {

    private static final Map<Class<?>, Map<String, Object>> assets = new HashMap<>();

    public static <T> void register(String path, T asset) {
        assets.computeIfAbsent(asset.getClass(), k -> new HashMap<>())
                .put(path, asset);
    }

    public static void clear() {
        assets.clear();
    }

    public static <T> T get(Class<T> type, String path) {
        Map<String, Object> map = assets.get(type);

        if (map == null)
            return null;

        return type.cast(map.get(path));
    }

    public static <T> Collection<T> getAll(Class<T> type) {
        Map<String, Object> map = assets.get(type);

        if (map == null)
            return Collections.emptyList();

        return map.values()
                .stream()
                .map(type::cast)
                .toList();
    }

    public static JsonObject Save() {
        JsonObject root = new JsonObject();

        JsonArray materials = new JsonArray();
        Map<String, Object> materialMap = assets.get(Material.class);
        if (materialMap != null) {
            for (Map.Entry<String, Object> entry : materialMap.entrySet()) {
                JsonObject materialJson = ((Material) entry.getValue()).Save();
                materialJson.addProperty("assetKey", entry.getKey());
                materials.add(materialJson);
            }
        }
        root.add("materials", materials);

        JsonArray textures = new JsonArray();
        Map<String, Object> textureMap = assets.get(Texture.class);
        if (textureMap != null) {
            for (Map.Entry<String, Object> entry : textureMap.entrySet()) {
                JsonObject textureJson = ((Texture) entry.getValue()).Save();
                textureJson.addProperty("assetKey", Project.toStored(entry.getKey()));
                textures.add(textureJson);
            }
        }
        root.add("textures", textures);

        JsonArray models = new JsonArray();
        Map<String, Object> modelMap = assets.get(ModelAsset.class);
        if (modelMap != null) {
            for (Map.Entry<String, Object> entry : modelMap.entrySet()) {
                ModelAsset asset = (ModelAsset) entry.getValue();
                JsonObject modelJson = new JsonObject();
                modelJson.addProperty("assetKey", Project.toStored(entry.getKey()));
                modelJson.addProperty("path", Project.toStored(asset.getPath()));
                models.add(modelJson);
            }
        }
        root.add("models", models);

        return root;
    }

    public static void Load(JsonObject root) {
        java.util.List<Runnable> steps = new java.util.ArrayList<>();
        loadSteps(root, steps);
        steps.forEach(Runnable::run);
    }

    /**
     * {@link #Load} as one small step per asset, so a loader can spread the work (GPU uploads) over
     * several frames. Run the steps in order, on the GL thread.
     */
    public static void loadSteps(JsonObject root, java.util.List<Runnable> out) {
        if (root == null) {
            return;
        }

        if (root.has("textures") && root.get("textures").isJsonArray()) {
            for (JsonElement element : root.getAsJsonArray("textures")) {
                if (!element.isJsonObject()) {
                    continue;
                }
                JsonObject textureJson = element.getAsJsonObject();
                out.add(() -> {
                    Texture texture = Texture.fromJson(textureJson, -1);
                    // File textures are keyed by their (resolved) path; generated ones by the saved key.
                    String key = texture.getLocation() != null ? texture.getAssetKey() : assetKey(textureJson, texture.getAssetKey());
                    register(key, texture);
                });
            }
        }

        if (root.has("materials") && root.get("materials").isJsonArray()) {
            for (JsonElement element : root.getAsJsonArray("materials")) {
                if (!element.isJsonObject()) {
                    continue;
                }
                JsonObject materialJson = element.getAsJsonObject();
                out.add(() -> {
                    String key = assetKey(materialJson, "Material");
                    Material material = Material.fromJson(materialJson, -1, key);
                    register(key, material);
                });
            }
        }

        if (root.has("models") && root.get("models").isJsonArray()) {
            for (JsonElement element : root.getAsJsonArray("models")) {
                if (!element.isJsonObject()) {
                    continue;
                }
                JsonObject modelJson = element.getAsJsonObject();
                if (!modelJson.has("path") || modelJson.get("path").isJsonNull()) {
                    continue;
                }
                out.add(() -> {
                    ModelAsset asset = new ModelAsset(Project.resolve(modelJson.get("path").getAsString()));
                    register(asset.getPath(), asset);
                });
            }
        }
    }

    private static String assetKey(JsonObject json, String fallback) {
        if (json.has("assetKey") && !json.get("assetKey").isJsonNull()) {
            return json.get("assetKey").getAsString();
        }

        return fallback;
    }
}
