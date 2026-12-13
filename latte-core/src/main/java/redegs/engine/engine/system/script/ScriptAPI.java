package redegs.engine.engine.system.script;

import org.joml.Vector3f;
import org.luaj.vm2.Globals;
import org.luaj.vm2.LuaError;
import org.luaj.vm2.LuaTable;
import org.luaj.vm2.LuaValue;
import org.luaj.vm2.Varargs;
import org.luaj.vm2.lib.OneArgFunction;
import org.luaj.vm2.lib.TwoArgFunction;
import org.luaj.vm2.lib.VarArgFunction;
import org.luaj.vm2.lib.ZeroArgFunction;
import redegs.Engine;
import redegs.engine.engine.system.EntitySceneManager;
import redegs.engine.engine.system.scene.EntityInfo;
import redegs.engine.engine.system.component.Component;
import redegs.engine.engine.system.component.ComponentMeta;
import redegs.engine.engine.system.component.ComponentRegistry;
import redegs.engine.engine.system.script.datatypes.LuaVector3f;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Builds the Lua-facing API.
 *
 * Entity tables ({@code self}, {@code esm.getEntity(id)}, {@code esm.createEntity()}):
 * <pre>
 *   self.id                          -- entity id
 *   self.components                  -- live list: #self.components, ipairs(self.components)
 *   self.components.Transform        -- live lookup by name (class name, getName() or @ComponentMeta name)
 *   self:getComponent("Transform")   -- same as above
 *   self:hasComponent / addComponent / removeComponent / getComponents / destroy
 *   self:getName() / setName(n)      -- nil if unnamed
 *   self:isActive() / setActive(b)   -- switched off: no updates, not drawn, no physics
 *   self:isAlive()                   -- false once destroyed (destroy is applied at the end of the frame)
 *   self:hasTag(t) / addTag(t) / removeTag(t) / getTags()
 *   esm.findByName(n) -> entity or nil, esm.findAllByTag(t) -> list
 * </pre>
 * One table per entity id and one wrapper per component are cached, so {@code a == b} works and
 * looking components up every frame doesn't allocate a new wrapper each time.
 * Every function accepts both dot and colon call syntax.
 */
public class ScriptAPI {

    private static final Map<Integer, LuaTable> ENTITY_TABLES = new HashMap<>();
    private static final Map<Class<?>, Map<String, List<Method>>> EXPOSED_METHODS = new ConcurrentHashMap<>();
    private static final Pattern ERROR_LINE = Pattern.compile(":(\\d+)");

    /** Forget cached entity tables (and any fields scripts stored on them). Called when play starts. */
    public static void reset() {
        ENTITY_TABLES.clear();
        EVENTS.clear();
    }

    public static void setupAPI(Globals globals, int entity) {
        install(globals, entityTable(entity), null, entity);
    }

    /** As above; print/warn report the script and line they were called from to the ScriptLog (Console). */
    public static void setupAPI(Globals globals, int entity, Script owner) {
        install(globals, entityTable(entity), owner, entity);
    }

    /**
     * A full script environment (standard library + engine API) whose {@code self} is a stand-in, not
     * any real entity. For tools that need to know what exists (the script checker); not for running code.
     */
    public static Globals sampleEnvironment() {
        Globals globals = org.luaj.vm2.lib.jse.JsePlatform.standardGlobals();
        install(globals, createEntityTable(-1), null, -1);
        return globals;
    }

    /** Names of the functions a script defines that the engine calls. */
    public static final List<String> CALLBACKS = List.of(
            "OnStart", "OnUpdate", "OnFixedUpdate", "OnLateUpdate",
            "OnEnable", "OnDisable", "OnDestroy", "OnStop",
            "OnCollisionEnter", "OnCollisionExit", "OnTriggerEnter", "OnTriggerExit",
            "OnKeyPressed", "OnKeyReleased", "OnMouseDown", "OnMouseUp", "OnMouseScroll",
            "OnMouseEnter", "OnMouseExit", "OnMouseClick");

    // ------------------------------------------------------------------
    // Global events: events.on / once / off / emit
    // ------------------------------------------------------------------

    private static final class Listener {
        final Script owner;      // null: registered from Java
        final LuaValue fn;
        final boolean once;
        boolean removed;
        Listener(Script owner, LuaValue fn, boolean once) { this.owner = owner; this.fn = fn; this.once = once; }
    }
    private static final Map<String, List<Listener>> EVENTS = new HashMap<>();

    /** Drops the event listeners a script registered (it was destroyed or rebuilt). */
    static void removeListeners(Script owner) {
        for (List<Listener> list : EVENTS.values()) {
            for (Listener l : list) if (l.owner == owner) l.removed = true;
            list.removeIf(l -> l.removed);
        }
    }

