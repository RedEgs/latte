package redegs.engine.engine.system.script;

import redegs.engine.engine.system.project.Project;
import com.google.gson.JsonObject;
import org.luaj.vm2.Globals;
import org.luaj.vm2.LuaError;
import org.luaj.vm2.LuaTable;
import org.luaj.vm2.LuaValue;
import org.luaj.vm2.lib.jse.JsePlatform;
import redegs.Engine;
import redegs.engine.engine.system.EntitySceneManager;
import redegs.engine.engine.system.component.Component;
import redegs.engine.engine.system.component.ComponentMeta;
import redegs.engine.engine.system.component.ComponentRegistry;

import java.nio.file.Files;
import java.nio.file.Path;

@redegs.engine.engine.system.component.UpdateOrder(-100)   // before everything that reacts to what scripts change
@ComponentMeta(name = "Script", category = "Scripting", description = "A Lua script responsible for controlling entity behaviour.")
public class Script extends Component {
    protected String scriptName = "Script";
    protected String source = "";
    protected String location;

    protected Globals globals;
    protected LuaValue fnOnStart = LuaValue.NIL;
    protected LuaValue fnOnFixedUpdate = LuaValue.NIL;
    protected LuaValue fnOnUpdate = LuaValue.NIL;
    /** The engine callbacks ({@link ScriptAPI#CALLBACKS}) this script defines, by name. */
    private final java.util.Map<String, LuaValue> callbacks = new java.util.HashMap<>();

    /** Whether the entity was active last frame (for OnEnable/OnDisable). Managed by ScriptManager. */
    boolean wasActive;
    /** Seconds this script has been updated for (paused while its entity is switched off). */
    private double clock;

    /** A coroutine started with start(fn); resumed by the script's update once what it waits for is done. */
    private static final class Co {
        final org.luaj.vm2.LuaThread thread;
        final LuaValue handle;
        double wakeAt;          // waiting for clock >= wakeAt
        int frames;             // or for this many more frames
        LuaValue until;         // or until this returns true
        Object[] stack;         // its line-hook frames while suspended
        boolean done;
        Co(org.luaj.vm2.LuaThread thread, LuaValue handle) { this.thread = thread; this.handle = handle; }
    }
    private final java.util.List<Co> coroutines = new java.util.ArrayList<>();
    private Co running;   // the coroutine being resumed right now

    /** after(seconds, fn) / every(seconds, fn). */
    private static final class Timer {
        final LuaValue fn;
        double at;
        final double interval;   // 0 = once
        boolean cancelled;
        Timer(LuaValue fn, double at, double interval) { this.fn = fn; this.at = at; this.interval = interval; }
    }
    private final java.util.List<Timer> timers = new java.util.ArrayList<>();

    protected boolean loaded = false;   // built (top-level code ran) and ready to start
    protected boolean started = false;  // OnStart has been called for the current build
    private boolean errored = false;    // stop calling into a script after it fails, until it's rebuilt
    private String lastError;
    private LuaLineHook hook;
    private static final java.util.regex.Pattern ERROR_AT = java.util.regex.Pattern.compile("^(.+?):(\\d+):?\\s+(.*)$", java.util.regex.Pattern.DOTALL);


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
        hook = new LuaLineHook();
        globals.debuglib = hook;   // lines for print() and call stacks for errors

        try {
            ScriptAPI.setupAPI(globals, entity, this);

            // Build from the source string so scripts that only exist inside a scene file work too.
            LuaValue chunk = globals.load(source, "@" + getChunkName());
            chunk.call();

            for (String name : ScriptAPI.CALLBACKS) {
                LuaValue fn = globals.get(name);
                if (fn.isfunction()) callbacks.put(name, fn);
            }
            fnOnStart = callbacks.getOrDefault("OnStart", LuaValue.NIL);
            fnOnUpdate = callbacks.getOrDefault("OnUpdate", LuaValue.NIL);
            fnOnFixedUpdate = callbacks.getOrDefault("OnFixedUpdate", LuaValue.NIL);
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
        fnOnFixedUpdate = LuaValue.NIL;
        callbacks.clear();
        coroutines.clear();
        timers.clear();
        running = null;
        clock = 0;
        wasActive = false;
        ScriptAPI.removeListeners(this);
    }

    /** Re-read the file so the editor's "Load" button and saved scenes see what was actually built. */
    private void refreshSourceFromFile() {
        if (location == null) return;
        try {
            source = Files.readString(Path.of(location));
        } catch (Exception e) {
            ScriptLog.warn("Could not re-read " + location + ", using the source saved in the scene.", location, getChunkName(), -1, entity);
        }
    }

