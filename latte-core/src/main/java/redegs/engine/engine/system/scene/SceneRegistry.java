package redegs.engine.engine.system.scene;

import java.util.HashMap;
import java.util.Map;

public final class SceneRegistry {
    private final Map<String, Scene> scenes = new HashMap<>();
    private Scene currentScene;
    private String currentSceneName = "";

    public void addScene(String name, Scene scene) {
        scenes.putIfAbsent(name, scene);
        if (currentScene == null) {
            currentScene = scene;
            currentSceneName = name;
        }
    }
    /** Adds or replaces a scene under this name. */
    public void putScene(String name, Scene scene) {
        Scene previous = scenes.put(name, scene);
        if (currentScene == null || currentScene == previous) {
            currentScene = scene;
            currentSceneName = name;
        }
    }

    public boolean setCurrentScene(String name) {
        Scene s = scenes.get(name);
        if (s == null) return false;
        currentScene = s;
        currentSceneName = name;
        return true;
    }

    public Scene getScene(String name) { return scenes.get(name); }

    /** Removes all scenes but {@code keep}; returns the removed ones. */
    public java.util.List<Scene> removeAllExcept(Scene keep) {
        java.util.List<Scene> removed = new java.util.ArrayList<>();
        scenes.values().removeIf(s -> {
            if (s == keep) return false;
            removed.add(s);
            return true;
        });
        return removed;
    }
    public Scene getCurrentScene() { return currentScene; }
    public String getCurrentSceneName() { return currentSceneName; }
}