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
 *
 * <pre>
 *   mygame/
 *     project.json      name, version, start scene and the settings sections ({@link ProjectSettings})
 *     assets/           meshes, textures, scripts, HDRIs ... each with a .meta file ({@link AssetDatabase})
 *     scenes/           *.json
 *     .latte/           generated and per-user files; ignores itself in git
 *       cache/          baked assets (later)
 *       editor.json     this user's editor state for the project (last scene, camera)
 *       backup/         copies made before a migration rewrites files
 * </pre>
 *
 * Scenes refer to assets by GUID ({@link #toStored}), so assets can be renamed or moved inside
 * assets/ (with their .meta) without breaking them, and the project can be moved, zipped or put in
 * version control and still load.
 */
public final class Project {
    public static final String FILE_NAME = "project.json";
    /** project.json layout: 1 = name + startScene only; 2 = adds version and the settings sections. */
    public static final int FORMAT_VERSION = 2;
    public static final String LOCAL_DIR = ".latte";
    /** How scene files refer to an asset: {@code latte://<guid>/<path at the time of saving>}. */
    public static final String REF_PREFIX = "latte://";

    private static Project current;

    private final Path root;
    private String name;
    private String startScene;
    private String version = "0.1.0";
    private final ProjectSettings settings = new ProjectSettings();
    private final AssetDatabase assets;
    /** The file as read, so keys this version doesn't know survive a save. */
    private JsonObject json = new JsonObject();

    private Project(Path root, String name, String startScene) {
        this.root = root.toAbsolutePath().normalize();
        this.name = name;
        this.startScene = startScene;
        this.assets = new AssetDatabase(this.root);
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
        int format = json.has("formatVersion") ? json.get("formatVersion").getAsInt() : 1;
        if (format > FORMAT_VERSION) {
            System.err.println("(Project) " + file + " was saved by a newer version of Latte (format " + format
                    + "); settings this version doesn't know are kept but ignored.");
        }

        Project p = new Project(dir, name, start);
        p.json = json;
        if (json.has("version")) p.version = json.get("version").getAsString();
        p.settings.read(json);
        current = p;

        p.ensureLocalDir();
        long t0 = System.nanoTime();
        int created = p.assets.refresh();
        System.out.printf("(Project) Opened %s: %d assets%s (%.0f ms)%n", name, p.assets.size(),
                created > 0 ? ", " + created + " new .meta file(s)" : "", (System.nanoTime() - t0) / 1e6);
        if (format < FORMAT_VERSION) p.save();   // write the new sections so they can be edited
        p.settings.applyEngine();
        return p;
    }

    /** Creates an empty project (folders + project.json) in {@code dir} and makes it current. */
    public static Project create(Path dir, String name) throws IOException {
        Files.createDirectories(dir.resolve("assets"));
        Files.createDirectories(dir.resolve("scenes"));
        for (String sub : new String[]{"meshes", "textures", "scripts", "skybox"}) {
            Files.createDirectories(dir.resolve("assets").resolve(sub));
        }
        Project p = new Project(dir, name, null);
        current = p;
        p.ensureLocalDir();
        p.assets.refresh();
        p.save();
        p.settings.applyEngine();
        return p;
    }

    /** Creates .latte/ (with a .gitignore that ignores the whole folder) and its cache folder. */
    private void ensureLocalDir() {
        try {
            Path local = getLocalDir();
            Files.createDirectories(local.resolve("cache"));
            Path ignore = local.resolve(".gitignore");
            if (!Files.exists(ignore)) {
                Files.writeString(ignore, "# Generated and per-user files: not for version control.\n*\n", StandardCharsets.UTF_8);
            }
        } catch (IOException e) {
            System.err.println("(Project) Could not create " + getLocalDir() + ": " + e);
        }
    }

    public static boolean isProjectFolder(Path dir) {
        return dir != null && Files.isRegularFile(dir.resolve(FILE_NAME));
    }

    public void save() throws IOException {
        // Known keys first (in this order), then anything else that was in the file.
        JsonObject out = new JsonObject();
        out.addProperty("formatVersion", FORMAT_VERSION);
        out.addProperty("name", name);
        out.addProperty("version", version);
        out.addProperty("startScene", startScene);
        JsonObject sections = json.deepCopy();
        settings.write(sections);
        for (String key : new String[]{"rendering", "physics", "input", "build"}) out.add(key, sections.get(key));
        for (var e : json.entrySet()) if (!out.has(e.getKey())) out.add(e.getKey(), e.getValue());

        Gson gson = new GsonBuilder().setPrettyPrinting().serializeNulls().create();
        Path file = root.resolve(FILE_NAME);
        Path tmp = file.resolveSibling(FILE_NAME + ".tmp");
        try (Writer w = Files.newBufferedWriter(tmp, StandardCharsets.UTF_8)) {
            gson.toJson(out, w);
        }
        Files.move(tmp, file, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        json = out;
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
        if (stored.startsWith(REF_PREFIX)) {
            int hash = stored.indexOf('#', REF_PREFIX.length() + 32);
            return hash < 0 ? resolveRef(stored) : resolveRef(stored.substring(0, hash)) + stored.substring(hash);
        }
        Path p;
        try {
            p = Path.of(stored);
        } catch (RuntimeException e) {
            return stored;
        }
        if (p.isAbsolute()) return stored;

        if (current != null) {
            Path inProject = current.root.resolve(p).normalize();
            if (redegs.engine.engine.system.asset.FileStatCache.exists(inProject.toFile())) return inProject.toString();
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
        if (path == null || path.isBlank() || path.startsWith(REF_PREFIX)) return path;
        // Cache keys like ".../bump.png#normalFromHeight": store the file part, keep the suffix.
        int hash = path.indexOf('#');
        if (hash > 0 && fileExists(path.substring(0, hash))) return toStored(path.substring(0, hash)) + path.substring(hash);
        try {
            Path p = Path.of(path);
            if (!p.isAbsolute()) {
                // Relative: to the project if it is a file there (so it can get a GUID), else as given.
                if (current == null || !Files.isRegularFile(current.root.resolve(p))) return path.replace('\\', '/');
                p = current.root.resolve(p);
            }
            p = p.normalize();

            if (current != null && p.startsWith(current.root)) {
                String guid = current.assets.guidOf(p);   // files in assets/ are referred to by GUID
                String rel = slashes(current.root.relativize(p));
                return guid != null ? REF_PREFIX + guid + "/" + rel : rel;
            }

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

    private static boolean fileExists(String path) {
        try {
            Path p = Path.of(path);
            if (!p.isAbsolute() && current != null) p = current.root.resolve(p);
            return Files.isRegularFile(p);
        } catch (RuntimeException e) {
            return false;
        }
    }

    /** True if a stored string is a GUID reference ({@code latte://<guid>/<path>}). */
    public static boolean isRef(String stored) {
        return stored != null && stored.startsWith(REF_PREFIX) && stored.length() >= REF_PREFIX.length() + 32
                && AssetDatabase.isGuid(stored.substring(REF_PREFIX.length(), REF_PREFIX.length() + 32));
    }

    /** The GUID in a reference, or null. */
    public static String refGuid(String stored) {
        return isRef(stored) ? stored.substring(REF_PREFIX.length(), REF_PREFIX.length() + 32) : null;
    }

    /** The path a reference was saved with (project-relative), or the string itself. */
    public static String refPath(String stored) {
        if (!isRef(stored)) return stored;
        int start = REF_PREFIX.length() + 32;
        return stored.length() > start + 1 ? stored.substring(start + 1) : "";
    }

    /** GUID first (follows renames and moves), then the path it had when saved. */
    private static String resolveRef(String stored) {
        String guid = refGuid(stored);
        String rel = refPath(stored);
        if (current == null) return rel;
        if (guid != null) {
            Path p = current.assets.pathOf(guid);
            if (p != null) return p.toString();
            System.err.println("(Project) No asset with GUID " + guid + " (was " + rel + "); trying the path.");
        }
        return current.root.resolve(rel).normalize().toString();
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

    /** {@code .latte/}: generated and per-user files (not for version control). */
    public Path getLocalDir() {
        return root.resolve(LOCAL_DIR);
    }

    /** Where baked assets go. */
    public Path getCacheDir() {
        return getLocalDir().resolve("cache");
    }

    public AssetDatabase getAssetDatabase() {
        return assets;
    }

    public ProjectSettings getSettings() {
        return settings;
    }

    public String getVersion() {
        return version;
    }

    public void setVersion(String version) {
        this.version = version;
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