    private LuaError fail(String phase, LuaError e) {
        errored = true;
        loaded = false;
        String message = e.getMessage() == null ? e.toString() : e.getMessage();
        // The message ends with the Lua call stack (from LuaLineHook): keep that for the details.
        String details = null;
        int stack = message.indexOf("\nstack traceback:");
        if (stack >= 0) {
            details = message.substring(stack + 1).replace("@", "");
            message = message.substring(0, stack);
        }
        // LuaJ prefixes errors with the raw chunk name ("@Script.lua:12 ..."); drop the '@'.
        if (message.startsWith("@")) message = message.substring(1);
        lastError = message;

        int line = -1;
        String text = message;
        java.util.regex.Matcher m = ERROR_AT.matcher(message);
        if (m.matches()) {
            line = Integer.parseInt(m.group(2));
            text = m.group(3);
        }
        String what = switch (phase) {
            case "compile" -> "Syntax error: ";
            case "build" -> "Error while loading the script: ";
            default -> "Error in " + phase + ": ";
        };
        text = text.replaceAll("symbol \\d+ \\((.+?)\\)", "symbol '$1'");   // LuaJ: "unexpected symbol 61 (=)"
        ScriptLog.error(what + text, details, location, getChunkName(), line, entity);
        return e;
    }

    /** Calls a Lua callback; an error disables this script (until rebuilt) instead of crashing the game loop. */
    private void invoke(LuaValue fn, String phase, org.luaj.vm2.Varargs args) {
        if (fn == null || fn.isnil()) return;
        if (hook != null) hook.reset();
        try {
            fn.invoke(args);
        } catch (LuaError e) {
            fail(phase, e);
        } catch (RuntimeException e) {
            fail(phase, new LuaError(e));
        }
    }

    /** True while play is on and this script built without errors (callbacks can run). */
    public boolean isLive() {
        return loaded && !errored && Engine.isPlaying();
    }

    /** True if the script defines this engine callback (e.g. "OnTriggerEnter"). */
    public boolean has(String callback) {
        return callbacks.containsKey(callback);
    }

    /** Calls an engine callback (one of {@link ScriptAPI#CALLBACKS}) if the script defines it. */
    public void fire(String callback, LuaValue... args) {
        LuaValue fn = callbacks.get(callback);
        if (fn == null || !isLive()) return;
        invoke(fn, callback, LuaValue.varargsOf(args));
    }

    /**
     * Calls any function in the script by name (entity:send("Damage", 10) runs the script's Damage(10)).
     * Returns false if it has no such function.
     */
    public boolean call(String function, org.luaj.vm2.Varargs args) {
        if (!isLive()) return false;
        LuaValue fn = globals.get(function);
        if (!fn.isfunction()) return false;
        invoke(fn, function, args);
        return true;
    }

    /** Calls a function value on behalf of this script (an event listener it registered). */
    public void call(LuaValue fn, String phase, org.luaj.vm2.Varargs args) {
        if (isLive()) invoke(fn, phase, args);
    }

    // ------------------------------------------------------------------
    // Coroutines and timers
    // ------------------------------------------------------------------

    /** start(fn, ...): runs fn as a coroutine right away, up to its first wait. Returns a handle. */
    LuaValue startCoroutine(LuaValue fn, org.luaj.vm2.Varargs args) {
        LuaTable handle = new LuaTable();
        Co co = new Co(new org.luaj.vm2.LuaThread(globals, fn.checkfunction()), handle);
        handle.set("cancel", new org.luaj.vm2.lib.VarArgFunction() {
            @Override public org.luaj.vm2.Varargs invoke(org.luaj.vm2.Varargs a) { co.done = true; return NIL; }
        });
        handle.set("isRunning", new org.luaj.vm2.lib.VarArgFunction() {
            @Override public org.luaj.vm2.Varargs invoke(org.luaj.vm2.Varargs a) { return valueOf(!co.done); }
        });
        coroutines.add(co);
        resume(co, args);
        return handle;
    }

    /** What wait()/waitFrames()/waitUntil() call just before yielding: keeps the coroutine's call stack. */
    void yielding(double seconds, int frames, LuaValue until) {
        Co co = running;
        if (co == null) throw new LuaError("wait() only works inside a coroutine: start(function() ... wait(1) ... end)");
        co.wakeAt = seconds >= 0 ? clock + seconds : Double.NaN;
        co.frames = frames;
        co.until = until;
        if (hook != null) co.stack = hook.snapshot(baseDepth);
    }
    private int baseDepth;

