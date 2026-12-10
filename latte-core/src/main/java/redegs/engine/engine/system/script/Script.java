package redegs.engine.engine.system.script;

import redegs.engine.engine.system.project.Project;
import com.google.gson.JsonObject;
import org.luaj.vm2.Globals;
import org.luaj.vm2.LuaError;
import org.luaj.vm2.LuaValue;
import org.luaj.vm2.lib.jse.JsePlatform;
import redegs.Engine;
import redegs.engine.engine.system.EntitySceneManager;
import redegs.engine.engine.system.component.Component;
import redegs.engine.engine.system.component.ComponentMeta;
import redegs.engine.engine.system.component.ComponentRegistry;

import java.nio.file.Files;
import java.nio.file.Path;

@ComponentMeta(name = "Script", category = "Scripting", description = "A Lua script responsible for controlling entity behaviour.")
public class Script extends Component {
    protected String scriptName = "Script";
    protected String source = "";
    protected String location;

    protected Globals globals;
    protected LuaValue fnOnStart = LuaValue.NIL;
    protected LuaValue fnOnUpdate = LuaValue.NIL;
    protected LuaValue fnOnDelete;
    protected LuaValue fnOnDraw;
    protected LuaValue fnOnQuit;

    protected boolean loaded = false;   // built (top-level code ran) and ready to start
    protected boolean started = false;  // OnStart has been called for the current build
    private boolean errored = false;    // stop calling into a script after it fails, until it's rebuilt
    private String lastError;


    public Script(int entity) {
        super(entity);
        name = "ScriptComponent";
    }

    public Script(String scriptName, int entity) {
        super(entity);
        name = "ScriptComponent";
        this.scriptName = scriptName;
    }

    public Script(String scriptName, String path, int entity) {
        super(entity);
        name = "ScriptComponent";
        this.scriptName = scriptName;
        this.location = path;
        loadScript(location);
    }

    static {
        ComponentRegistry.register(
                Script.class,
                entity -> new Script(entity)
        );
    }

    /**
     * Points this script at a .lua file. In the editor (or before play has started) it is only
     * compiled to check for syntax errors; during play it is built and started straight away.
     */
    @LuaExpose
    public void loadScript(String location) {
        if (location == null) return;

        try {
            this.source = Files.readString(Path.of(location));
        } catch (Exception e) {
            throw new LuaError("Failed to read lua script: " + location);
        }
        this.location = location;

        rebuild();
    }

    /**
     * Editor / before play: compile only (reports syntax errors, runs nothing).
     * During play: rebuild from scratch (fresh globals, top-level code runs) and call OnStart again.
     */
    @LuaExpose
    public LuaError rebuild() {
        if (!ScriptManager.isRunning()) {
            return compile();
        }

        LuaError error = build();
        if (error == null) {
            OnStart();
        }
        return error;
    }

    /** Checks the source for syntax errors without running any of it. */
    LuaError compile() {
        refreshSourceFromFile();
        clearState();
        try {
            JsePlatform.standardGlobals().load(source, "@" + getChunkName());
            return null;
        } catch (LuaError e) {
            return fail("compile", e);
        }
    }

    /** Fresh globals + API, runs the top-level code and looks up the callbacks. Does not call OnStart. */
    LuaError build() {
        refreshSourceFromFile();
        clearState();
        globals = JsePlatform.standardGlobals();

        try {
            ScriptAPI.setupAPI(globals, entity);

            // Build from the source string so scripts that only exist inside a scene file work too.
            LuaValue chunk = globals.load(source, "@" + getChunkName());
            chunk.call();

            fnOnStart = globals.get("OnStart");
            fnOnUpdate = globals.get("OnUpdate");
            loaded = true;
            return null;
        } catch (LuaError e) {
            return fail("build", e);
        } catch (RuntimeException e) {
            return fail("build", new LuaError(e));
        }
    }

