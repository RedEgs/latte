package redegs.editor.inspector;

import imgui.ImGui;
import imgui.extension.texteditor.TextEditor;
import imgui.extension.texteditor.TextEditorLanguage;
import imgui.extension.texteditor.flag.TextEditorColor;
import org.luaj.vm2.LuaError;
import redegs.editor.EditorContext;
import redegs.editor.FileDialogs;
import redegs.engine.engine.system.script.Script;
import redegs.engine.engine.system.script.ScriptAPI;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.WeakHashMap;

/** Script component: file picker plus an embedded Lua editor with error markers. */
public class ScriptInspector extends ComponentInspector<Script> {
    private final Map<Script, TextEditor> editors = new WeakHashMap<>();

    public ScriptInspector() {
        super(Script.class);
    }

    private TextEditor editorFor(Script s) {
        return editors.computeIfAbsent(s, k -> {
            TextEditor e = new TextEditor();
            e.setLanguage(TextEditorLanguage.Lua());
            e.setPaletteColor(TextEditorColor.currentLineNumber, 0xFFFFC080);
            if (k.getSource() != null) e.setText(k.getSource());
            return e;
        });
    }

    @Override
    protected void onSelect(Script s, EditorContext ctx) {
        // Show the latest file contents (it may have been edited outside the editor).
        if (s.getSource() != null) editorFor(s).setText(s.getSource());
    }

    @Override
    protected void inspect(Script s, EditorContext ctx) {
        TextEditor editor = editorFor(s);

        ImGui.textWrapped("File: " + (s.getLocation() == null ? "(unsaved)" : s.getLocation()));
        if (ImGui.button("Open .lua ...")) {
            String path = FileDialogs.openFile("Select script", FileDialogs.assetDirectory("scripts"),
                    new String[]{"*.lua"}, "Lua scripts");
            if (!FileDialogs.cancelled(path)) {
                load(s, path);
                if (s.getSource() != null) editor.setText(s.getSource());
            }
        }
        ImGui.sameLine();
        if (ImGui.button("Revert")) {
            if (s.getLocation() != null) load(s, s.getLocation());
            if (s.getSource() != null) editor.setText(s.getSource());
            editor.clearMarkers();
        }
        ImGui.sameLine();
        if (ImGui.button("Save")) save(s, editor);
        ImGui.sameLine();
        if (ImGui.button("Save & Rebuild")) {
            if (save(s, editor)) rebuild(s, editor);
        }

        if (s.getLastError() != null) {
            ImGui.textColored(1f, 0.4f, 0.4f, 1f, s.getLastError());
        }

        editor.render(s.getScriptName() == null ? "script" : s.getScriptName(), 0, 300);
    }

    /** Writes the editor text to the script's file (asking for one if it has none). */
    private boolean save(Script s, TextEditor editor) {
        String path = s.getLocation();
        if (path == null) {
            path = FileDialogs.saveFile("Save script", FileDialogs.assetDirectory("scripts"),
                    new String[]{"*.lua"}, "Lua scripts");
            if (FileDialogs.cancelled(path)) return false;
            if (!path.endsWith(".lua")) path += ".lua";
        }
        try {
            Files.writeString(Path.of(path), editor.getText(), StandardCharsets.UTF_8);
            if (s.getLocation() == null) {
                load(s, path); // first save: point the script at its new file
            } else {
                s.setSource(editor.getText());
            }
            return true;
        } catch (IOException e) {
            System.err.println("(ScriptInspector) Failed to save " + path + ": " + e);
            return false;
        }
    }

    private static void load(Script s, String path) {
        try {
            s.loadScript(path);
        } catch (LuaError e) {
            System.err.println("(ScriptInspector) " + e.getMessage());
        }
    }

    private void rebuild(Script s, TextEditor editor) {
        editor.clearMarkers();
        LuaError e = s.rebuild();
        if (e != null) {
            Integer line = ScriptAPI.getErrorLine(e);
            if (line != null) editor.addMarker(line, 0xff0000, 0xff0000, e.getMessage());
        }
    }
}
