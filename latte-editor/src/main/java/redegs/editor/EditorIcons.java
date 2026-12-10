package redegs.editor;

import redegs.editor.inspector.CameraInspector;
import redegs.engine.engine.components.Billboard;
import redegs.engine.engine.system.EntitySceneManager;
import redegs.engine.graphics.Texture;
import redegs.engine.graphics.lights.PointLightSource;

import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Viewport icons that are always shown while editing: one per point light in the current scene.
 * The icons are editor-only billboards (no entity), kept in step with the scene every frame, so
 * lights that are added, deleted, moved or rebuilt (Stop restores the scene) are picked up.
 */
final class EditorIcons {
    private final Map<PointLightSource, Billboard> lightIcons = new IdentityHashMap<>();
    private Texture lightTexture;

    void update(EditorContext ctx) {
        List<Billboard> drawList = ctx.renderer().getEditorBillboards();
        EntitySceneManager esm = ctx.esm();
        Set<PointLightSource> present = Collections.newSetFromMap(new IdentityHashMap<>());

        for (PointLightSource light : esm.getAll(PointLightSource.class)) {   // area lights too
            if (!esm.isAlive(light.getEntity())) continue;
            present.add(light);
            Billboard icon = lightIcons.computeIfAbsent(light, l -> {
                Billboard b = Billboard.editorIcon(lightTexture());
                drawList.add(b);
                return b;
            });
            icon.setPosition(light.getTransform().getWorldPosition());
        }

        // Lights that are gone (deleted, or replaced when a scene is loaded or restored).
        lightIcons.entrySet().removeIf(entry -> {
            if (present.contains(entry.getKey())) return false;
            drawList.remove(entry.getValue());
            entry.getValue().destroyMesh();
            return true;
        });
    }

    private Texture lightTexture() {
        if (lightTexture == null) lightTexture = new Texture(CameraInspector.iconPath("point-light.png"));
        return lightTexture;
    }
}
