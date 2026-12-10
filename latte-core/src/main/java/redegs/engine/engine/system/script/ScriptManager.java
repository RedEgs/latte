package redegs.engine.engine.system.script;

import redegs.engine.engine.system.EntitySceneManager;

import java.util.ArrayList;
import java.util.List;

public class ScriptManager {
    private static boolean running = false;

    /** True once play has started and scripts are live (false in the editor). */
    public static boolean isRunning() {
        return running;
    }

    /**
     * Builds every script first, then starts them, so any script's OnStart can rely on
     * every other script's top-level code having already run.
     */
    /** Play stopped: scripts stop receiving callbacks (they are rebuilt from scratch on the next play). */
    public static void stopAll() {
        running = false;
        ScriptAPI.reset();
    }

    public static void buildAllScripts() {
        ScriptAPI.reset();

        EntitySceneManager esm = EntitySceneManager.getInstance();
        List<Script> scripts = new ArrayList<>(esm.GetScene().getStore(Script.class).get());
        for (Script s : scripts) {
            s.build();
        }

        running = true;
        for (Script s : scripts) {
            // Scripts on switched-off entities start when they are first updated (switched on).
            if (esm.isActiveInHierarchy(s.getEntity())) s.OnStart();
        }
    }
}
