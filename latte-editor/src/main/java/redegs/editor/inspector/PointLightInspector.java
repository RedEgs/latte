package redegs.editor.inspector;

import imgui.ImGui;
import redegs.editor.EditorContext;
import redegs.engine.graphics.lights.PointLightSource;

public class PointLightInspector extends ComponentInspector<PointLightSource> {
    private final LightSourceInspector light = new LightSourceInspector();

    public PointLightInspector() {
        super(PointLightSource.class);
    }

    @Override
    protected void inspect(PointLightSource l, EditorContext ctx) {
        float[] radius = {l.radius};
        if (ImGui.sliderFloat("Radius", radius, 0, 100)) l.radius = radius[0];
        if (ImGui.checkbox("Cast shadows", l.castShadows)) l.castShadows = !l.castShadows;
        if (ImGui.isItemHovered()) {
            ImGui.setTooltip("Only the " + redegs.engine.graphics.buffers.PointShadowMaps.MAX_SHADOWS
                    + " shadow-casting lights nearest the camera get a shadow map each frame.");
        }
        l.isStatic = redegs.editor.Widgets.lightMobility(l.isStatic);
        light.inspect(l, ctx);
    }
}
