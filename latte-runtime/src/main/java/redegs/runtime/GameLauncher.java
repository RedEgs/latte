package redegs.runtime;

import redegs.Engine;
import redegs.EngineLayer;
import redegs.engine.engine.system.project.Project;

import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Runs a project as a game: no editor, the start scene renders straight to the window and play
 * starts immediately.
 *
 * <pre>java redegs.runtime.GameLauncher [projectDir | scene.json]</pre>
 */
public final class GameLauncher implements EngineLayer {
    private final Path scene;

    private GameLauncher(Path scene) {
        this.scene = scene;
    }

    public static void main(String[] args) throws Exception {
        Path target = Path.of(args.length > 0 ? args[0] : ".").toAbsolutePath().normalize();

        Path scene;
        String title;
        if (Files.isRegularFile(target) && target.toString().endsWith(".json") && !target.endsWith(Project.FILE_NAME)) {
            // A bare scene file; use the project around it (if any) for relative paths.
            Path dir = target.getParent();
            while (dir != null && !Project.isProjectFolder(dir)) dir = dir.getParent();
            if (dir != null) Project.open(dir);
            scene = target;
            title = target.getFileName().toString();
        } else {
            Project project = Project.open(target);
            scene = project.getStartScenePath();
            if (scene == null) {
                throw new IllegalStateException("Project " + project.getName() + " has no startScene in " + Project.FILE_NAME);
            }
            title = project.getName();
        }

        Engine.getInstance()
                .setTitle(title)
                .addLayer(new GameLauncher(scene))
                .run();
    }

    @Override
    public void onAttach(Engine engine) {
        try {
            Engine.loadScene(scene.toString());
        } catch (Exception e) {
            throw new RuntimeException("Failed to load start scene " + scene, e);
        }
        Engine.beginPlay();
    }

    @Override
    public void onDetach() {
        Engine.endPlay();
    }
}