    private void resume(Co co, org.luaj.vm2.Varargs args) {
        if (co.done) return;
        Co outer = running;
        int outerBase = baseDepth;
        running = co;
        if (hook != null) {
            baseDepth = hook.depth();
            hook.pushAll(co.stack);
        }
        co.stack = null;
        co.wakeAt = Double.NaN;
        co.frames = 0;
        co.until = null;
        org.luaj.vm2.Varargs r;
        try {
            r = co.thread.resume(args);
        } finally {
            if (hook != null) hook.truncate(baseDepth);
            running = outer;
            baseDepth = outerBase;
        }
        if (!r.arg1().toboolean()) {
            co.done = true;
            fail("coroutine", new LuaError(r.arg(2).tojstring()));
            return;
        }
        if (co.thread.getStatus().equals("dead")) co.done = true;
    }

    LuaValue addTimer(double seconds, LuaValue fn, boolean repeat) {
        fn.checkfunction();
        Timer t = new Timer(fn, clock + Math.max(seconds, 0), repeat ? Math.max(seconds, 1e-4) : 0);
        timers.add(t);
        LuaTable handle = new LuaTable();
        handle.set("cancel", new org.luaj.vm2.lib.VarArgFunction() {
            @Override public org.luaj.vm2.Varargs invoke(org.luaj.vm2.Varargs a) { t.cancelled = true; return NIL; }
        });
        return handle;
    }

    /** Runs due timers and resumes coroutines whose wait is over. Once per frame, after OnUpdate. */
    private void runScheduled() {
        if (!timers.isEmpty()) {
            for (Timer t : new java.util.ArrayList<>(timers)) {
                if (t.cancelled || clock < t.at) continue;
                if (t.interval > 0) {
                    t.at = Math.max(t.at + t.interval, clock);   // fell far behind: don't fire a burst
                } else {
                    t.cancelled = true;
                }
                invoke(t.fn, "timer", LuaValue.NONE);
                if (errored) return;
            }
            timers.removeIf(t -> t.cancelled);
        }
        if (!coroutines.isEmpty()) {
            for (Co co : new java.util.ArrayList<>(coroutines)) {
                if (co.done) continue;
                boolean ready;
                if (co.until != null) {
                    if (hook != null) hook.reset();
                    try {
                        ready = co.until.call().toboolean();
                    } catch (LuaError e) {
                        co.done = true;
                        fail("waitUntil", e);
                        return;
                    }
                } else if (co.frames > 0) {
                    ready = --co.frames == 0;
                } else {
                    ready = Double.isNaN(co.wakeAt) || clock >= co.wakeAt;
                }
                if (ready) {
                    if (hook != null) hook.reset();
                    resume(co, LuaValue.NONE);
                    if (errored) return;
                }
            }
            coroutines.removeIf(co -> co.done);
        }
    }

    /** The script's short name, e.g. "Player.lua". */
    public String getChunkName() {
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
            ScriptLog.warn("Lua file " + location + " not found, using the source saved in the scene.", null, getChunkName(), -1, entity);
        } else {
            refreshSourceFromFile();
        }
        clearState();
    }


    @Override
    public void OnUpdate() {
        super.OnUpdate();

        if (!started) OnStart();   // e.g. its entity was switched off when play began
        if (!loaded || errored || !started || !Engine.isPlaying()) return;
        clock += Engine.getDeltaTime();
        invoke(fnOnUpdate, "OnUpdate", LuaValue.valueOf(Engine.getDeltaTime()));
        if (!errored) runScheduled();
    }

    /** The component (or its entity) was destroyed: OnDestroy, and its listeners, timers and coroutines go. */
    @Override
    public void OnDelete() {
        super.OnDelete();
        if (started) fire("OnDestroy");
        coroutines.clear();
        timers.clear();
        ScriptAPI.removeListeners(this);
    }

    /** Play is stopping. */
    void stopping() {
        if (started) fire("OnStop");
        coroutines.clear();
        timers.clear();
    }

    /** Lua OnFixedUpdate(dt): at a fixed rate, before each physics step. Use it for forces and movement. */
    @Override
    public void OnFixedUpdate(float dt) {
        if (!started) OnStart();
        if (!loaded || errored || !started || !Engine.isPlaying()) return;
        invoke(fnOnFixedUpdate, "OnFixedUpdate", LuaValue.valueOf(dt));
    }

    /** Calls OnStart once per build. */
    public void OnStart() {
        if (!loaded || errored || started || !Engine.isPlaying()) return;
        started = true;
        invoke(fnOnStart, "OnStart", LuaValue.NONE);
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
