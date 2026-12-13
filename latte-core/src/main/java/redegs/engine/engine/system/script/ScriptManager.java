package redegs.engine.engine.system.script;

import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.joml.Vector4f;
import org.luaj.vm2.LuaValue;
import org.luaj.vm2.Varargs;
import redegs.Engine;
import redegs.engine.engine.system.EntitySceneManager;
import redegs.engine.engine.system.Input;
import redegs.engine.engine.system.scene.Scene;
import redegs.engine.engine.system.script.datatypes.LuaVector3f;
import redegs.engine.graphics.Camera;
import redegs.engine.physics.Physics;
import redegs.engine.physics.RaycastHit;

import java.util.ArrayList;
import java.util.List;

/**
 * Starts and stops scripts with play, and delivers the callbacks that aren't tied to one component's
 * update: OnEnable/OnDisable, OnLateUpdate, input events, mouse-over-entity events, collisions and OnStop.
 */
public class ScriptManager {
    private static boolean running = false;
    /** Entity under the mouse (for OnMouseEnter/Exit/Click), -1 = none. */
    private static int hovered = -1;

    /** True once play has started and scripts are live (false in the editor). */
    public static boolean isRunning() {
        return running;
    }

    /** Play stopped: OnStop, then scripts stop receiving callbacks (they are rebuilt on the next play). */
    public static void stopAll() {
        if (running) {
            for (Script s : scripts()) s.stopping();
        }
        running = false;
        hovered = -1;
        ScriptAPI.reset();
    }

    /**
     * Builds every script first, then starts them, so any script's OnStart can rely on
     * every other script's top-level code having already run.
     */
    public static void buildAllScripts() {
        ScriptAPI.reset();
        hovered = -1;

        EntitySceneManager esm = EntitySceneManager.getInstance();
        List<Script> scripts = scripts();
        for (Script s : scripts) {
            s.build();
        }

        running = true;
        for (Script s : scripts) {
            // Scripts on switched-off entities start when they are first updated (switched on).
            if (esm.isActiveInHierarchy(s.getEntity())) {
                s.wasActive = true;
                s.fire("OnEnable");
                s.OnStart();
            }
        }
    }

    private static List<Script> scripts() {
        Scene scene = EntitySceneManager.getInstance().GetScene();
        return scene == null ? List.of() : new ArrayList<>(scene.getStore(Script.class).get());
    }

    private static Script scriptOf(int entity) {
        EntitySceneManager esm = EntitySceneManager.getInstance();
        if (entity < 0 || !esm.isAlive(entity)) return null;
        Script s = esm.getComponent(entity, Script.class);
        return s != null && s.isLive() ? s : null;
    }

    /** entity:send(name, ...): calls that function in the entity's script. */
    public static boolean send(int entity, String function, Varargs args) {
        Script s = scriptOf(entity);
        return s != null && s.call(function, args);
    }

    // ------------------------------------------------------------------
    // Per frame (called by EntitySceneManager around the scene's update)
    // ------------------------------------------------------------------

    /** Before the components' OnUpdate: OnEnable/OnDisable, then this frame's input events. */
    public static void preUpdate(Scene scene) {
        List<Input.Event> events = Input.takeEvents();
        if (!running || !Engine.isPlaying() || scene == null) return;
        List<Script> scripts = scripts();

        for (Script s : scripts) {
            if (!s.isLive()) continue;
            boolean active = scene.isActiveInHierarchy(s.getEntity());
            if (active == s.wasActive) continue;
            s.wasActive = active;
            s.fire(active ? "OnEnable" : "OnDisable");
        }

        for (Input.Event e : events) {
            String callback;
            LuaValue[] args;
            switch (e.type()) {
                case KEY_PRESSED -> { callback = "OnKeyPressed"; args = new LuaValue[]{LuaValue.valueOf(ScriptAPI.keyName(e.code()))}; }
                case KEY_RELEASED -> { callback = "OnKeyReleased"; args = new LuaValue[]{LuaValue.valueOf(ScriptAPI.keyName(e.code()))}; }
                case MOUSE_DOWN -> { callback = "OnMouseDown"; args = mouseArgs(e); }
                case MOUSE_UP -> { callback = "OnMouseUp"; args = mouseArgs(e); }
                default -> { callback = "OnMouseScroll"; args = new LuaValue[]{LuaValue.valueOf(e.x()), LuaValue.valueOf(e.y())}; }
            }
            for (Script s : scripts) {
                if (s.has(callback) && s.wasActive) s.fire(callback, args);
            }
        }

        updateHover(scene, scripts, events);
    }