    /**
     * Sends an event to every listener (events.on in Lua). Java code can call this too, e.g.
     * {@code ScriptAPI.emit("PlayerDied", LuaValue.valueOf(3))}.
     */
    public static void emit(String name, Varargs args) {
        List<Listener> list = EVENTS.get(name);
        if (list == null || list.isEmpty()) return;
        for (Listener l : new ArrayList<>(list)) {
            if (l.removed) continue;
            if (l.once) l.removed = true;
            if (l.owner == null) {
                l.fn.invoke(args);
            } else if (l.owner.isLive()) {
                l.owner.call(l.fn, "event '" + name + "'", args);
            } else {
                l.removed = true;   // its script failed or is gone
            }
        }
        list.removeIf(l -> l.removed);
    }

    private static LuaTable createEventsTable(Script owner) {
        LuaTable t = new LuaTable();
        class On extends VarArgFunction {
            final boolean once;
            On(boolean once) { this.once = once; }
            @Override
            public Varargs invoke(Varargs args) {
                int a = firstArg(args, t);
                String name = args.arg(a).checkjstring();
                Listener l = new Listener(owner, args.arg(a + 1).checkfunction(), once);
                EVENTS.computeIfAbsent(name, k -> new ArrayList<>()).add(l);
                LuaTable handle = new LuaTable();
                handle.set("cancel", new VarArgFunction() {
                    @Override public Varargs invoke(Varargs x) { l.removed = true; return NIL; }
                });
                return handle;
            }
        }
        t.set("on", new On(false));
        t.set("once", new On(true));
        t.set("off", new VarArgFunction() {
            @Override
            public Varargs invoke(Varargs args) {
                int a = firstArg(args, t);
                List<Listener> list = EVENTS.get(args.arg(a).checkjstring());
                if (list == null) return NIL;
                LuaValue fn = args.arg(a + 1);
                for (Listener l : list) if (fn.isnil() ? l.owner == owner : l.fn.raweq(fn)) l.removed = true;
                list.removeIf(l -> l.removed);
                return NIL;
            }
        });
        t.set("emit", new VarArgFunction() {
            @Override
            public Varargs invoke(Varargs args) {
                int a = firstArg(args, t);
                emit(args.arg(a).checkjstring(), args.subargs(a + 1));
                return NIL;
            }
        });
        return t;
    }

    // ------------------------------------------------------------------
    // Coroutines and timers: start, wait, waitFrames, waitUntil, after, every
    // ------------------------------------------------------------------

    private static Script needOwner(Script owner, String fn) {
        if (owner == null) throw new LuaError(fn + "() is only available in a running script");
        return owner;
    }

    private static void installScheduling(Globals globals, Script owner) {
        globals.set("start", new VarArgFunction() {
            @Override
            public Varargs invoke(Varargs args) {
                return needOwner(owner, "start").startCoroutine(args.checkfunction(1), args.subargs(2));
            }
        });
        globals.set("wait", new VarArgFunction() {
            @Override
            public Varargs invoke(Varargs args) {
                needOwner(owner, "wait").yielding(Math.max(args.optdouble(1, 0), 0), 0, null);
                return globals.yield(NONE);
            }
        });
        globals.set("waitFrames", new VarArgFunction() {
            @Override
            public Varargs invoke(Varargs args) {
                needOwner(owner, "waitFrames").yielding(-1, Math.max(args.optint(1, 1), 1), null);
                return globals.yield(NONE);
            }
        });
        globals.set("waitUntil", new VarArgFunction() {
            @Override
            public Varargs invoke(Varargs args) {
                needOwner(owner, "waitUntil").yielding(-1, 0, args.checkfunction(1));
                return globals.yield(NONE);
            }
        });
        globals.set("after", new VarArgFunction() {
            @Override
            public Varargs invoke(Varargs args) {
                return needOwner(owner, "after").addTimer(args.checkdouble(1), args.checkfunction(2), false);
            }
        });
        globals.set("every", new VarArgFunction() {
            @Override
            public Varargs invoke(Varargs args) {
                return needOwner(owner, "every").addTimer(args.checkdouble(1), args.checkfunction(2), true);
            }
        });
    }

