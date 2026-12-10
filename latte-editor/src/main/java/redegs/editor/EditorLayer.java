package redegs.editor;

import imgui.ImGui;
import imgui.ImGuiIO;
import imgui.extension.imguizmo.flag.Mode;
import imgui.extension.imguizmo.flag.Operation;
import imgui.flag.ImGuiCol;
import imgui.flag.ImGuiDir;
import imgui.flag.ImGuiDockNodeFlags;
import imgui.flag.ImGuiKey;
import imgui.type.ImInt;
import redegs.Engine;
import redegs.EngineLayer;
import redegs.editor.panels.*;
import redegs.engine.engine.events.KeyPressEvent;
import redegs.engine.engine.system.project.Project;
import redegs.engine.engine.system.scene.Scene;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.lwjgl.glfw.GLFW.*;

/**
 * The editor, attached to the engine as a layer. The engine renders the scene into an offscreen
 * texture; this layer draws the UI around it and drives play mode.
 */
public class EditorLayer implements EngineLayer {
    private final ImGuiBackend backend = new ImGuiBackend();
    private EditorContext ctx;

    private final HierarchyPanel hierarchy = new HierarchyPanel();
    private final InspectorPanel inspector = new InspectorPanel();
    private final AssetsPanel assets = new AssetsPanel();
    private final ViewportPanel viewport = new ViewportPanel();
    private final PerformancePanel performance = new PerformancePanel();

    /** Project folder or scene file to open at startup (may be null). */
    private final String initialTarget;
    private boolean stopRequested = false;
    private double dt;

    public EditorLayer(String initialTarget) {
        this.initialTarget = initialTarget;
    }

    @Override
    public void onAttach(Engine engine) {
        backend.init(Engine.getWindow());
        ctx = new EditorContext(new EditorCamera(Engine.getScreenWidth(), Engine.getScreenHeight()));
        Engine.getRenderer().setCameraOverride(ctx.camera());

        if (initialTarget != null) {
            Path target = Path.of(initialTarget);
            if (Files.isDirectory(target) || target.endsWith(Project.FILE_NAME)) openProject(target);
            else openScene(initialTarget);
        }
        updateTitle();
    }

    /** Point-light icons in the viewport while editing. */
    private final EditorIcons icons = new EditorIcons();

    @Override
    public void onUpdate(double deltaTime) {
        dt = deltaTime;
        if (stopRequested) {
            stopRequested = false;
            ctx.stop();
        }
        if (ctx != null && !Engine.isPlaying()) icons.update(ctx);
    }

    @Override
    public void onRender() {
        backend.beginFrame();

        dockspace();
        menuBar();

        viewport.draw(ctx, (float) dt, this::toolbar);
        hierarchy.draw(ctx);
        inspector.draw(ctx);
        assets.draw(ctx);
        performance.draw();

        shortcuts();

        backend.endFrame();
    }

    @Override
    public boolean onKey(KeyPressEvent event) {
        if (Engine.isPlaying()) {
            if (event.key == GLFW_KEY_ESCAPE && event.action == GLFW_PRESS) {
                stopRequested = true; // applied at the start of the next frame
                return true;
            }
            // The game gets keys only while the viewport has focus.
            return !viewport.isFocused();
        }
        return true; // editing: keys are for the UI (handled through ImGui), never the scene
    }

    @Override
    public void onDetach() {
        if (Engine.isPlaying()) ctx.stop();
        backend.dispose();
    }

    // ------------------------------------------------------------------

    private boolean layoutPending = true;
    private boolean resetRequested = false;

    private void dockspace() {
        int dock = ImGui.getID("EditorDockspace");
        if (layoutPending) {
            layoutPending = false;
            if (resetRequested || backend.isFirstRun() || imgui.internal.ImGui.dockBuilderGetNode(dock) == null) defaultLayout(dock);
            resetRequested = false;
        }
        ImGui.dockSpaceOverViewport(dock, ImGui.getMainViewport(), ImGuiDockNodeFlags.None);
    }

