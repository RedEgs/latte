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
import redegs.engine.engine.system.scene.SceneLoading;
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
    private final ProjectPanel assets = new ProjectPanel();
    private final ViewportPanel viewport = new ViewportPanel();
    private final PerformancePanel performance = new PerformancePanel();
    private final redegs.editor.panels.ConsolePanel console = new redegs.editor.panels.ConsolePanel();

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

        ctx.history().beginFrame();
        dockspace();
        menuBar();

        viewport.draw(ctx, (float) dt, this::toolbar);
        hierarchy.draw(ctx);
        inspector.draw(ctx);
        performance.draw();
        assets.draw(ctx, performance.getDockId());
        console.draw(ctx, assets.getDockId());
        ctx.scriptEditor().draw(ctx, viewport.getDockId());

        shortcuts();
        loadingDialog.draw();

        ctx.history().track();
        ctx.syncOutlines();
        // Material files that were edited are written when the edit ends (a slider let go, a texture dropped).
        boolean active = ImGui.isAnyItemActive();
        if (!active && (wasActive || ImGui.isMouseReleased(0))) {
            int saved = redegs.engine.graphics.MaterialFiles.saveChanged();
            if (saved > 0) System.out.println("(Editor) Saved " + saved + " material file(s).");
        }
        wasActive = active;
        String requested = ctx.takeRequestedScene();
        if (requested != null) openScene(requested);
        if (ctx.history().version() != titleVersion) {
            titleVersion = ctx.history().version();
            updateTitle();
        }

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

    /** The game gets mouse buttons and the wheel only while playing and the viewport is under the mouse. */
    @Override
    public boolean onMouseButton(int button, int action) {
        return !gameHasMouse();
    }

    @Override
    public boolean onScroll(double dx, double dy) {
        return !gameHasMouse();
    }

    private boolean gameHasMouse() {
        if (!Engine.isPlaying()) return false;
        boolean captured = org.lwjgl.glfw.GLFW.glfwGetInputMode(Engine.getWindow(), org.lwjgl.glfw.GLFW.GLFW_CURSOR)
                == org.lwjgl.glfw.GLFW.GLFW_CURSOR_DISABLED;   // a first-person camera took the cursor
        return viewport.isHovered() || (captured && viewport.isFocused());
    }

    @Override
    public void onDetach() {
        if (Engine.isPlaying()) ctx.stop();
        redegs.engine.graphics.MaterialFiles.saveChanged();
        assets.dispose();
        closeProject();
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
        imgui.internal.ImGui.dockBuilderDockWindow("Project", bottom.get());
        imgui.internal.ImGui.dockBuilderDockWindow("Performance", bottom.get());
        imgui.internal.ImGui.dockBuilderDockWindow("###Console", bottom.get());
        imgui.internal.ImGui.dockBuilderFinish(dock);
    }



    private void menuBar() {
        if (!ImGui.beginMainMenuBar()) return;

        if (ImGui.beginMenu("File")) {
            boolean editing = !Engine.isPlaying() && !SceneLoading.isBusy();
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
            if (ImGui.beginMenu("Project", project != null)) {
                if (ImGui.menuItem("Copy outside files into the project...", "", false, editing && !SceneLoading.isBusy())) makeSelfContained();
                ImGui.setItemTooltip("Copies every file the scenes use from outside this project into assets/,\n"
                        + "and rewrites the scenes to refer to assets by GUID. Scenes are backed up first.");
                if (ImGui.menuItem("Rescan assets")) {
                    int created = project.getAssetDatabase().refresh();
                    System.out.println("(Project) " + project.getAssetDatabase().size() + " assets, " + created + " new .meta file(s).");
                }
                if (ImGui.menuItem("Save project settings")) saveProjectSettings(true);
                ImGui.setItemTooltip("Writes the current View menu render settings to project.json.\n"
                        + "(Also happens when you save a scene and when the editor closes.)");
                ImGui.separator();
                var settings = project.getSettings();
                if (ImGui.menuItem("Bake textures", "", settings.compressTextures)) {
                    settings.compressTextures = !settings.compressTextures;
                    saveProjectSettings(true);
                }
                ImGui.setItemTooltip("Stores each texture with its mipmaps, block-compressed (BC1/BC3, BC5 for normal maps),\n"
                        + "and each sky panorama as half floats, in .latte/cache/. Scenes then load\n"
                        + "without decoding images, and textures use about a sixth of the video memory.\n"
                        + "Files are baked the first time a scene uses them, and again when they change.");
                if (ImGui.beginMenu("Baked files")) {
                    if (cacheSizeLabel == null) cacheSizeLabel = String.format("%.1f MB on disk", redegs.engine.graphics.TextureCache.cacheSize() / 1e6);
                    ImGui.textDisabled(cacheSizeLabel);
                    if (ImGui.menuItem("Delete baked files", "", false, !SceneLoading.isBusy())) {
                        int n = redegs.engine.graphics.TextureCache.clearCache();
                        System.out.println("(Project) Deleted " + n + " baked file(s); they are baked again as scenes load.");
                        cacheSizeLabel = null;
                    }
                    ImGui.endMenu();
                } else {
                    cacheSizeLabel = null;
                }
                ImGui.endMenu();
            }
            ImGui.separator();
            if (ImGui.menuItem("Exit")) glfwSetWindowShouldClose(Engine.getWindow(), true);
            ImGui.endMenu();
        }

        if (ImGui.beginMenu("Edit")) {
            boolean editing = !Engine.isPlaying() && !SceneLoading.isBusy();
            boolean selected = ctx.getSelectedEntity() != -1;
            var history = ctx.history();
            if (ImGui.menuItem(history.undoLabel() == null ? "Undo" : "Undo " + history.undoLabel(), "Ctrl+Z", false, editing && history.canUndo())) history.undo();
            if (ImGui.menuItem(history.redoLabel() == null ? "Redo" : "Redo " + history.redoLabel(), "Ctrl+Y", false, editing && history.canRedo())) history.redo();
            if (ImGui.beginMenu("History", editing && history.canUndo())) {
                // Undo back to any earlier step in one go.
                java.util.List<String> labels = history.undoLabels();
                for (int i = 0; i < labels.size() && i < 30; i++) {
                    if (ImGui.menuItem(labels.get(i) + "###hist" + i)) {
                        for (int k = 0; k <= i; k++) history.undo();
                    }
                }
                ImGui.endMenu();
            }
            ImGui.separator();
            if (ImGui.menuItem("Copy", "Ctrl+C", false, editing && selected)) ctx.copySelection();
            if (ImGui.menuItem("Paste", "Ctrl+V", false, editing && ctx.hasCopiedEntity())) ctx.paste();
            if (ImGui.menuItem("Duplicate", "Ctrl+D", false, editing && selected)) ctx.duplicateSelection();
            ImGui.separator();
            if (ImGui.menuItem("Select all", "Ctrl+A", false, editing)) ctx.selectAll();
            if (ImGui.menuItem("Clear selection", "Esc", false, editing && selected)) ctx.clearSelection();
            ImGui.separator();
            int n = ctx.selectionSize();
            if (ImGui.menuItem(n > 1 ? "Delete " + n + " entities" : "Delete", "Del", false, editing && selected)) ctx.deleteSelection();
            ImGui.endMenu();
        }

        if (ImGui.beginMenu("View")) {
            boolean debug = ctx.renderer().getDebugRendering();
            if (ImGui.menuItem("Debug rendering", "F1", debug)) ctx.renderer().toggleDebugRendering();
            if (ImGui.beginMenu("HDR & bloom")) {
                var hdr = Engine.getRenderer().getRenderContext();
                ImGui.textDisabled("Tone mapping");
                for (var t : redegs.engine.graphics.system.render.RenderContext.Tonemapper.values()) {
                    String label = switch (t) { case NONE -> "None (clip at white)"; case REINHARD -> "Reinhard"; case ACES -> "ACES filmic"; };
                    if (ImGui.menuItem(label, "", hdr.tonemapper == t)) hdr.tonemapper = t;
                }
                float[] v = {hdr.exposureEV};
                if (ImGui.sliderFloat("Exposure (EV)", v, -5f, 5f, "%.2f")) hdr.exposureEV = v[0];
                ImGui.setItemTooltip("+1 doubles the brightness, -1 halves it. With auto exposure: a correction on top.");
                if (ImGui.menuItem("Auto exposure", "", hdr.autoExposure)) hdr.autoExposure = !hdr.autoExposure;
                if (hdr.autoExposure) {
                    float[] range = {hdr.autoExposureMinEV, hdr.autoExposureMaxEV};
                    if (ImGui.sliderFloat2("Range (EV)", range, -10f, 10f, "%.1f")) { hdr.autoExposureMinEV = range[0]; hdr.autoExposureMaxEV = range[1]; }
                    ImGui.setItemTooltip("How far auto exposure may brighten dark scenes (max) or darken bright ones (min).");
                    v[0] = hdr.autoExposureSpeed;
                    if (ImGui.sliderFloat("Adapt speed", v, 0.1f, 10f, "%.1f")) hdr.autoExposureSpeed = v[0];
                }
                ImGui.separator();
                if (ImGui.menuItem("Bloom", "", hdr.bloomEnabled)) hdr.bloomEnabled = !hdr.bloomEnabled;
                v[0] = hdr.bloomIntensity;
                if (ImGui.sliderFloat("Bloom intensity", v, 0f, 3f, "%.2f")) hdr.bloomIntensity = v[0];
                v[0] = hdr.bloomThreshold;
                if (ImGui.sliderFloat("Bloom threshold", v, 0f, 5f, "%.2f")) hdr.bloomThreshold = v[0];
                ImGui.setItemTooltip("Brightness where glow starts. 1.0 = brighter than white before exposure; 0 = everything glows a little.");
                v[0] = hdr.bloomKnee;
                if (ImGui.sliderFloat("Bloom softness", v, 0f, 1f, "%.2f")) hdr.bloomKnee = v[0];
                ImGui.setItemTooltip("How gradually glow fades in below the threshold.");
                v[0] = hdr.bloomRadius;
                if (ImGui.sliderFloat("Bloom radius", v, 0.25f, 3f, "%.2f")) hdr.bloomRadius = v[0];
                ImGui.endMenu();
            }
            if (ImGui.beginMenu("Anti-aliasing")) {
                var aa = Engine.getRenderer().getRenderContext();
                if (ImGui.menuItem("Off", "", !aa.fxaaEnabled)) aa.fxaaEnabled = false;
                if (ImGui.menuItem("FXAA", "", aa.fxaaEnabled)) aa.fxaaEnabled = true;
                ImGui.separator();
                if (ImGui.menuItem("Show smoothed pixels", "", aa.fxaaDebugView)) aa.fxaaDebugView = !aa.fxaaDebugView;
                float[] v = {aa.fxaaEdgeThreshold};
                if (ImGui.sliderFloat("Edge threshold", v, 0.03f, 0.35f, "%.3f")) aa.fxaaEdgeThreshold = v[0];
                ImGui.setItemTooltip("Contrast an edge needs, relative to its brightest neighbour. Lower smooths more edges.");
                v[0] = aa.fxaaEdgeThresholdMin;
                if (ImGui.sliderFloat("Dark threshold", v, 0.0f, 0.1f, "%.4f")) aa.fxaaEdgeThresholdMin = v[0];
                ImGui.setItemTooltip("Contrast an edge needs in dark areas.");
                v[0] = aa.fxaaSubpixel;
                if (ImGui.sliderFloat("Subpixel", v, 0f, 1f, "%.2f")) aa.fxaaSubpixel = v[0];
                ImGui.setItemTooltip("Smoothing of single-pixel details. Lower keeps textures sharper.");
                ImGui.endMenu();
            }
            if (ImGui.beginMenu("Frustum culling")) {
                var cull = Engine.getRenderer().getRenderContext();
                if (ImGui.menuItem("Enabled", "", cull.frustumCulling)) cull.frustumCulling = !cull.frustumCulling;
                if (ImGui.menuItem("Freeze (fly out to see what is culled)", "", cull.freezeCulling)) cull.freezeCulling = !cull.freezeCulling;
                ImGui.endMenu();
            }
            if (ImGui.beginMenu("Normal maps")) {
                var rc = ctx.renderer().getRenderContext();
                if (ImGui.menuItem("Enabled", "", rc.normalMapsEnabled)) rc.normalMapsEnabled = !rc.normalMapsEnabled;
                if (ImGui.menuItem("Show normal buffer", "", rc.normalDebugView)) rc.normalDebugView = !rc.normalDebugView;
                ImGui.endMenu();
            }
            if (ImGui.beginMenu("Sun shadows")) {
                var rc = Engine.getRenderer().getRenderContext();
                if (ImGui.menuItem("Enabled", "", rc.sunShadowsEnabled)) rc.sunShadowsEnabled = !rc.sunShadowsEnabled;
                if (ImGui.menuItem("Show cascades", "", rc.sunShadowDebugCascades)) rc.sunShadowDebugCascades = !rc.sunShadowDebugCascades;
                int[] cascades = {rc.sunShadowCascades};
                if (ImGui.sliderInt("Cascades", cascades, 1, 4)) rc.sunShadowCascades = cascades[0];
                int[] sizes = {1024, 2048, 4096};
                for (int size : sizes) {
                    if (ImGui.menuItem("Resolution " + size, "", rc.sunShadowResolution == size)) rc.sunShadowResolution = size;
                }
                float[] dist = {rc.sunShadowDistance};
                if (ImGui.sliderFloat("Distance", dist, 10f, 500f, "%.0f m", imgui.flag.ImGuiSliderFlags.Logarithmic)) rc.sunShadowDistance = dist[0];
                float[] soft = {rc.sunShadowSoftness};
                if (ImGui.sliderFloat("Softness", soft, 0.5f, 3f, "%.1f texels")) rc.sunShadowSoftness = soft[0];
                float[] lambda = {rc.sunShadowSplitLambda};
                if (ImGui.sliderFloat("Split (even..log)", lambda, 0f, 1f)) rc.sunShadowSplitLambda = lambda[0];
                ImGui.endMenu();
            }
            if (ImGui.beginMenu("Sky lighting (IBL)")) {
                var rc = Engine.getRenderer().getRenderContext();
                if (ImGui.menuItem("Enabled", "", rc.iblEnabled)) rc.iblEnabled = !rc.iblEnabled;
                ImGui.textDisabled("Lights the scene from the skybox. Replaces the sun's ambient colour.");
                float[] d = {rc.iblDiffuse};
                if (ImGui.sliderFloat("Diffuse", d, 0f, 4f)) rc.iblDiffuse = d[0];
                float[] s = {rc.iblSpecular};
                if (ImGui.sliderFloat("Reflections", s, 0f, 4f)) rc.iblSpecular = s[0];
                ImGui.endMenu();
            }
            if (ImGui.beginMenu("Ambient occlusion")) {
                var rc = ctx.renderer().getRenderContext();
                if (ImGui.menuItem("Enabled", "", rc.aoEnabled)) rc.aoEnabled = !rc.aoEnabled;
                if (ImGui.menuItem("Show AO buffer", "", rc.aoDebugView)) rc.aoDebugView = !rc.aoDebugView;
                ImGui.separator();
                String[] qualities = {"Low", "Medium", "High"};
                for (int i = 0; i < qualities.length; i++) {
                    if (ImGui.menuItem("Quality: " + qualities[i], "", rc.aoQuality == i)) rc.aoQuality = i;
                }
                if (ImGui.menuItem("Half resolution", "", rc.aoHalfResolution)) rc.aoHalfResolution = !rc.aoHalfResolution;
                ImGui.separator();
                float[] radius = {rc.aoRadius};
                if (ImGui.sliderFloat("Radius", radius, 0.1f, 5f)) rc.aoRadius = radius[0];
                ImGui.setItemTooltip("How far away (world units) geometry can be and still darken a surface.");
                float[] falloff = {rc.aoFalloff};
                if (ImGui.sliderFloat("Falloff", falloff, 0.05f, 1f)) rc.aoFalloff = falloff[0];
                ImGui.setItemTooltip("How gradually occluders fade out towards the radius.");
                float[] intensity = {rc.aoIntensity};
                if (ImGui.sliderFloat("Intensity", intensity, 0.5f, 4f)) rc.aoIntensity = intensity[0];
                ImGui.separator();
                if (ImGui.menuItem("Temporal smoothing", "", rc.aoTemporal)) rc.aoTemporal = !rc.aoTemporal;
                float[] blend = {rc.aoTemporalBlend};
                if (ImGui.sliderFloat("New frame weight", blend, 0.02f, 1f)) rc.aoTemporalBlend = blend[0];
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
            if (ImGui.menuItem("Project files")) assets.focus();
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
                ImGui.beginDisabled(SceneLoading.isBusy());
                if (ImGui.button("  Play  ")) ctx.play();
                ImGui.endDisabled();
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
        if (SceneLoading.isBusy()) return;   // nothing may change the scene while another is loading
        ImGuiIO io = ImGui.getIO();
        // Typing in a script must not trigger G/R/T/F/Delete etc. (the code editor isn't an ImGui text field).
        if (io.getWantTextInput() || viewport.isFlying() || ctx.scriptEditor().hasKeyboardFocus()) return;

        boolean ctrl = io.getKeyCtrl();
        boolean editing = !Engine.isPlaying();

        if (ImGui.isKeyPressed(ImGuiKey.F1, false)) ctx.renderer().toggleDebugRendering();

        if (!editing) return;

        if (ctrl && ImGui.isKeyPressed(ImGuiKey.S, false)) saveScene(io.getKeyShift());
        else if (ctrl && ImGui.isKeyPressed(ImGuiKey.O, false)) openSceneDialog();
        else if (ctrl && ImGui.isKeyPressed(ImGuiKey.N, false)) newScene();
        else if (ctrl && ImGui.isKeyPressed(ImGuiKey.P, false)) ctx.play();
        else if (ctrl && ImGui.isKeyPressed(ImGuiKey.B, false) && Project.current() != null) runStandalone();
        else if (ctrl && ImGui.isKeyPressed(ImGuiKey.Z, false)) {
            if (io.getKeyShift()) ctx.history().redo();
            else ctx.history().undo();
        }
        else if (ctrl && ImGui.isKeyPressed(ImGuiKey.Y, false)) ctx.history().redo();
        else if (ctrl && ImGui.isKeyPressed(ImGuiKey.A, false)) ctx.selectAll();
        else if (ctrl && ImGui.isKeyPressed(ImGuiKey.C, false)) ctx.copySelection();
        else if (ctrl && ImGui.isKeyPressed(ImGuiKey.V, false)) ctx.paste();
        else if (ctrl && ImGui.isKeyPressed(ImGuiKey.D, false)) ctx.duplicateSelection();
        else if (!ctrl) {
            if (ImGui.isKeyPressed(ImGuiKey.G, false)) ctx.setGizmoOperation(Operation.TRANSLATE);
            if (ImGui.isKeyPressed(ImGuiKey.R, false)) ctx.setGizmoOperation(Operation.ROTATE);
            if (ImGui.isKeyPressed(ImGuiKey.T, false)) ctx.setGizmoOperation(Operation.SCALE);
            if (ImGui.isKeyPressed(ImGuiKey.F, false)) focusSelection();
            if (ImGui.isKeyPressed(ImGuiKey.Delete, false) && ctx.getSelectedEntity() != -1 && !assets.isFocused()) {
                ctx.deleteSelection();
            }
            if (ImGui.isKeyPressed(ImGuiKey.Escape, false) && !assets.isFocused()) ctx.clearSelection();
        }
    }

    private void focusSelection() {
        int e = ctx.getSelectedEntity();
        if (e == -1) return;
        if (ctx.selectionSize() > 1) {
            // Frame the whole selection: the middle of everything, far enough back to see it all.
            org.joml.Vector3f min = new org.joml.Vector3f(Float.MAX_VALUE), max = new org.joml.Vector3f(-Float.MAX_VALUE);
            for (int s : ctx.getSelection()) {
                var m = ctx.esm().getComponent(s, redegs.engine.graphics.Model.class);
                var bb = m != null ? m.getWorldBoundingBox() : null;
                if (bb != null) {
                    min.min(bb.min);
                    max.max(bb.max);
                } else if (ctx.transformOf(s) != null) {
                    var p = ctx.transformOf(s).getWorldMatrix().getTranslation(new org.joml.Vector3f());
                    min.min(p);
                    max.max(p);
                }
            }
            if (min.x > max.x) return;
            org.joml.Vector3f centre = new org.joml.Vector3f(min).add(max).mul(0.5f);
            ctx.camera().focus(centre, Math.max(3f, max.distance(min) * 1.2f));
            return;
        }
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
        ctx.history().clear();
        savedVersion = ctx.history().version();
        ctx.esm().ReplaceScene("untitled", new Scene());
        ctx.esm().SetScene("untitled");
        ctx.esm().unloadOtherScenes();
        ctx.setScenePath(null);
        updateTitle();
    }

    private void openSceneDialog() {
        String path = FileDialogs.openFile("Open scene", FileDialogs.assetDirectory("scenes"),
                new String[]{"*.json"}, "Scene files");
        if (!FileDialogs.cancelled(path)) openScene(path);
    }

    /**
     * Opens a scene in the background (SceneLoading): the editor keeps drawing and shows the loading dialog,
     * and the scene that was open stays until the new one is ready.
     */
    void openScene(String path) {
        if (SceneLoading.isBusy()) {
            System.err.println("(Editor) Still loading " + SceneLoading.current().fileName() + "; try again when it's done.");
            return;
        }
        if (Engine.isPlaying()) ctx.stop();
        ctx.clearSelection();
        try {
            SceneLoading.start(path, scene -> {
                ctx.clearSelection();
                ctx.history().clear();
                savedVersion = ctx.history().version();
                ctx.esm().unloadOtherScenes();   // the editor edits one scene at a time
                ctx.setScenePath(path);
                saveEditorState();
                updateTitle();
            }, error -> {
                System.err.println("(Editor) Failed to open scene " + path + ": " + error);
                loadingDialog.showError("Could not open " + Path.of(path).getFileName(),
                        error instanceof java.io.FileNotFoundException ? "The file doesn't exist:\n" + path : String.valueOf(error.getMessage()));
            }, null);
        } catch (RuntimeException e) {
            System.err.println("(Editor) Failed to open scene " + path + ": " + e);
        }
    }

    private final redegs.editor.panels.LoadingDialog loadingDialog = new redegs.editor.panels.LoadingDialog();

    private void saveScene(boolean saveAs) {
        if (SceneLoading.isBusy()) return;   // the asset table is being rebuilt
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
            savedVersion = ctx.history().version();
            System.out.println("(Editor) Saved scene to " + path);
            Project project = Project.current();
            if (project != null && project.getStartScene() == null) setStartScene(); // first scene of a new project
            saveProjectSettings(false);
            saveEditorState();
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
            closeProject();
            Project created = Project.create(root, name);
            created.getSettings().captureRendering(ctx.renderer().getRenderContext());   // start from the current settings
            created.save();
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
            closeProject();
            Project project = Project.open(dir);
            project.getSettings().applyRendering(ctx.renderer().getRenderContext());
            EditorPrefs.setLastProject(project.getRoot());

            // Where this user left off (falls back to the project's start scene).
            ProjectEditorState state = ProjectEditorState.load(project);
            Path scene = state.lastScenePath(project);
            if (scene == null) scene = project.getStartScenePath();
            if (scene != null && Files.isRegularFile(scene)) {
                openScene(scene.toString());
            } else {
                newScene();
            }
            if (state.cameraPosition != null) ctx.camera().setView(state.cameraPosition, state.cameraYaw, state.cameraPitch);
        } catch (IOException e) {
            System.err.println("(Editor) " + e.getMessage());
        }
        updateTitle();
    }

    /** "Baked files" menu text, measured when the menu opens. */
    private String cacheSizeLabel;

    /** Saves the open project's settings and this user's editor state, before another project is opened or the editor closes. */
    private void closeProject() {
        if (Project.current() == null) return;
        saveProjectSettings(false);
        saveEditorState();
    }

    /** Writes the render settings to project.json if they changed (or always, when {@code force}). */
    private void saveProjectSettings(boolean force) {
        Project project = Project.current();
        if (project == null) return;
        boolean changed = project.getSettings().captureRendering(ctx.renderer().getRenderContext());
        if (!changed && !force) return;
        try {
            project.save();
            if (force) System.out.println("(Project) Saved settings to " + project.getRoot().resolve(Project.FILE_NAME));
        } catch (IOException e) {
            System.err.println("(Editor) Failed to save project.json: " + e);
        }
    }

    private void saveEditorState() {
        Project project = Project.current();
        if (project == null) return;
        ProjectEditorState state = new ProjectEditorState();
        if (ctx.getScenePath() != null) {
            Path scene = Path.of(ctx.getScenePath()).toAbsolutePath().normalize();
            if (scene.startsWith(project.getRoot())) state.lastScene = project.getRoot().relativize(scene).toString().replace('\\', '/');
        }
        state.cameraPosition = new org.joml.Vector3f(ctx.camera().getPosition());
        state.cameraYaw = ctx.camera().getYaw();
        state.cameraPitch = ctx.camera().getPitch();
        state.save(project);
    }

    /** File > Project > Copy outside files into the project. */
    private void makeSelfContained() {
        Project project = Project.current();
        if (project == null) return;
        try {
            var external = redegs.engine.engine.system.project.ProjectMigration.externalFiles(project);
            long bytes = 0;
            for (Path p : external) bytes += Files.size(p);
            String question = external.isEmpty()
                    ? "Every file the scenes use is already inside the project.\n\nRewrite the scenes to refer to assets by GUID? (The scene files are backed up to .latte/backup first.)"
                    : String.format("The scenes use %d file(s) from outside the project (%.1f MB, plus the files models need).%n%n"
                    + "Copy them into assets/ and rewrite the scenes to use the copies? The scene files are backed up to .latte/backup first.",
                    external.size(), bytes / 1048576.0);
            if (!FileDialogs.confirm("Make the project self-contained", question)) return;

            if (ctx.getScenePath() != null) saveScene(false);   // so the open scene's edits are included
            var report = redegs.engine.engine.system.project.ProjectMigration.run(project);
            System.out.println("(Project) " + report);
            if (ctx.getScenePath() != null) openScene(ctx.getScenePath());   // reload with the new references
            FileDialogs.message("Make the project self-contained", report.toString(), false);
        } catch (IOException | RuntimeException e) {
            System.err.println("(Project) Migration failed: " + e);
            FileDialogs.message("Make the project self-contained", "Failed: " + e.getMessage(), true);
        }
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

    private boolean wasActive;

    /** History version when the scene was last opened or saved, and the one the title shows. */
    private int savedVersion, titleVersion;

    private void updateTitle() {
        Project project = Project.current();
        String scene = ctx.getScenePath() == null ? "untitled" : Path.of(ctx.getScenePath()).getFileName().toString();
        if (ctx.history().version() != savedVersion) scene += " *";   // unsaved changes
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