    private static void install(Globals globals, LuaTable entityTable, Script owner, int entity) {
        globals.set("self", entityTable);
        globals.set("entity", entityTable);
        LuaTable esm = createEsmTable();
        globals.set("esm", esm);
        globals.set("scene", esm);

        globals.set("print", new VarArgFunction() {
            @Override
            public Varargs invoke(Varargs args) {
                logFrom(globals, owner, entity, ScriptLog.Level.INFO, joinArgs(args));
                return LuaValue.NIL;
            }
        });
        globals.set("warn", new VarArgFunction() {
            @Override
            public Varargs invoke(Varargs args) {
                logFrom(globals, owner, entity, ScriptLog.Level.WARNING, joinArgs(args));
                return LuaValue.NIL;
            }
        });
        globals.set("vec3", new VarArgFunction() {
            @Override
            public Varargs invoke(Varargs args) {
                return LuaVector3f.create(new Vector3f(
                        (float) args.arg(1).optdouble(0),
                        (float) args.arg(2).optdouble(0),
                        (float) args.arg(3).optdouble(0)
                ));
            }
        });
        globals.set("deltaTime", new ZeroArgFunction() {
            @Override
            public LuaValue call() {
                return LuaValue.valueOf(Engine.getDeltaTime());
            }
        });
        globals.set("noise", redegs.engine.engine.system.script.datatypes.LuaNoise.global());
        globals.set("mesh", redegs.engine.engine.system.script.datatypes.LuaMeshBuilder.global());
        globals.set("Material", redegs.engine.engine.system.script.datatypes.LuaMaterial.global(entity));
        globals.set("shader", redegs.engine.engine.system.script.datatypes.LuaMaterial.shaderGlobal());
        globals.set("physics", createPhysicsTable());
        globals.set("input", createInputTable());
        globals.set("events", createEventsTable(owner));
        installScheduling(globals, owner);
        globals.set("time", new ZeroArgFunction() {
            @Override
            public LuaValue call() {
                return LuaValue.valueOf(org.lwjgl.glfw.GLFW.glfwGetTime());
            }
        });
    }

    // ------------------------------------------------------------------
    // physics / input
    // ------------------------------------------------------------------

    /**
     * physics.raycast(origin, direction, maxDistance [, ignoreEntity]) -> {entity, point, normal, distance} or nil
     * physics.getGravity() / physics.setGravity(vec3)
     */
    private static LuaTable createPhysicsTable() {
        LuaTable t = new LuaTable();
        t.set("raycast", new VarArgFunction() {
            @Override
            public Varargs invoke(Varargs args) {
                Vector3f origin = (Vector3f) convert(args.arg(1), Vector3f.class);
                Vector3f dir = (Vector3f) convert(args.arg(2), Vector3f.class);
                float max = (float) args.arg(3).optdouble(1000.0);
                int ignore = args.arg(4).isnil() ? -1 : toEntityId(args.arg(4));
                redegs.engine.physics.RaycastHit hit = redegs.engine.physics.Physics.raycast(origin, dir, max, ignore);
                if (hit == null) return LuaValue.NIL;
                LuaTable r = new LuaTable();
                r.set("entity", entityTable(hit.entity()));
                r.set("entityId", LuaValue.valueOf(hit.entity()));
                r.set("point", LuaVector3f.create(hit.point()));
                r.set("normal", LuaVector3f.create(hit.normal()));
                r.set("distance", LuaValue.valueOf(hit.distance()));
                return r;
            }
        });
        t.set("getGravity", new ZeroArgFunction() {
            @Override
            public LuaValue call() {
                return LuaVector3f.create(redegs.engine.physics.Physics.getGravity());
            }
        });
        t.set("setGravity", new VarArgFunction() {
            @Override
            public Varargs invoke(Varargs args) {
                redegs.engine.physics.Physics.setGravity((Vector3f) convert(args.arg(1), Vector3f.class));
                return LuaValue.NIL;
            }
        });
        return t;
    }

    /** input.isKeyDown("W"), input.wasPressed("SPACE"). Names are GLFW key names without GLFW_KEY_. */
    private static LuaTable createInputTable() {
        LuaTable t = new LuaTable();
        t.set("isKeyDown", new VarArgFunction() {
            @Override
            public Varargs invoke(Varargs args) {
                return LuaValue.valueOf(redegs.engine.engine.system.Input.isKeyDown(keyCode(args.arg(1))));
            }
        });
        t.set("wasPressed", new VarArgFunction() {
            @Override
            public Varargs invoke(Varargs args) {
                return LuaValue.valueOf(redegs.engine.engine.system.Input.wasPressed(keyCode(args.arg(1))));
            }
        });
        t.set("isMouseDown", new VarArgFunction() {
            @Override
            public Varargs invoke(Varargs args) {
                return valueOf(redegs.engine.engine.system.Input.isMouseDown(mouseButton(args.arg(1))));
            }
        });
        t.set("wasMousePressed", new VarArgFunction() {
            @Override
            public Varargs invoke(Varargs args) {
                return valueOf(redegs.engine.engine.system.Input.wasMousePressed(mouseButton(args.arg(1))));
            }
        });
        t.set("wasMouseReleased", new VarArgFunction() {
            @Override
            public Varargs invoke(Varargs args) {
                return valueOf(redegs.engine.engine.system.Input.wasMouseReleased(mouseButton(args.arg(1))));
            }
        });
        t.set("mousePosition", new VarArgFunction() {
            @Override
            public Varargs invoke(Varargs args) {
                return varargsOf(valueOf(redegs.engine.engine.system.Input.mouseX()), valueOf(redegs.engine.engine.system.Input.mouseY()));
            }
        });
        t.set("mouseDelta", new VarArgFunction() {
            @Override
            public Varargs invoke(Varargs args) {
                return varargsOf(valueOf(redegs.engine.engine.system.Input.mouseDeltaX()), valueOf(redegs.engine.engine.system.Input.mouseDeltaY()));
            }
        });
        t.set("scroll", new VarArgFunction() {
            @Override
            public Varargs invoke(Varargs args) {
                return varargsOf(valueOf(redegs.engine.engine.system.Input.scrollX()), valueOf(redegs.engine.engine.system.Input.scrollY()));
            }
        });
        t.set("screenSize", new VarArgFunction() {
            @Override
            public Varargs invoke(Varargs args) {
                return varargsOf(valueOf(redegs.engine.engine.system.Input.gameWidth()), valueOf(redegs.engine.engine.system.Input.gameHeight()));
            }
        });
        return t;
    }

