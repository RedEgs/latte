package redegs.runtime;

import redegs.Engine;
import redegs.EngineLayer;
import redegs.engine.engine.system.project.Project;
import redegs.engine.engine.system.scene.SceneLoading;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.lwjgl.glfw.GLFW.glfwSetWindowShouldClose;
import static org.lwjgl.opengl.GL33C.*;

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

        GameLauncher launcher = new GameLauncher(scene);
        launcher.title = title;
        Engine.getInstance()
                .setTitle(title)
                .addLayer(launcher)
                .run();
    }

    private String title = "Latte";

    @Override
    public void onAttach(Engine engine) {
        Project project = Project.current();
        if (project != null) project.getSettings().applyRendering(Engine.getRenderer().getRenderContext());
        // Loads in the background: the window keeps responding and shows progress (onRender) meanwhile.
        SceneLoading.start(scene.toString(), loaded -> {
            Engine.getInstance().setTitle(title);
            Engine.beginPlay();
        }, error -> {
            System.err.println("(Game) Failed to load start scene " + scene + ": " + error);
            glfwSetWindowShouldClose(Engine.getWindow(), true);
        }, null);
    }

    private int lastPercent = -1;

    /** While loading: a progress bar and a row of pulsing blocks (cleared rectangles; no text, so no font needed). */
    @Override
    public void onRender() {
        SceneLoading.Job job = SceneLoading.current();
        if (job == null) return;
        int w = Engine.getScreenWidth(), h = Engine.getScreenHeight();
        float p = job.progress();

        glBindFramebuffer(GL_FRAMEBUFFER, 0);
        glViewport(0, 0, w, h);
        glDisable(GL_DEPTH_TEST);
        glClearColor(0.06f, 0.06f, 0.07f, 1f);
        glClear(GL_COLOR_BUFFER_BIT);
        glEnable(GL_SCISSOR_TEST);

        int barW = Math.max(200, w / 3), barH = Math.max(6, h / 120);
        int x = (w - barW) / 2, y = h / 2 - barH / 2;
        rect(x - 2, y - 2, barW + 4, barH + 4, 0.25f, 0.25f, 0.28f);
        rect(x, y, barW, barH, 0.1f, 0.1f, 0.11f);
        rect(x, y, Math.round(barW * p), barH, 0.85f, 0.62f, 0.35f);

        // Pulsing blocks under the bar: they keep moving as long as the game is responding.
        double t = org.lwjgl.glfw.GLFW.glfwGetTime();
        int n = 5, size = Math.max(6, barH), gap = size;
        int bx = (w - (n * size + (n - 1) * gap)) / 2, by = y - size * 4;
        for (int i = 0; i < n; i++) {
            float a = (float) (0.5 + 0.5 * Math.sin(t * 5.0 - i * 0.7));
            float c = 0.2f + 0.6f * a;
            rect(bx + i * (size + gap), by, size, size, c, c * 0.75f, c * 0.45f);
        }
        glDisable(GL_SCISSOR_TEST);
        glEnable(GL_DEPTH_TEST);

        int percent = Math.round(p * 100);
        if (percent != lastPercent) {
            lastPercent = percent;
            Engine.getInstance().setTitle(title + "  -  Loading " + percent + "%");
        }
    }

    private static void rect(int x, int y, int w, int h, float r, float g, float b) {
        if (w <= 0 || h <= 0) return;
        glScissor(x, y, w, h);
        glClearColor(r, g, b, 1f);
        glClear(GL_COLOR_BUFFER_BIT);
    }

    @Override
    public void onDetach() {
        Engine.endPlay();
    }
}
