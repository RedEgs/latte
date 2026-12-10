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
     * Turns a path into the form saved in scene files, so a project keeps working when it is moved or
     * opened on another machine. In order of preference:
     * <ol>
     *   <li>inside the current project: relative to the project ("assets/meshes/x.gltf");</li>
     *   <li>an engine resource on the classpath (e.g. editor icons): its resource name ("icons/x.png"),
     *       which {@link redegs.engine.graphics.Image} loads from the classpath;</li>
     *   <li>anywhere else on the same drive: relative to the project with "../", which keeps working as
     *       long as the project and that folder move together (e.g. both inside the repository);</li>
     *   <li>otherwise (another drive): unchanged.</li>
     * </ol>
     * Paths are always written with '/'. {@link #resolve} turns every form back into an openable path.
     */
    public static String toStored(String path) {
        if (path == null || path.isBlank()) return path;
        try {
            Path p = Path.of(path);
            if (!p.isAbsolute()) return path.replace('\\', '/');
            p = p.normalize();

            if (current != null && p.startsWith(current.root)) return slashes(current.root.relativize(p));

            String resource = classpathResourceName(p);
            if (resource != null) return resource;

            if (current != null && p.getRoot() != null && p.getRoot().equals(current.root.getRoot())) {
                return slashes(current.root.relativize(p));
            }
        } catch (RuntimeException ignored) {
            // Not a valid path on this system (e.g. a generated key): store as-is.
        }
        return path;
    }

    private static String slashes(Path p) {
        return p.toString().replace('\\', '/');
    }

    /**
     * If {@code file} is a copy of a classpath resource (e.g. ".../target/classes/icons/x.png" or
     * ".../src/main/resources/icons/x.png"), returns its resource name ("icons/x.png"), else null.
     * Tries the longest trailing part of the path first; the sizes must match so an unrelated file that
     * merely shares a name is not mistaken for an engine resource.
     */
    private static String classpathResourceName(Path file) {
        long size;
        try {
            if (!Files.isRegularFile(file)) return null;
            size = Files.size(file);
        } catch (IOException e) {
            return null;
        }
        int n = file.getNameCount();
        for (int i = 1; i < n - 1; i++) {   // at least a folder + file name, never the bare file name
            String name = slashes(file.subpath(i, n));
            java.net.URL url = Project.class.getClassLoader().getResource(name);
            if (url == null) continue;
            try {
                if (!"file".equals(url.getProtocol())) return name;   // inside a jar: name match is enough
                if (Files.size(Path.of(url.toURI())) == size) return name;
            } catch (Exception ignored) {
            }
        }
        return null;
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