    private static final String[] BUTTON_NAMES = {"left", "right", "middle"};

    /** "left" / "right" / "middle", or 1 = left, 2 = right, 3 = middle, 4.. = extra buttons. */
    static int mouseButton(LuaValue v) {
        if (v.isnil()) return 0;
        if (v.isnumber()) return v.toint() - 1;
        String name = v.checkjstring().toLowerCase();
        for (int i = 0; i < BUTTON_NAMES.length; i++) if (BUTTON_NAMES[i].equals(name)) return i;
        throw new LuaError("Unknown mouse button '" + name + "' (use \"left\", \"right\", \"middle\" or a number)");
    }

    /** The name scripts get for a mouse button in OnMouseDown etc. */
    static String mouseButtonName(int button) {
        return button >= 0 && button < BUTTON_NAMES.length ? BUTTON_NAMES[button] : "button" + (button + 1);
    }

    private static final Map<Integer, String> KEY_NAMES = new HashMap<>();

    /** The name scripts get for a key in OnKeyPressed: the same names input.isKeyDown takes ("W", "SPACE"). */
    static String keyName(int key) {
        if (KEY_NAMES.isEmpty()) {
            for (java.lang.reflect.Field f : org.lwjgl.glfw.GLFW.class.getFields()) {
                if (!f.getName().startsWith("GLFW_KEY_") || f.getName().equals("GLFW_KEY_LAST")) continue;
                try {
                    KEY_NAMES.putIfAbsent(f.getInt(null), f.getName().substring("GLFW_KEY_".length()));
                } catch (IllegalAccessException ignored) {
                }
            }
        }
        return KEY_NAMES.getOrDefault(key, String.valueOf(key));
    }

    private static final Map<String, Integer> KEY_CODES = new HashMap<>();

    private static int keyCode(LuaValue v) {
        if (v.isnumber()) return v.toint();
        String name = v.checkjstring().toUpperCase().replace(' ', '_');
        return KEY_CODES.computeIfAbsent(name, n -> {
            try {
                return org.lwjgl.glfw.GLFW.class.getField("GLFW_KEY_" + n).getInt(null);
            } catch (ReflectiveOperationException e) {
                throw new LuaError("Unknown key '" + n + "' (use names like W, SPACE, LEFT_SHIFT, F1, 1)");
            }
        });
    }

    // ------------------------------------------------------------------
    // Entity tables
    // ------------------------------------------------------------------

    /** The (cached) Lua table for an entity id. */
    public static LuaTable entityTable(int entity) {
        return ENTITY_TABLES.computeIfAbsent(entity, ScriptAPI::createEntityTable);
    }

