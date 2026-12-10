package redegs.editor.inspector;

import imgui.ImGui;
import redegs.editor.EditorContext;
import redegs.editor.Widgets;
import redegs.engine.graphics.LightSource;

public class LightSourceInspector extends ComponentInspector<LightSource> {
    public LightSourceInspector() {
        super(LightSource.class);
    }

    @Override
    protected void inspect(LightSource l, EditorContext ctx) {
        Widgets.color3("Color", l.color);
        float[] intensity = {l.intensity};
        if (ImGui.sliderFloat("Intensity", intensity, 0, 100)) l.intensity = intensity[0];
        TransformInspector.drawOwned(ctx, l.getEntity(), l.getTransform(), l.ownsTransform());
    }
}