    /** Hierarchy left, inspector right, viewport centre, assets/performance below. */
    private void defaultLayout(int dock) {
        var vp = ImGui.getMainViewport();
        imgui.internal.ImGui.dockBuilderRemoveNode(dock);
        imgui.internal.ImGui.dockBuilderAddNode(dock, imgui.internal.flag.ImGuiDockNodeFlags.DockSpace);
        imgui.internal.ImGui.dockBuilderSetNodeSize(dock, vp.getWorkSizeX(), vp.getWorkSizeY());

        ImInt left = new ImInt(), rest = new ImInt(), right = new ImInt(), centre = new ImInt();
        ImInt bottom = new ImInt(), top = new ImInt();
        imgui.internal.ImGui.dockBuilderSplitNode(dock, ImGuiDir.Left, 0.17f, left, rest);
        imgui.internal.ImGui.dockBuilderSplitNode(rest.get(), ImGuiDir.Right, 0.26f, right, centre);
        imgui.internal.ImGui.dockBuilderSplitNode(centre.get(), ImGuiDir.Down, 0.27f, bottom, top);

        imgui.internal.ImGui.dockBuilderDockWindow("Hierarchy", left.get());
        imgui.internal.ImGui.dockBuilderDockWindow("Inspector", right.get());
        imgui.internal.ImGui.dockBuilderDockWindow("###Viewport", top.get());
        imgui.internal.ImGui.dockBuilderDockWindow("Assets", bottom.get());
        imgui.internal.ImGui.dockBuilderDockWindow("Performance", bottom.get());
        imgui.internal.ImGui.dockBuilderFinish(dock);
    }