    private static LuaTable createEntityTable(int entity) {
        LuaTable entityTable = new LuaTable();
        entityTable.set("id", entity);

        entityTable.set("getComponent", new VarArgFunction() {
            @Override
            public Varargs invoke(Varargs args) {
                Component component = getComponentByName(entity, stringArg(args, entityTable));
                return component == null ? LuaValue.NIL : wrapComponent(component);
            }
        });
        entityTable.set("hasComponent", new VarArgFunction() {
            @Override
            public Varargs invoke(Varargs args) {
                return LuaValue.valueOf(getComponentByName(entity, stringArg(args, entityTable)) != null);
            }
        });
        entityTable.set("addComponent", new VarArgFunction() {
            @Override
            public Varargs invoke(Varargs args) {
                return addComponent(entity, stringArg(args, entityTable));
            }
        });
        entityTable.set("removeComponent", new VarArgFunction() {
            @Override
            public Varargs invoke(Varargs args) {
                return removeComponent(entity, stringArg(args, entityTable));
            }
        });
        entityTable.set("getComponents", new VarArgFunction() {
            @Override
            public Varargs invoke(Varargs args) {
                return componentList(entity);
            }
        });
        entityTable.set("destroy", new VarArgFunction() {
            @Override
            public Varargs invoke(Varargs args) {
                EntitySceneManager.getInstance().deleteEntity(entity);
                return LuaValue.NIL;
            }
        });
        entityTable.set("isAlive", new VarArgFunction() {
            @Override
            public Varargs invoke(Varargs args) {
                return LuaValue.valueOf(EntitySceneManager.getInstance().isAlive(entity));
            }
        });
        entityTable.set("getName", new VarArgFunction() {
            @Override
            public Varargs invoke(Varargs args) {
                EntityInfo info = EntitySceneManager.getInstance().getEntityInfo(entity);
                return info == null || info.getName() == null ? LuaValue.NIL : LuaValue.valueOf(info.getName());
            }
        });
        entityTable.set("setName", new VarArgFunction() {
            @Override
            public Varargs invoke(Varargs args) {
                LuaValue v = args.arg(1).eq_b(entityTable) ? args.arg(2) : args.arg(1);
                requireInfo(entity).setName(v.isnil() ? null : v.tojstring());
                return entityTable;
            }
        });
        entityTable.set("isActive", new VarArgFunction() {
            @Override
            public Varargs invoke(Varargs args) {
                EntityInfo info = EntitySceneManager.getInstance().getEntityInfo(entity);
                return LuaValue.valueOf(info != null && info.isActive());
            }
        });
        entityTable.set("isActiveInHierarchy", new VarArgFunction() {
            @Override
            public Varargs invoke(Varargs args) {
                return LuaValue.valueOf(EntitySceneManager.getInstance().isAlive(entity)
                        && EntitySceneManager.getInstance().isActiveInHierarchy(entity));
            }
        });
        entityTable.set("setActive", new VarArgFunction() {
            @Override
            public Varargs invoke(Varargs args) {
                LuaValue v = args.arg(1).eq_b(entityTable) ? args.arg(2) : args.arg(1);
                requireInfo(entity).setActive(v.toboolean());
                return entityTable;
            }
        });
        entityTable.set("hasTag", new VarArgFunction() {
            @Override
            public Varargs invoke(Varargs args) {
                EntityInfo info = EntitySceneManager.getInstance().getEntityInfo(entity);
                return LuaValue.valueOf(info != null && info.hasTag(stringArg(args, entityTable)));
            }
        });
        entityTable.set("addTag", new VarArgFunction() {
            @Override
            public Varargs invoke(Varargs args) {
                requireInfo(entity).addTag(stringArg(args, entityTable));
                return entityTable;
            }
        });
        entityTable.set("removeTag", new VarArgFunction() {
            @Override
            public Varargs invoke(Varargs args) {
                requireInfo(entity).removeTag(stringArg(args, entityTable));
                return entityTable;
            }
        });
        entityTable.set("getTags", new VarArgFunction() {
            @Override
            public Varargs invoke(Varargs args) {
                LuaTable list = new LuaTable();
                EntityInfo info = EntitySceneManager.getInstance().getEntityInfo(entity);
                if (info != null) {
                    int i = 1;
                    for (String t : info.getTags()) list.set(i++, LuaValue.valueOf(t));
                }
                return list;
            }
        });
        // entity:send("Damage", 10): calls Damage(10) in the entity's script, if it has one. Returns true if it did.
        entityTable.set("send", new VarArgFunction() {
            @Override
            public Varargs invoke(Varargs args) {
                int a = firstArg(args, entityTable);
                return valueOf(ScriptManager.send(entity, args.arg(a).checkjstring(), args.subargs(a + 1)));
            }
        });

        // self:getMaterial(slot), getSharedMaterial, setMaterial, materialCount
        redegs.engine.engine.system.script.datatypes.LuaMaterial.installEntityMethods(entityTable, entity);

        // Kept for older scripts: self.components is always live now, so there's nothing to refresh.
        entityTable.set("refresh", new VarArgFunction() {
            @Override
            public Varargs invoke(Varargs args) {
                return entityTable;
            }
        });

        LuaTable meta = new LuaTable();
        meta.set(LuaValue.INDEX, new TwoArgFunction() {
            @Override
            public LuaValue call(LuaValue table, LuaValue key) {
                // Not stored on the table, so every read of self.components reflects the scene right now.
                if (key.isstring() && "components".equals(key.tojstring())) {
                    return componentList(entity);
                }
                return LuaValue.NIL;
            }
        });
        meta.set(LuaValue.TOSTRING, new OneArgFunction() {
            @Override
            public LuaValue call(LuaValue table) {
                EntityInfo info = EntitySceneManager.getInstance().getEntityInfo(entity);
                String name = info == null || info.getName() == null ? "" : " '" + info.getName() + "'";
                boolean alive = EntitySceneManager.getInstance().isAlive(entity);
                return LuaValue.valueOf("Entity(" + entity + name + (alive ? "" : ", destroyed") + ")");
            }
        });
        entityTable.setmetatable(meta);

        return entityTable;
    }