    private void clearState() {
        loaded = false;
        started = false;
        errored = false;
        lastError = null;
        fnOnStart = LuaValue.NIL;
        fnOnUpdate = LuaValue.NIL;
    }

    /** Re-read the file so the editor's "Load" button and saved scenes see what was actually built. */
    private void refreshSourceFromFile() {
        if (location == null) return;
        try {
            source = Files.readString(Path.of(location));
        } catch (Exception e) {
            System.err.println("(Script.java) Could not re-read " + location + ", using cached source instead.");
        }
    }

    private LuaError fail(String phase, LuaError e) {
        errored = true;
        loaded = false;
        String message = e.getMessage();
        // LuaJ prefixes runtime errors with the raw chunk name ("@Script.lua:12 ..."); drop the '@'.
        lastError = message != null && message.startsWith("@") ? message.substring(1) : message;
        System.err.println("[Lua] " + getChunkName() + " (entity " + entity + ") failed in " + phase + ": " + lastError);
        return e;
    }

    /** Calls a Lua callback; an error disables this script (until rebuilt) instead of crashing the game loop. */
    private void invoke(LuaValue fn, String phase, LuaValue arg) {
        if (fn == null || fn.isnil()) return;
        try {
            fn.call(arg);
        } catch (LuaError e) {
            fail(phase, e);
        } catch (RuntimeException e) {
            fail(phase, new LuaError(e));
        }
    }

    private String getChunkName() {
        if (location != null) {
            Path fileName = Path.of(location).getFileName();
            if (fileName != null) return fileName.toString();
        }
        return scriptName != null ? scriptName : "script";
    }

    @Override
    public JsonObject Save() {
        super.Save();
        JsonObject o = new JsonObject();
        o.addProperty("scriptName", scriptName);
        o.addProperty("source", source);
        if (location != null) {
            o.addProperty("location", Project.toStored(location));
        }
        return o;
    }

    /**
     * Restores the script's source but does NOT build or run it: loading a scene must not execute Lua
     * (the scene isn't current yet, and top-level code would run inside the editor).
     * ScriptManager.buildAllScripts() builds everything once play starts.
     */
    @Override
    public void Load(JsonObject data) {
        super.Load(data);
        if (data.has("scriptName") && !data.get("scriptName").isJsonNull()) {
            scriptName = data.get("scriptName").getAsString();
        }
        if (data.has("source") && !data.get("source").isJsonNull()) {
            source = data.get("source").getAsString();
        }

        // Older saves wrote "location": null, which Gson reads back as JsonNull, not null.
        location = data.has("location") && !data.get("location").isJsonNull()
                ? Project.resolve(data.get("location").getAsString()) : null;

        if (location != null && !Files.isRegularFile(Path.of(location))) {
            System.err.println("(Script.java) Lua file " + location + " not found, using the source saved in the scene.");
        } else {
            refreshSourceFromFile();
        }
        clearState();
    }


    @Override
    public void OnUpdate() {
        super.OnUpdate();

        if (!loaded || errored || !started || !Engine.isPlaying()) return;
        invoke(fnOnUpdate, "OnUpdate", LuaValue.valueOf(Engine.getDeltaTime()));
    }

    /** Calls OnStart once per build. */
    public void OnStart() {
        if (!loaded || errored || started || !Engine.isPlaying()) return;
        started = true;
        invoke(fnOnStart, "OnStart", LuaValue.NIL);
    }

    /** For unsaved scripts (no file): lets the editor hand over its text before compiling. */
    public void setSource(String source) {
        this.source = source == null ? "" : source;
    }

    public String getLastError() {
        return lastError;
    }

    @LuaExpose
    public String getSource() {
        return source;
    }

    @LuaExpose
    public String getScriptName() {
        return scriptName;
    }

    @LuaExpose
    public String getLocation() {
        return location;
    }

    @LuaExpose
    public boolean isLoaded() {
        return loaded;
    }
}
