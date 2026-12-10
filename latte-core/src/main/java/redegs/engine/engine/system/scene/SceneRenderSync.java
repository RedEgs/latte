package redegs.engine.engine.system.scene;

import redegs.engine.engine.components.Billboard;
import redegs.engine.engine.components.ControllableCamera;
import redegs.engine.graphics.Cubemap;
import redegs.engine.graphics.Model;
import redegs.engine.graphics.lights.DirectionalLightSource;
import redegs.engine.graphics.lights.PointLightSource;
import redegs.engine.graphics.system.render.Renderer;

public final class SceneRenderSync {
    private final Renderer renderer;

    public SceneRenderSync(Renderer renderer) { this.renderer = renderer; }

    /** Drops components of entities that are switched off (or under a switched-off parent). */
    private static <T extends redegs.engine.engine.system.component.Component> java.util.List<T> active(Scene scene, java.util.List<T> list) {
        list.removeIf(c -> !scene.isActiveInHierarchy(c.getEntity()));
        return list;
    }

    public void sync(Scene scene) {
        renderer.clearModels();
        renderer.clearLights();
        renderer.clearBillboards();


        var skybox = active(scene, scene.getStore(Cubemap.class).toList());
        // Clear them when there are none: otherwise a deleted / switched-off one keeps rendering.
        if (!skybox.isEmpty()) renderer.submitSkybox(skybox.get(0));
        else renderer.clearSkybox();

        var sun = active(scene, scene.getStore(DirectionalLightSource.class).toList());
        if (!sun.isEmpty()) renderer.submitDirectionalLight(sun.get(0));
        else renderer.submitDirectionalLight(null);

        // getAll includes subclasses, so area lights come with the point lights.
        renderer.submitLights(active(scene, scene.getAll(PointLightSource.class)));
        renderer.submitModels(active(scene, scene.getStore(Model.class).toList()));
        renderer.submitBillboards(active(scene, scene.getStore(Billboard.class).toList()));


        var cameras = active(scene, scene.getStore(ControllableCamera.class).toList());
        if (!cameras.isEmpty()) {
            ControllableCamera camera = cameras.getFirst();
            renderer.submitCamera(camera);
            scene.camera = camera;
        } else {
            renderer.clearSceneCamera();
            scene.camera = null;
        }

    }
}