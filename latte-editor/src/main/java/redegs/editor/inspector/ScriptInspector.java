package redegs.editor.inspector;

import imgui.ImGui;
import org.luaj.vm2.LuaError;
import redegs.editor.EditorContext;
import redegs.editor.FileDialogs;
import redegs.engine.engine.system.script.Script;
import redegs.engine.engine.system.script.check.LuaChecker;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/** Script component: which file, a summary of its problems, and buttons to edit it in a Script Editor tab. */
public class ScriptInspector extends ComponentInspector<Script> {
    private static final String TEMPLATE = """
            -- Runs once when play starts.
            function OnStart()
            end

            -- Runs every frame. dt = seconds since the last frame.
            function OnUpdate(dt)
            end
            """;

    /** Last summary, so the file isn't re-checked every frame. */
    private String checkedSource;
    private LuaChecker.Result checked;

    public ScriptInspector() {
        super(Script.class);
    }

    @Override
    protected void inspect(Script s, EditorContext ctx) {
        ImGui.textWrapped("File: " + (s.getLocation() == null ? "(none)" : s.getLocation()));

        if (ImGui.button(s.getLocation() == null && (s.getSource() == null || s.getSource().isBlank()) ? "Write script" : "Edit script")) {
            ctx.scriptEditor().open(s);
        }
        ImGui.setItemTooltip("Opens the script in a tab next to the viewport (or double-click the entity in the Hierarchy).");
        ImGui.sameLine();
        if (ImGui.button("Open .lua ...")) {
            String path = FileDialogs.openFile("Select script", FileDialogs.assetDirectory("scripts"),
                    new String[]{"*.lua"}, "Lua scripts");
            if (!FileDialogs.cancelled(path)) load(s, redegs.editor.ProjectImport.file(path));
        }
        ImGui.sameLine();
        if (ImGui.button("New .lua ...")) {
            String path = FileDialogs.saveFile("New script", FileDialogs.assetDirectory("scripts"),
                    new String[]{"*.lua"}, "Lua scripts");
            if (!FileDialogs.cancelled(path)) {
                if (!path.endsWith(".lua")) path += ".lua";
                try {
                    if (!Files.exists(Path.of(path))) Files.writeString(Path.of(path), TEMPLATE, StandardCharsets.UTF_8);
                    load(s, path);
                    ctx.scriptEditor().open(s);
                } catch (IOException e) {
                    System.err.println("(ScriptInspector) Can't create " + path + ": " + e);
                }
            }
        }

        // Problems: from the open tab if there is one (it has the unsaved text), else a check of the file.
        LuaChecker.Result r = ctx.scriptEditor().resultFor(s);
        if (r == null && s.getSource() != null) {
            if (!s.getSource().equals(checkedSource)) {
                checkedSource = s.getSource();
                checked = LuaChecker.check(checkedSource, new LuaChecker.Context(ctx.esm().GetScene(), java.util.List.of(s.getEntity())));
            }
            r = checked;
        }
        if (r != null) {
            long e = r.errors(), w = r.warnings();
            if (e + w == 0) ImGui.textColored(0.45f, 0.85f, 0.45f, 1f, "No problems found");
            else if (e > 0) ImGui.textColored(1f, 0.42f, 0.42f, 1f, e + " error(s), " + w + " warning(s) - open the script to see them");
            else ImGui.textColored(1f, 0.78f, 0.25f, 1f, w + " warning(s) - open the script to see them");
        }
        if (s.getLastError() != null) {
            ImGui.textColored(1f, 0.4f, 0.4f, 1f, s.getLastError());
        }
    }

    private static void load(Script s, String path) {
        try {
            s.loadScript(path);
        } catch (LuaError e) {
            System.err.println("(ScriptInspector) " + e.getMessage());
        }
    }
}