    /**
     * A snapshot list of the entity's components as a proper Lua sequence (# and ipairs work),
     * with a by-name lookup on the metatable so names don't show up as extra entries in pairs().
     */
    private static LuaTable componentList(int entity) {
        LuaTable list = new LuaTable();
        int index = 1;
        for (Object object : EntitySceneManager.getInstance().getComponents(entity)) {
            if (object instanceof Component component) {
                list.set(index++, wrapComponent(component));
            }
        }

        LuaTable meta = new LuaTable();
        meta.set(LuaValue.INDEX, new TwoArgFunction() {
            @Override
            public LuaValue call(LuaValue table, LuaValue key) {
                if (!key.isstring() || key.isnumber()) return LuaValue.NIL;
                Component component = getComponentByName(entity, key.tojstring());
                return component == null ? LuaValue.NIL : wrapComponent(component);
            }
        });
        list.setmetatable(meta);
        return list;
    }

    private static LuaTable entityList(List<Integer> ids) {
        LuaTable list = new LuaTable();
        int index = 1;
        for (int id : ids) list.set(index++, entityTable(id));
        return list;
    }

    private static EntityInfo requireInfo(int entity) {
        EntitySceneManager esm = EntitySceneManager.getInstance();
        EntityInfo info = esm.getEntityInfo(entity);
        if (info == null || !esm.isAlive(entity)) throw new LuaError("Entity " + entity + " has been destroyed");
        return info;
    }

    private static LuaValue addComponent(int entity, String name) {
        if (!EntitySceneManager.getInstance().isAlive(entity)) {
            throw new LuaError("Can't add " + name + " to entity " + entity + ": it has been destroyed");
        }
        ComponentRegistry.Entry entry = findComponentEntry(name);
        if (entry == null) {
            throw new LuaError("Unknown component type '" + name + "'. See esm.componentTypes().");
        }

        EntitySceneManager esm = EntitySceneManager.getInstance();
        // The store holds one component per type per entity; adding again would silently replace (and lose) it.
        Object existing = esm.getComponent(entity, entry.type());
        if (existing instanceof Component component) {
            return wrapComponent(component);
        }

        Component component = entry.factory().apply(entity);
        esm.addComponent(entity, component);
        return wrapComponent(component);
    }

    private static LuaValue removeComponent(int entity, String name) {
        Component component = getComponentByName(entity, name);
        if (component == null) {
            return LuaValue.FALSE;
        }
        component.OnDelete();
        EntitySceneManager.getInstance().removeComponent(entity, component.getClass());
        return LuaValue.TRUE;
    }

    // ------------------------------------------------------------------
    // esm / scene table
    // ------------------------------------------------------------------

    private static LuaTable createEsmTable() {
        LuaTable esmTable = new LuaTable();

        esmTable.set("createEntity", new VarArgFunction() {
            @Override
            public Varargs invoke(Varargs args) {
                return entityTable(EntitySceneManager.getInstance().createEntity());
            }
        });
        esmTable.set("deleteEntity", new VarArgFunction() {
            @Override
            public Varargs invoke(Varargs args) {
                EntitySceneManager.getInstance().deleteEntity(entityArg(args, esmTable, 0));
                return LuaValue.NIL;
            }
        });
        esmTable.set("entityCount", new VarArgFunction() {
            @Override
            public Varargs invoke(Varargs args) {
                return LuaValue.valueOf(EntitySceneManager.getInstance().entityIds().size());
            }
        });
        esmTable.set("getEntity", new VarArgFunction() {
            @Override
            public Varargs invoke(Varargs args) {
                int id = entityArg(args, esmTable, 0);
                if (!EntitySceneManager.getInstance().isAlive(id)) {
                    return LuaValue.NIL;
                }
                return entityTable(id);
            }
        });
        esmTable.set("getEntities", new VarArgFunction() {
            @Override
            public Varargs invoke(Varargs args) {
                return entityList(EntitySceneManager.getInstance().entityIds());
            }
        });
        esmTable.set("findByName", new VarArgFunction() {
            @Override
            public Varargs invoke(Varargs args) {
                int id = EntitySceneManager.getInstance().findByName(stringArg(args, esmTable));
                return id < 0 ? LuaValue.NIL : entityTable(id);
            }
        });
        esmTable.set("findAllByTag", new VarArgFunction() {
            @Override
            public Varargs invoke(Varargs args) {
                return entityList(EntitySceneManager.getInstance().findAllByTag(stringArg(args, esmTable)));
            }
        });
        esmTable.set("getComponents", new VarArgFunction() {
            @Override
            public Varargs invoke(Varargs args) {
                return componentList(entityArg(args, esmTable, 0));
            }
        });
        esmTable.set("hasComponent", new VarArgFunction() {
            @Override
            public Varargs invoke(Varargs args) {
                int id = entityArg(args, esmTable, 0);
                return LuaValue.valueOf(getComponentByName(id, stringArg(args, esmTable, 1)) != null);
            }
        });
        esmTable.set("getComponent", new VarArgFunction() {
            @Override
            public Varargs invoke(Varargs args) {
                int id = entityArg(args, esmTable, 0);
                Component component = getComponentByName(id, stringArg(args, esmTable, 1));
                return component == null ? LuaValue.NIL : wrapComponent(component);
            }
        });
        esmTable.set("addComponent", new VarArgFunction() {
            @Override
            public Varargs invoke(Varargs args) {
                return addComponent(entityArg(args, esmTable, 0), stringArg(args, esmTable, 1));
            }
        });
        esmTable.set("removeComponent", new VarArgFunction() {
            @Override
            public Varargs invoke(Varargs args) {
                return removeComponent(entityArg(args, esmTable, 0), stringArg(args, esmTable, 1));
            }
        });
        esmTable.set("componentTypes", new VarArgFunction() {
            @Override
            public Varargs invoke(Varargs args) {
                LuaTable types = new LuaTable();
                int index = 1;
                for (ComponentRegistry.Entry entry : ComponentRegistry.all()) {
                    types.set(index++, entry.name());
                }
                return types;
            }
        });

        return esmTable;
    }