    private void menuBar() {
        if (!ImGui.beginMainMenuBar()) return;

        if (ImGui.beginMenu("File")) {
            boolean editing = !Engine.isPlaying();
            if (ImGui.menuItem("New Project...", "", false, editing)) newProjectDialog();
            if (ImGui.menuItem("Open Project...", "", false, editing)) openProjectDialog();
            ImGui.separator();
            if (ImGui.menuItem("New Scene", "Ctrl+N", false, editing)) newScene();
            if (ImGui.menuItem("Open Scene...", "Ctrl+O", false, editing)) openSceneDialog();
            ImGui.separator();
            if (ImGui.menuItem("Save Scene", "Ctrl+S", false, editing)) saveScene(false);
            if (ImGui.menuItem("Save Scene As...", "Ctrl+Shift+S", false, editing)) saveScene(true);
            Project project = Project.current();
            if (ImGui.menuItem("Set as Start Scene", "", false, editing && project != null && ctx.getScenePath() != null)) {
                setStartScene();
            }
            ImGui.separator();
            if (ImGui.menuItem("Run Standalone", "Ctrl+B", false, project != null)) runStandalone();
            ImGui.separator();
            if (ImGui.menuItem("Exit")) glfwSetWindowShouldClose(Engine.getWindow(), true);
            ImGui.endMenu();
        }

        if (ImGui.beginMenu("Edit")) {
            boolean editing = !Engine.isPlaying();
            boolean selected = ctx.getSelectedEntity() != -1;
            if (ImGui.menuItem("Copy", "Ctrl+C", false, editing && selected)) ctx.copySelection();
            if (ImGui.menuItem("Paste", "Ctrl+V", false, editing && ctx.hasCopiedEntity())) ctx.paste();
            if (ImGui.menuItem("Duplicate", "Ctrl+D", false, editing && selected)) ctx.duplicateSelection();
            ImGui.separator();
            if (ImGui.menuItem("Delete", "Del", false, editing && selected)) ctx.deleteEntity(ctx.getSelectedEntity());
            ImGui.endMenu();
        }

        if (ImGui.beginMenu("View")) {
            boolean debug = ctx.renderer().getDebugRendering();
            if (ImGui.menuItem("Debug rendering", "F1", debug)) ctx.renderer().toggleDebugRendering();
            if (ImGui.beginMenu("Normal maps")) {
                var rc = ctx.renderer().getRenderContext();
                if (ImGui.menuItem("Enabled", "", rc.normalMapsEnabled)) rc.normalMapsEnabled = !rc.normalMapsEnabled;
                if (ImGui.menuItem("Show normal buffer", "", rc.normalDebugView)) rc.normalDebugView = !rc.normalDebugView;
                ImGui.endMenu();
            }
            if (ImGui.beginMenu("Ambient occlusion")) {
                var rc = ctx.renderer().getRenderContext();
                if (ImGui.menuItem("Enabled", "", rc.ssaoEnabled)) rc.ssaoEnabled = !rc.ssaoEnabled;
                if (ImGui.menuItem("Show AO buffer", "", rc.ssaoDebugView)) rc.ssaoDebugView = !rc.ssaoDebugView;
                float[] radius = {rc.ssaoRadius};
                if (ImGui.sliderFloat("Radius", radius, 0.05f, 5f)) rc.ssaoRadius = radius[0];
                float[] bias = {rc.ssaoBias};
                if (ImGui.sliderFloat("Bias", bias, 0f, 0.2f)) rc.ssaoBias = bias[0];
                if (ImGui.menuItem("Temporal smoothing", "", rc.ssaoTemporal)) rc.ssaoTemporal = !rc.ssaoTemporal;
                float[] blend = {rc.ssaoTemporalBlend};
                if (ImGui.sliderFloat("New frame weight", blend, 0.02f, 1f)) rc.ssaoTemporalBlend = blend[0];
                ImGui.endMenu();
            }
            if (ImGui.beginMenu("Point light shadows")) {
                var rc = ctx.renderer().getRenderContext();
                if (ImGui.menuItem("Enabled", "", rc.pointShadowsEnabled)) rc.pointShadowsEnabled = !rc.pointShadowsEnabled;
                float[] softness = {rc.pointShadowSoftness};
                if (ImGui.sliderFloat("Softness", softness, 0f, 0.05f)) rc.pointShadowSoftness = softness[0];
                float[] bias = {rc.pointShadowBias};
                if (ImGui.sliderFloat("Bias", bias, 0f, 0.2f)) rc.pointShadowBias = bias[0];
                ImGui.endMenu();
            }
            if (ImGui.menuItem("Focus selection", "F", false, ctx.getSelectedEntity() != -1)) focusSelection();
            ImGui.separator();
            if (ImGui.menuItem("Reset layout")) layoutPending = resetRequested = true;
            ImGui.endMenu();
        }

        String file = ctx.getScenePath() == null ? "(unsaved scene)" : Project.toStored(ctx.getScenePath());
        if (Project.current() != null) file = Project.current().getName() + "  -  " + file;
        ImGui.sameLine(ImGui.getWindowWidth() - ImGui.calcTextSize(file).x - 20);
        ImGui.textDisabled(file);

        ImGui.endMainMenuBar();
    }

    /** Drawn on one line at the top of the viewport. */
    private void toolbar() {
        {
            boolean playing = Engine.isPlaying();
            if (!playing) {
                if (ImGui.button("  Play  ")) ctx.play();
            } else {
                if (ImGui.button("  Stop  ")) ctx.stop();
            }
            ImGui.sameLine();
            ImGui.textDisabled("|");
            ImGui.sameLine();

            ImGui.beginDisabled(playing);
            gizmoButton("Move (G)", Operation.TRANSLATE);
            ImGui.sameLine();
            gizmoButton("Rotate (R)", Operation.ROTATE);
            ImGui.sameLine();
            gizmoButton("Scale (T)", Operation.SCALE);
            ImGui.sameLine();
            boolean local = ctx.getGizmoMode() == Mode.LOCAL;
            if (ImGui.button(local ? "Local" : "World")) ctx.setGizmoMode(local ? Mode.WORLD : Mode.LOCAL);
            ImGui.endDisabled();

            ImGui.sameLine();
            ImGui.textDisabled(playing
                    ? "Playing: changes are discarded on Stop. Esc stops."
                    : String.format("Right-drag to fly (WASD/QE, wheel = speed %.1f)", ctx.camera().getSpeed()));
        }
    }

