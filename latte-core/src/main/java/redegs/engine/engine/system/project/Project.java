package redegs.engine.engine.system.project;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * A game project: a folder holding {@code project.json}, {@code assets/} and {@code scenes/}.
 * Paths saved in scenes are stored relative to the project folder, so a project can be moved,
 * zipped or put in version control and still load.
 *
 * <pre>
 *   mygame/
 *     project.json      { "name": "My Game", "startScene": "scenes/main.json" }
 *     assets/           meshes, textures, scripts, skyboxes ...
 *     scenes/           *.json
 * </pre>
 */
public final class Project {
    public static final String FILE_NAME = "project.json";

    private static Project current;

    private final Path root;
    private String name;
    private String startScene;

    private Project(Path root, String name, String startScene) {
        this.root = root.toAbsolutePath().normalize();
        this.name = name;
        this.startScene = startScene;
    }

    // ------------------------------------------------------------------
    // Opening / creating
    // ------------------------------------------------------------------

    /** Opens the project in {@code dir} (or the folder containing {@code dir} if it's project.json) and makes it current. */
    public static Project open(Path dir) throws IOException {
        if (Files.isRegularFile(dir) && dir.getFileName().toString().equals(FILE_NAME)) dir = dir.getParent();
        Path file = dir.resolve(FILE_NAME);
        if (!Files.isRegularFile(file)) throw new IOException("Not a project folder (no " + FILE_NAME + "): " + dir);

        JsonObject json;
        try (Reader r = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            json = JsonParser.parseReader(r).getAsJsonObject();
        }
        String name = json.has("name") ? json.get("name").getAsString() : dir.getFileName().toString();
        String start = json.has("startScene") && !json.get("startScene").isJsonNull() ? json.get("startScene").getAsString() : null;

        current = new Project(dir, name, start);
        return current;
    }

    /** Creates an empty project (folders + project.json) in {@code dir} and makes it current. */
    public static Project create(Path dir, String name) throws IOException {
        Files.createDirectories(dir.resolve("assets"));
        Files.createDirectories(dir.resolve("scenes"));
        for (String sub : new String[]{"meshes", "textures", "scripts", "skybox"}) {
            Files.createDirectories(dir.resolve("assets").resolve(sub));
        }
        current = new Project(dir, name, null);
        current.save();
        return current;
    }

    public static boolean isProjectFolder(Path dir) {
        return dir != null && Files.isRegularFile(dir.resolve(FILE_NAME));
    }

    public void save() throws IOException {
        JsonObject json = new JsonObject();
        json.addProperty("name", name);
        json.addProperty("startScene", startScene);
        Gson gson = new GsonBuilder().setPrettyPrinting().serializeNulls().create();
        try (Writer w = Files.newBufferedWriter(root.resolve(FILE_NAME), StandardCharsets.UTF_8)) {
            gson.toJson(json, w);
        }
    }

    public static Project current() {
        return current;
    }

    public static void close() {
        current = null;
    }

    // ------------------------------------------------------------------
    // Paths
    // ------------------------------------------------------------------

    /**
     * Turns a path as stored in a scene file into one that can be opened: relative paths are looked up
     * in the current project first, then the working directory. Engine resources (e.g.
     * "textures/engine/x.png") that exist on neither are returned unchanged so they load from the classpath.
     */
    public static String resolve(String stored) {
        if (stored == null || stored.isBlank()) return stored;
        Path p;
        try {
            p = Path.of(stored);
        } catch (RuntimeException e) {
            return stored;
        }
        if (p.isAbsolute()) return stored;

        if (current != null) {
            Path inProject = current.root.resolve(p).normalize();
            if (Files.exists(inProject)) return inProject.toString();
        }
        return stored;
    }

    /**
     * Turns a path into the form saved in scene files: relative (with '/') when it is inside the current
     * project, unchanged otherwise.
     */
    public static String toStored(String path) {
        if (path == null || path.isBlank() || current == null) return path;
        try {
            Path p = Path.of(path);
            if (!p.isAbsolute()) return path.replace('\\', '/');
            p = p.normalize();
            if (p.startsWith(current.root)) return current.root.relativize(p).toString().replace('\\', '/');
        } catch (RuntimeException ignored) {
        }
        return path;
    }

    public Path getRoot() {
        return root;
    }

    public Path getAssets() {
        return root.resolve("assets");
    }

    public Path getScenes() {
        return root.resolve("scenes");
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    /** Project-relative path of the scene the game starts in (may be null). */
    public String getStartScene() {
        return startScene;
    }

    /** Absolute path of the start scene, or null. */
    public Path getStartScenePath() {
        return startScene == null ? null : root.resolve(startScene).normalize();
    }

    public void setStartScene(String path) {
        this.startScene = toStored(path);
    }
}