    // ------------------------------------------------------------------
    // Component wrappers
    // ------------------------------------------------------------------

    /** The (cached) Lua table for a component, exposing its @LuaExpose methods. */
    public static LuaTable wrapComponent(Component component) {
        if (component.getScriptHandle() instanceof LuaTable cached) {
            return cached;
        }

        LuaTable table = new LuaTable();
        table.set("name", component.getName());
        table.set("type", component.getClass().getSimpleName());
        table.set("entity", component.getEntity());
        table.set("__java", LuaValue.userdataOf(component));

        for (Map.Entry<String, List<Method>> entry : exposedMethods(component.getClass()).entrySet()) {
            List<Method> overloads = entry.getValue();
            table.set(entry.getKey(), new VarArgFunction() {
                @Override
                public Varargs invoke(Varargs args) {
                    int offset = args.narg() > 0 && args.arg(1).raweq(table) ? 2 : 1;
                    Method method = pickOverload(overloads, args.narg() - offset + 1);
                    try {
                        Class<?>[] types = method.getParameterTypes();
                        Object[] javaArgs = new Object[types.length];
                        for (int i = 0; i < types.length; i++) {
                            javaArgs[i] = convert(args.arg(i + offset), types[i]);
                        }
                        return toLua(method.invoke(component, javaArgs));
                    } catch (InvocationTargetException e) {
                        Throwable cause = e.getTargetException();
                        throw cause instanceof LuaError le ? le : new LuaError(cause);
                    } catch (LuaError e) {
                        throw e;
                    } catch (Exception e) {
                        throw new LuaError(component.getClass().getSimpleName() + "." + method.getName() + ": " + e);
                    }
                }
            });
        }

        component.setScriptHandle(table);
        return table;
    }

    /** @LuaExpose methods of a class grouped by name (overloads are picked by argument count). */
    public static Map<String, List<Method>> exposedMethods(Class<?> type) {
        return EXPOSED_METHODS.computeIfAbsent(type, t -> {
            Map<String, List<Method>> byName = new LinkedHashMap<>();
            for (Method method : t.getMethods()) {
                if (method.isAnnotationPresent(LuaExpose.class)) {
                    byName.computeIfAbsent(method.getName(), k -> new ArrayList<>()).add(method);
                }
            }
            for (List<Method> overloads : byName.values()) {
                overloads.sort(Comparator.comparingInt(Method::getParameterCount));
            }
            return byName;
        });
    }

    private static Method pickOverload(List<Method> overloads, int argCount) {
        for (Method m : overloads) {
            if (m.getParameterCount() == argCount) return m;
        }
        // No exact match: the smallest overload that takes at least that many args (missing ones become nil).
        for (Method m : overloads) {
            if (m.getParameterCount() >= argCount) return m;
        }
        return overloads.get(overloads.size() - 1);
    }

    // ------------------------------------------------------------------
    // Lookup helpers
    // ------------------------------------------------------------------

    private static Component getComponentByName(int entity, String name) {
        if (name == null || name.isBlank()) {
            return null;
        }

        for (Object object : EntitySceneManager.getInstance().getComponents(entity)) {
            if (object instanceof Component component && matchesComponentName(component, name)) {
                return component;
            }
        }

        return null;
    }

    private static ComponentRegistry.Entry findComponentEntry(String name) {
        if (name == null || name.isBlank()) {
            return null;
        }

        for (ComponentRegistry.Entry entry : ComponentRegistry.all()) {
            if (entry.name().equals(name) || entry.type().getSimpleName().equals(name)) {
                return entry;
            }
        }

        return null;
    }

