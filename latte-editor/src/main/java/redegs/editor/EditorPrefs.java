package redegs.editor;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/** Per-user editor settings (last opened project), stored in ~/.latte/editor.json. */
final class EditorPrefs {
    private static final Path FILE = Path.of(System.getProperty("user.home"), ".latte", "editor.json");

    private EditorPrefs() {}

    static Path getLastProject() {
        try {
            if (!Files.isRegularFile(FILE)) return null;
            JsonObject o = JsonParser.parseString(Files.readString(FILE, StandardCharsets.UTF_8)).getAsJsonObject();
            return o.has("lastProject") ? Path.of(o.get("lastProject").getAsString()) : null;
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    static void setLastProject(Path dir) {
        try {
            JsonObject o = new JsonObject();
            o.addProperty("lastProject", dir.toAbsolutePath().normalize().toString());
            Files.createDirectories(FILE.getParent());
            Files.writeString(FILE, new GsonBuilder().setPrettyPrinting().create().toJson(o), StandardCharsets.UTF_8);
        } catch (IOException e) {
            System.err.println("(Editor) Could not save preferences: " + e);
        }
    }
}
