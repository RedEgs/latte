package redegs.editor;

import org.lwjgl.PointerBuffer;
import org.lwjgl.system.MemoryStack;
import redegs.Engine;
import redegs.engine.engine.system.project.Project;

import java.io.File;
import java.net.URISyntaxException;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.lwjgl.util.tinyfd.TinyFileDialogs.*;

public final class FileDialogs {

    private FileDialogs() {}

    /**
     * Opens a file selection dialog.
     */
    public static String openFile(
            String title,
            String defaultPath,
            String[] filters,
            String filterDescription
    ) {
        try (MemoryStack stack = MemoryStack.stackPush()) {

            PointerBuffer filterBuffer = null;

            if (filters != null && filters.length > 0) {
                filterBuffer = stack.mallocPointer(filters.length);

                for (String filter : filters) {
                    filterBuffer.put(stack.UTF8(filter));
                }

                filterBuffer.flip();
            }

            return tinyfd_openFileDialog(
                    title,
                    defaultPath,
                    filterBuffer,
                    filterDescription,
                    false
            );
        }
    }

    /**
     * Opens a multi-file selection dialog.
     */
    public static String openFiles(
            String title,
            String defaultPath,
            String[] filters,
            String filterDescription
    ) {
        try (MemoryStack stack = MemoryStack.stackPush()) {

            PointerBuffer filterBuffer = null;

            if (filters != null && filters.length > 0) {
                filterBuffer = stack.mallocPointer(filters.length);

                for (String filter : filters) {
                    filterBuffer.put(stack.UTF8(filter));
                }

                filterBuffer.flip();
            }

            return tinyfd_openFileDialog(
                    title,
                    defaultPath,
                    filterBuffer,
                    filterDescription,
                    true
            );
        }
    }

    /**
     * Save file dialog.
     */
    public static String saveFile(
            String title,
            String defaultPath,
            String[] filters,
            String filterDescription
    ) {
        try (MemoryStack stack = MemoryStack.stackPush()) {

            PointerBuffer filterBuffer = null;

            if (filters != null && filters.length > 0) {
                filterBuffer = stack.mallocPointer(filters.length);

                for (String filter : filters) {
                    filterBuffer.put(stack.UTF8(filter));
                }

                filterBuffer.flip();
            }

            return tinyfd_saveFileDialog(
                    title,
                    defaultPath,
                    filterBuffer,
                    filterDescription
            );
        }
    }

    /**
     * Folder picker.
     */
    public static String selectFolder(String title, String defaultPath) {
        return tinyfd_selectFolderDialog(
                title,
                defaultPath
        );
    }


    /** Yes/No question. True for Yes. */
    public static boolean confirm(String title, String message) {
        // tinyfd rejects quotes in messages on some platforms (see clean).
        return tinyfd_messageBox(title, clean(message), "yesno", "question", 0) == 1;   // default: No
    }

    /** Message with an OK button. */
    public static void message(String title, String message, boolean error) {
        tinyfd_messageBox(title, clean(message), "ok", error ? "error" : "info", 1);
    }

    private static String clean(String message) {
        return message.replace("\"", "`").replace("'", "`");
    }

    /**
     * Text input dialog.
     */
    public static String input(
            String title,
            String message,
            String defaultValue
    ) {
        return tinyfd_inputBox(
                title,
                message,
                defaultValue
        );
    }

    /**
     * Returns user's home folder.
     */
    public static String homeDirectory() {
        return System.getProperty("user.home");
    }

    /**
     * Returns current working directory.
     */
    public static String workingDirectory() {
        return new File(".").getAbsolutePath();
    }

    /** Project-relative location of the resources folder (where IntelliJ/Maven runs from). */
    private static final Path SOURCE_RESOURCES = Path.of("src", "main", "resources");

    /**
     * Returns the resources folder as an absolute path ending in a separator, so tinyfd opens it as a folder.
     * Falls back to the working directory when running from a packaged jar (resources are not a real folder there).
     */
    public static String resourceDirectory() {
        Path root = resourceRoot();
        return root == null ? workingDirectory() : root + File.separator;
    }

    /**
     * Returns a sub-folder of the resources folder (e.g. "skybox"), or the resources folder itself if it doesn't exist.
     */
    public static String resourceDirectory(String subFolder) {
        Path root = resourceRoot();
        if (root == null) return workingDirectory();
        Path dir = root.resolve(subFolder);
        return (Files.isDirectory(dir) ? dir : root) + File.separator;
    }

    /**
     * The resources folder on disk.
     * Prefers src/main/resources so files picked in the editor survive a rebuild / mvn clean,
     * otherwise uses the classpath output folder (target/classes). Returns null inside a jar.
     */
    public static Path resourceRoot() {
        Path source = SOURCE_RESOURCES.toAbsolutePath().normalize();
        if (Files.isDirectory(source)) return source;

        try {
            // The folder Engine.class was loaded from (target/classes); resources are copied next to it on build.
            URL classesRoot = Engine.class.getProtectionDomain().getCodeSource().getLocation();
            // toURI() decodes %20 etc., and Path.of drops the leading '/' that URL.getFile() leaves on Windows.
            Path classes = Path.of(classesRoot.toURI());
            if (Files.isDirectory(classes)) return classes;
        } catch (URISyntaxException | IllegalArgumentException | SecurityException | NullPointerException ignored) {
        }
        return null; // running from a jar: there is no resources folder on disk
    }

    /**
     * Default folder for asset pickers (e.g. "meshes", "scripts"): that folder inside the open
     * project's assets if it exists, otherwise the project's assets folder, otherwise resources.
     */
    public static String assetDirectory(String subFolder) {
        Project project = Project.current();
        if (project == null) return resourceDirectory(subFolder);
        Path base = "scenes".equals(subFolder) ? project.getScenes() : project.getAssets();
        Path dir = "scenes".equals(subFolder) ? base : base.resolve(subFolder);
        if (!Files.isDirectory(dir)) dir = Files.isDirectory(base) ? base : project.getRoot();
        return dir + File.separator;
    }

    /** True when the user cancelled a dialog (tinyfd returns null). */
    public static boolean cancelled(String path) {
        return path == null || path.isBlank();
    }
}