package redegs.editor.inspector;

import imgui.ImGui;
import redegs.editor.EditorContext;
import redegs.editor.Widgets;
import redegs.engine.graphics.lights.DirectionalLightSource;

public class DirectionalLightInspector extends ComponentInspector<DirectionalLightSource> {
    public DirectionalLightInspector() {
        super(DirectionalLightSource.class);
    }

    @Override
    protected void inspect(DirectionalLightSource l, EditorContext ctx) {
        // The direction comes from the transform's rotation.
        l.updateDirectionFromRotation();
        ImGui.text(String.format("Direction: (%.2f, %.2f, %.2f)", l.direction.x, l.direction.y, l.direction.z));
        Widgets.color3("Ambient", l.ambient);
        Widgets.color3("Diffuse", l.diffuse);
        Widgets.color3("Specular", l.specular);
        TransformInspector.drawOwned(ctx, l.getEntity(), l.getTransform(), l.ownsTransform());
    }
}
