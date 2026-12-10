package redegs.engine.graphics.system.render;

import redegs.Engine;
import redegs.engine.engine.components.Billboard;
import redegs.engine.graphics.Camera;
import redegs.engine.graphics.Model;
import redegs.engine.graphics.lights.PointLightSource;

import java.lang.reflect.InvocationTargetException;
import java.util.ArrayList;
import java.util.List;

/**
 * A list of render passes plus the render targets they draw into.
 *
 * BuildPipeline() runs once and creates the passes; setSize() only recreates the size-dependent
 * targets (it used to rebuild the whole pipeline, adding every pass again on each resize).
 */
public class Pipeline {
    private final RenderContext render_context = new RenderContext();
    private final List<RenderPass> render_passes = new ArrayList<>();
    protected boolean builtPipeline = false;
    protected boolean offscreen = false;

    /** Used until a scene provides a camera. Detached: it never appears in any scene. */
    private Camera fallbackCamera;

    public Pipeline() {
    }

    public void BuildPipeline() {
        if (builtPipeline) return;

        if (render_context.width == null || render_context.height == null) {
            render_context.width = Engine.getScreenWidth();
            render_context.height = Engine.getScreenHeight();
        }

        fallbackCamera = Camera.detached(render_context.width, render_context.height);
        render_context.camera = fallbackCamera;
        render_context.models = new ArrayList<Model>();
        render_context.billboards = new ArrayList<Billboard>();
        render_context.lights = new ArrayList<PointLightSource>();

        createTargets(render_context.width, render_context.height);
        buildPasses();
        builtPipeline = true;
    }

    /** Create the passes (called once). */
    protected void buildPasses() {}

    /** Create size-dependent render targets (called on build and on every resize). */
    protected void createTargets(int width, int height) {}

    /** Free what createTargets made. */
    protected void destroyTargets() {}

    public void Execute() {
        if (!builtPipeline) return;
        for (RenderPass p : render_passes) {
            onPrePass(p.name);
            p.Execute(render_context);
            onPostPass(p.name);
        }
    }

    protected void onPrePass(String render_pass_name) {}
    protected void onPostPass(String render_pass_name) {}

    public <T extends RenderPass> T NewPass(Class<T> pass) {
        try {
            T p = pass.getDeclaredConstructor(RenderContext.class).newInstance(render_context);
            render_passes.add(p);
            return p;
        } catch (InvocationTargetException | NoSuchMethodException | InstantiationException | IllegalAccessException e) {
            throw new RuntimeException("Could not create render pass " + pass.getSimpleName(), e);
        }
    }

    public RenderContext getRenderContext() {
        return render_context;
    }

    public Camera getFallbackCamera() {
        return fallbackCamera;
    }

    public void setCamera(Camera c) {
        render_context.camera = c;
    }

    public void setSize(int width, int height) {
        if (width < 1 || height < 1) return;
        boolean changed = render_context.width == null || render_context.height == null
                || render_context.width != width || render_context.height != height;
        render_context.width = width;
        render_context.height = height;
        if (builtPipeline && changed) {
            destroyTargets();
            createTargets(width, height);
        }
    }

    /** Render into an offscreen output target instead of the window. */
    public void setOffscreen(boolean offscreen) {
        if (this.offscreen == offscreen) return;
        this.offscreen = offscreen;
        if (builtPipeline) {
            destroyTargets();
            createTargets(render_context.width, render_context.height);
        }
    }

    public boolean isOffscreen() {
        return offscreen;
    }
}