    private void gizmoButton(String label, int op) {
        boolean active = ctx.getGizmoOperation() == op;
        if (active) ImGui.pushStyleColor(ImGuiCol.Button, ImGui.getStyle().getColor(ImGuiCol.ButtonActive));
        if (ImGui.button(label)) ctx.setGizmoOperation(op);
        if (active) ImGui.popStyleColor();
    }

    private void shortcuts() {
        ImGuiIO io = ImGui.getIO();
        if (io.getWantTextInput() || viewport.isFlying()) return;

        boolean ctrl = io.getKeyCtrl();
        boolean editing = !Engine.isPlaying();

        if (ImGui.isKeyPressed(ImGuiKey.F1, false)) ctx.renderer().toggleDebugRendering();

        if (!editing) return;

        if (ctrl && ImGui.isKeyPressed(ImGuiKey.S, false)) saveScene(io.getKeyShift());
        else if (ctrl && ImGui.isKeyPressed(ImGuiKey.O, false)) openSceneDialog();
        else if (ctrl && ImGui.isKeyPressed(ImGuiKey.N, false)) newScene();
        else if (ctrl && ImGui.isKeyPressed(ImGuiKey.P, false)) ctx.play();
        else if (ctrl && ImGui.isKeyPressed(ImGuiKey.B, false) && Project.current() != null) runStandalone();
        else if (ctrl && ImGui.isKeyPressed(ImGuiKey.C, false)) ctx.copySelection();
        else if (ctrl && ImGui.isKeyPressed(ImGuiKey.V, false)) ctx.paste();
        else if (ctrl && ImGui.isKeyPressed(ImGuiKey.D, false)) ctx.duplicateSelection();
        else if (!ctrl) {
            if (ImGui.isKeyPressed(ImGuiKey.G, false)) ctx.setGizmoOperation(Operation.TRANSLATE);
            if (ImGui.isKeyPressed(ImGuiKey.R, false)) ctx.setGizmoOperation(Operation.ROTATE);
            if (ImGui.isKeyPressed(ImGuiKey.T, false)) ctx.setGizmoOperation(Operation.SCALE);
            if (ImGui.isKeyPressed(ImGuiKey.F, false)) focusSelection();
            if (ImGui.isKeyPressed(ImGuiKey.Delete, false) && ctx.getSelectedEntity() != -1) {
                ctx.deleteEntity(ctx.getSelectedEntity());
            }
        }
    }

    private void focusSelection() {
        int e = ctx.getSelectedEntity();
        if (e == -1) return;
        var t = ctx.transformOf(e);
        if (t == null) return;
        float distance = 6f;
        var model = ctx.esm().getComponent(e, redegs.engine.graphics.Model.class);
        if (model != null && model.getWorldBoundingBox() != null) {
            distance = Math.max(2f, model.getWorldBoundingBox().getRadius() * 2.5f);
        }
        ctx.camera().focus(t.position, distance);
    }

    // ------------------------------------------------------------------
    // Scene files
    // ------------------------------------------------------------------

    private void newScene() {
        ctx.clearSelection();
        ctx.esm().ReplaceScene("untitled", new Scene());
        ctx.esm().SetScene("untitled");
        ctx.setScenePath(null);
        updateTitle();
    }

    private void openSceneDialog() {
        String path = FileDialogs.openFile("Open scene", FileDialogs.assetDirectory("scenes"),
                new String[]{"*.json"}, "Scene files");
        if (!FileDialogs.cancelled(path)) openScene(path);
    }

    void openScene(String path) {
        try {
            ctx.clearSelection();
            Engine.loadScene(path);
            ctx.setScenePath(path);
        } catch (IOException | RuntimeException e) {
            System.err.println("(Editor) Failed to open scene " + path + ": " + e);
        }
        updateTitle();
    }

