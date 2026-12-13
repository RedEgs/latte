package redegs.engine.graphics.system.render;

import redegs.engine.engine.components.Billboard;
import redegs.engine.graphics.Camera;
import redegs.engine.graphics.Cubemap;
import redegs.engine.graphics.Model;
import redegs.engine.graphics.lights.DirectionalLightSource;
import redegs.engine.graphics.lights.PointLightSource;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;


public class Renderer<T extends Pipeline> {
    protected T pipeline;
    protected boolean debugRendering = false;
    protected int debugLevel = 0;
    /** Camera the scene asked for (its ControllableCamera). */
    protected Camera sceneCamera;
    /** When set (e.g. the editor's camera), rendered from instead of the scene camera. */
    protected Camera cameraOverride;

    public Renderer(Supplier<T> supplier) {
        this.pipeline = supplier.get();
    }
    public void Execute(double delta_time, double elapsed_time) {
        if (!pipeline.builtPipeline) return;
        RenderContext ctx = pipeline.getRenderContext();
        Camera active = getActiveCamera();
        active.setViewportSize(ctx.width, ctx.height); // keep the aspect ratio matching the target
        ctx.camera = active;
        pipeline.getRenderContext().delta_time = delta_time;
        pipeline.getRenderContext().elapsed_time = elapsed_time;
        pipeline.Execute();
    }
    public void BuildPipeline() {
        pipeline.BuildPipeline();
    }


    public <T extends RenderPass> void newPass(Class<T> pass) {
        pipeline.NewPass(pass);
    }

    public void submitModel(Model model) {
        pipeline.getRenderContext().models.add(model);
    }
    public void submitModels(List<Model> models) {
        pipeline.getRenderContext().models.addAll(models);
    }
    public void clearModels() {pipeline.getRenderContext().models.clear(); }
    public List<Model> popModels() {
        List<Model> models = new ArrayList<>( pipeline.getRenderContext().models);
        pipeline.getRenderContext().models.clear();
        return models;
    }
    public List<Model> getModels() {
        return pipeline.getRenderContext().models;
    }

    public void submitBillboard(Billboard Billboard) {
        pipeline.getRenderContext().billboards.add(Billboard);
    }
    public void submitBillboards(List<Billboard> Billboards) {
        pipeline.getRenderContext().billboards.addAll(Billboards);
    }
    public void clearBillboards() {pipeline.getRenderContext().billboards.clear(); }
    public List<Billboard> popBillboards() {
        List<Billboard> Billboards = new ArrayList<>( pipeline.getRenderContext().billboards);
        pipeline.getRenderContext().billboards.clear();
        return Billboards;
    }
    public List<Billboard> getBillboards() {
        return pipeline.getRenderContext().billboards;
    }


    public void submitEditorBillboard(Billboard Billboard) {
        pipeline.getRenderContext().editor_billboards.add(Billboard);
    }
    public void submitEditorBillboards(List<Billboard> Billboards) {
        pipeline.getRenderContext().editor_billboards.addAll(Billboards);
    }
    public void clearEditorBillboards() {pipeline.getRenderContext().editor_billboards.clear(); }
    public List<Billboard> popEditorBillboards() {
        List<Billboard> Billboards = new ArrayList<>( pipeline.getRenderContext().editor_billboards);
        pipeline.getRenderContext().editor_billboards.clear();
        return Billboards;
    }
    public void removeEditorBillboard(Billboard billboard) {
        pipeline.getRenderContext().editor_billboards.remove(billboard);
    }
    public List<Billboard> getEditorBillboards() {
        return pipeline.getRenderContext().editor_billboards;
    }



    public void submitDirectionalLight(DirectionalLightSource light) {
        pipeline.getRenderContext().dir_light = light;
    }
    public void submitLight(PointLightSource light) {
        pipeline.getRenderContext().lights.add(light);
    }
    public void submitLights(List<? extends PointLightSource> lights) {
        pipeline.getRenderContext().lights.addAll(lights);
    }
    public void clearLights() {
        pipeline.getRenderContext().lights.clear();
    }
    public List<PointLightSource> getLights() {
        return pipeline.getRenderContext().lights;
    }

    public void submitSkybox(Cubemap cubemap) {
        pipeline.getRenderContext().skybox = cubemap;
    }
    public void clearSkybox() {
        pipeline.getRenderContext().skybox = null;
    }

    public <T extends Camera> void submitCamera(T camera) {
        this.sceneCamera = camera;
    }

    public void clearSceneCamera() {
        this.sceneCamera = null;
    }

    public void setCameraOverride(Camera camera) {
        this.cameraOverride = camera;
    }

    public Camera getCameraOverride() {
        return cameraOverride;
    }

    /** Override camera, else the scene's camera, else the pipeline's fallback camera. */
    public Camera getActiveCamera() {
        if (cameraOverride != null) return cameraOverride;
        if (sceneCamera != null) return sceneCamera;
        return pipeline.getFallbackCamera();
    }

    public Camera getCamera() {
        return getActiveCamera();
    }

    public void setOffscreen(boolean offscreen) {
        pipeline.setOffscreen(offscreen);
    }

    /** GL texture id of the offscreen image (0 when rendering to the window). */
    public int getOutputTexture() {
        if (pipeline instanceof redegs.engine.graphics.pipelines.DeferredPipeline deferred) {
            return deferred.getOutputTexture();
        }
        return 0;
    }

    public int getWidth() {
        Integer w = pipeline.getRenderContext().width;
        return w == null ? 0 : w;
    }

    public int getHeight() {
        Integer h = pipeline.getRenderContext().height;
        return h == null ? 0 : h;
    }

    /** Per-frame render state and settings (e.g. SSAO options). */
    public RenderContext getRenderContext() {
        return pipeline.getRenderContext();
    }

    public Model getSelectedModel() {
        return pipeline.getRenderContext().selected_model;
    }
    public Camera getSelectedCamera() {
        return pipeline.getRenderContext().selected_camera;
    }

    public void selectModel(Model model) {
        this.pipeline.getRenderContext().selected_model = model;
    }
    public void selectCamera(Camera camera) {
        this.pipeline.getRenderContext().selected_camera = camera;
    }


    public void resize(int width, int height) {
        this.pipeline.setSize(width, height);
    }


    public void setDebugRendering(boolean value) {
        this.debugRendering = value;
        pipeline.getRenderContext().debugRendering = this.debugRendering;
    }

    public boolean getDebugRendering() {
        return this.debugRendering;
    }

    public void toggleDebugRendering() {
        if (!this.debugRendering) {
            this.debugRendering = true;
        } else {
            this.debugRendering = false;
        }

        pipeline.getRenderContext().debugRendering = this.debugRendering;
    }

    public void setDebugLevel(int val) {
        this.debugLevel = val;
    }

    public int getDebugLevel() {
        return this.debugLevel;
    }
}