    private static LuaValue[] mouseArgs(Input.Event e) {
        return new LuaValue[]{LuaValue.valueOf(ScriptAPI.mouseButtonName(e.code())), LuaValue.valueOf(e.x()), LuaValue.valueOf(e.y())};
    }

    /** After every component's OnUpdate. */
    public static void lateUpdate(Scene scene) {
        if (!running || !Engine.isPlaying() || scene == null) return;
        LuaValue dt = LuaValue.valueOf(Engine.getDeltaTime());
        for (Script s : scripts()) {
            if (s.has("OnLateUpdate") && s.wasActive && scene.isActiveInHierarchy(s.getEntity())) s.fire("OnLateUpdate", dt);
        }
    }

    /**
     * OnMouseEnter / OnMouseExit / OnMouseClick(button) for the entity under the cursor: the first collider a
     * ray from the game camera through the cursor hits (the screen centre while the cursor is captured).
     * Only done while some script uses these.
     */
    private static void updateHover(Scene scene, List<Script> scripts, List<Input.Event> events) {
        boolean wanted = false;
        for (Script s : scripts) {
            if (s.has("OnMouseEnter") || s.has("OnMouseExit") || s.has("OnMouseClick")) { wanted = true; break; }
        }
        if (!wanted) { hovered = -1; return; }

        int now = -1;
        Camera camera = scene.camera;
        boolean captured = org.lwjgl.glfw.GLFW.glfwGetInputMode(Engine.getWindow(), org.lwjgl.glfw.GLFW.GLFW_CURSOR)
                == org.lwjgl.glfw.GLFW.GLFW_CURSOR_DISABLED;
        if (camera != null && (captured || Input.mouseInside())) {
            float nx = captured ? 0 : (float) (Input.mouseX() / Input.gameWidth() * 2 - 1);
            float ny = captured ? 0 : (float) (1 - Input.mouseY() / Input.gameHeight() * 2);
            Matrix4f inv = new Matrix4f(camera.getProjection()).mul(camera.getView()).invert();
            Vector4f near = inv.transform(new Vector4f(nx, ny, -1, 1)), far = inv.transform(new Vector4f(nx, ny, 1, 1));
            Vector3f origin = new Vector3f(near.x, near.y, near.z).div(near.w);
            Vector3f dir = new Vector3f(far.x, far.y, far.z).div(far.w).sub(origin).normalize();
            RaycastHit hit = Physics.raycast(origin, dir, 1000f, -1);
            if (hit != null) now = hit.entity();
        }
        if (now != hovered) {
            Script old = scriptOf(hovered);
            if (old != null) old.fire("OnMouseExit");
            hovered = now;
            Script fresh = scriptOf(now);
            if (fresh != null) fresh.fire("OnMouseEnter");
        }
        if (hovered >= 0) {
            Script s = scriptOf(hovered);
            if (s != null && s.has("OnMouseClick")) {
                for (Input.Event e : events) {
                    if (e.type() == Input.Type.MOUSE_DOWN) s.fire("OnMouseClick", LuaValue.valueOf(ScriptAPI.mouseButtonName(e.code())));
                }
            }
        }
    }

    // ------------------------------------------------------------------
    // Physics
    // ------------------------------------------------------------------

    /**
     * Two bodies started or stopped touching (called by the physics world after a step). Each entity's
     * script gets OnCollisionEnter(other, normal) / OnCollisionExit(other), or OnTriggerEnter/Exit(other)
     * if either is a trigger. The normal points away from the other entity.
     */
    public static void onContact(int a, int b, boolean trigger, boolean enter, Vector3f normalAtoB) {
        if (!running) return;
        String callback = (trigger ? "OnTrigger" : "OnCollision") + (enter ? "Enter" : "Exit");
        Script sa = scriptOf(a), sb = scriptOf(b);
        if (sa != null && sa.has(callback)) {
            sa.fire(callback, contactArgs(b, trigger, enter, normalAtoB, true));
        }
        if (sb != null && sb.has(callback)) {
            sb.fire(callback, contactArgs(a, trigger, enter, normalAtoB, false));
        }
    }

    private static LuaValue[] contactArgs(int other, boolean trigger, boolean enter, Vector3f normalAtoB, boolean forA) {
        LuaValue o = ScriptAPI.entityTable(other);
        if (trigger || !enter || normalAtoB == null) return new LuaValue[]{o};
        Vector3f n = new Vector3f(normalAtoB);
        if (forA) n.negate();   // away from the other body
        return new LuaValue[]{o, LuaVector3f.create(n)};
    }
}