    private void saveScene(boolean saveAs) {
        String path = ctx.getScenePath();
        if (saveAs || path == null) {
            path = FileDialogs.saveFile("Save scene", FileDialogs.assetDirectory("scenes"),
                    new String[]{"*.json"}, "Scene files");
            if (FileDialogs.cancelled(path)) return;
            if (!path.endsWith(".json")) path += ".json";
        }
        try {
            Engine.getSceneLoader().SaveScene(ctx.esm().GetScene(), path);
            ctx.setScenePath(path);
            System.out.println("(Editor) Saved scene to " + path);
            Project project = Project.current();
            if (project != null && project.getStartScene() == null) setStartScene(); // first scene of a new project
            updateTitle();
        } catch (IOException e) {
            System.err.println("(Editor) Failed to save scene to " + path + ": " + e);
        }
    }

    // ------------------------------------------------------------------
    // Projects
    // ------------------------------------------------------------------

    private void newProjectDialog() {
        String dir = FileDialogs.selectFolder("Choose an empty folder for the new project", FileDialogs.homeDirectory());
        if (FileDialogs.cancelled(dir)) return;
        Path root = Path.of(dir);
        if (Project.isProjectFolder(root)) {
            openProject(root);
            return;
        }
        String name = FileDialogs.input("New project", "Project name", root.getFileName().toString());
        if (FileDialogs.cancelled(name)) return;
        try {
            Project.create(root, name);
            EditorPrefs.setLastProject(root);
            newScene();
        } catch (IOException e) {
            System.err.println("(Editor) Failed to create project in " + root + ": " + e);
        }
        updateTitle();
    }

    private void openProjectDialog() {
        String dir = FileDialogs.selectFolder("Open project folder (contains project.json)", FileDialogs.homeDirectory());
        if (!FileDialogs.cancelled(dir)) openProject(Path.of(dir));
    }

    void openProject(Path dir) {
        try {
            Project project = Project.open(dir);
            EditorPrefs.setLastProject(project.getRoot());
            Path start = project.getStartScenePath();
            if (start != null && Files.isRegularFile(start)) {
                openScene(start.toString());
            } else {
                newScene();
            }
        } catch (IOException e) {
            System.err.println("(Editor) " + e.getMessage());
        }
        updateTitle();
    }

    private void setStartScene() {
        Project project = Project.current();
        if (project == null || ctx.getScenePath() == null) return;
        project.setStartScene(ctx.getScenePath());
        try {
            project.save();
        } catch (IOException e) {
            System.err.println("(Editor) Failed to save project.json: " + e);
        }
    }

    /** Saves, then launches the project as a separate game process (redegs.runtime.GameLauncher). */
    private void runStandalone() {
        Project project = Project.current();
        if (project == null) return;
        if (!Engine.isPlaying() && ctx.getScenePath() != null) saveScene(false);
        if (project.getStartScene() == null) {
            System.err.println("(Editor) Save the scene and use File > Set as Start Scene first.");
            return;
        }
        try {
            String java = Path.of(System.getProperty("java.home"), "bin", "java").toString();
            new ProcessBuilder(java, "-cp", System.getProperty("java.class.path"),
                    "redegs.runtime.GameLauncher", project.getRoot().toString())
                    .inheritIO()
                    .start();
        } catch (IOException e) {
            System.err.println("(Editor) Failed to launch game: " + e);
        }
    }

    private void updateTitle() {
        Project project = Project.current();
        String scene = ctx.getScenePath() == null ? "untitled" : Path.of(ctx.getScenePath()).getFileName().toString();
        Engine.getInstance().setTitle("Latte Editor " + Engine.VERSION + "  -  "
                + (project != null ? project.getName() + " - " : "") + scene);
    }

    ViewportPanel viewport() {
        return viewport;
    }

    EditorContext context() {
        return ctx;
    }
}
