package redegs.editor;

import redegs.Engine;
import redegs.engine.engine.system.project.Project;

import java.nio.file.Path;

/**
 * Entry point of the editor. The engine itself knows nothing about the editor: it is attached as a layer
 * and the scene is rendered into a viewport texture instead of the window.
 *
 * <pre>java redegs.editor.EditorApp [projectDir | scene.json]</pre>
 * With no argument the last opened project is reopened.
 */
public final class EditorApp {
    public static void main(String[] args) throws Exception {
        String target = args.length > 0 ? args[0] : null;
        if (target == null) {
            Path last = EditorPrefs.getLastProject();
            if (last != null && Project.isProjectFolder(last)) target = last.toString();
        }

        Engine engine = Engine.getInstance()
                .setTitle("Latte Editor " + Engine.VERSION)
                .setWindowSize(1600, 900);
        engine.setRenderToScreen(false);
        engine.addLayer(new EditorLayer(target));
        engine.run();
    }
}