    private static boolean matchesComponentName(Component component, String name) {
        if (name.equals(component.getName()) || component.getClass().getSimpleName().equals(name)) {
            return true;
        }

        ComponentMeta meta = component.getClass().getAnnotation(ComponentMeta.class);
        return meta != null && meta.name().equals(name);
    }

    // ------------------------------------------------------------------
    // Argument helpers (accept both obj.fn(a, b) and obj:fn(a, b))
    // ------------------------------------------------------------------

    private static int firstArg(Varargs args, LuaValue self) {
        return args.narg() > 0 && args.arg(1).raweq(self) ? 2 : 1;
    }

    private static String stringArg(Varargs args, LuaValue self) {
        return stringArg(args, self, 0);
    }

    private static String stringArg(Varargs args, LuaValue self, int index) {
        return args.arg(firstArg(args, self) + index).checkjstring();
    }

    /** An entity argument given as either an id or an entity table. */
    private static int entityArg(Varargs args, LuaValue self, int index) {
        return toEntityId(args.arg(firstArg(args, self) + index));
    }

    public static int toEntityId(LuaValue value) {
        if (value.istable()) {
            return value.get("id").checkint();
        }
        return value.checkint();
    }

    private static String joinArgs(Varargs args) {
        StringBuilder out = new StringBuilder();
        for (int i = 1; i <= args.narg(); i++) {
            if (i > 1) {
                out.append("\t");
            }
            out.append(toDisplayString(args.arg(i)));
        }
        return out.toString();
    }

    /** Like Lua's tostring(): honours a __tostring metamethod (vectors, entities). */
    private static String toDisplayString(LuaValue value) {
        LuaValue meta = value.getmetatable();
        if (meta != null) {
            LuaValue handler = meta.rawget(LuaValue.TOSTRING);
            if (handler.isfunction()) {
                return handler.call(value).tojstring();
            }
        }
        return value.tojstring();
    }

    // ------------------------------------------------------------------
    // Java <-> Lua conversion
    // ------------------------------------------------------------------

    public static Varargs toLua(Object result) {
        if (result == null) return LuaValue.NIL;
        if (result instanceof LuaValue lv) return lv;
        if (result instanceof Vector3f v) return LuaVector3f.create(v);
        if (result instanceof Component c) return wrapComponent(c);
        if (result instanceof Integer i) return LuaValue.valueOf(i);
        if (result instanceof Long l) return LuaValue.valueOf((double) l);
        if (result instanceof Float f) return LuaValue.valueOf(f);
        if (result instanceof Double d) return LuaValue.valueOf(d);
        if (result instanceof Boolean b) return LuaValue.valueOf(b);
        if (result instanceof String s) return LuaValue.valueOf(s);
        return LuaValue.userdataOf(result);
    }

    public static Object convert(LuaValue v, Class<?> type) {
        if (type == int.class || type == Integer.class) {
            // Lets component methods that take an entity id accept an entity table too.
            return v.istable() ? toEntityId(v) : v.toint();
        }
        if (type == float.class || type == Float.class) return (float) v.todouble();
        if (type == double.class || type == Double.class) return v.todouble();
        if (type == long.class || type == Long.class) return v.tolong();
        if (type == boolean.class || type == Boolean.class) return v.toboolean();
        if (type == String.class) return v.isnil() ? null : v.tojstring();
        if (LuaValue.class.isAssignableFrom(type)) return v;

        if (type == Vector3f.class) {
            // Copy, so a setter can't end up sharing (aliasing) another component's vector.
            Vector3f backing = LuaVector3f.backing(v);
            if (backing != null) return new Vector3f(backing);
            if (v.istable()) {
                return new Vector3f(
                        (float) v.get("x").optdouble(0),
                        (float) v.get("y").optdouble(0),
                        (float) v.get("z").optdouble(0)
                );
            }
            throw new LuaError("Expected vec3, got " + v.typename());
        }

        if (Component.class.isAssignableFrom(type) && v.istable()) {
            LuaValue raw = v.rawget(LuaValue.valueOf("__java"));
            if (raw.isuserdata(type)) return raw.touserdata(type);
        }

        if (v.isnil() && !type.isPrimitive()) return null;

        throw new LuaError("Unsupported argument type " + type.getSimpleName() + " (got " + v.typename() + ")");
    }

    private static void logFrom(Globals globals, Script owner, int entity, ScriptLog.Level level, String text) {
        int line = globals.debuglib instanceof LuaLineHook hook ? hook.currentLine() : -1;
        String file = owner == null ? null : owner.getLocation();
        String chunk = owner == null ? null : owner.getChunkName();
        ScriptLog.log(level, text, null, file, chunk, line, entity);
    }

    public static Integer getErrorLine(LuaError e) {
        if (e.getMessage() == null) return null;
        Matcher matcher = ERROR_LINE.matcher(e.getMessage());
        if (matcher.find()) {
            return Integer.parseInt(matcher.group(1));
        }
        return null;
    }
}
