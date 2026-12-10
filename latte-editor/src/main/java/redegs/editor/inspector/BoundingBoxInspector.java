package redegs.editor.inspector;

import imgui.ImGui;
import org.joml.Vector3f;
import redegs.editor.EditorContext;
import redegs.engine.engine.components.BoundingBox;

public class BoundingBoxInspector extends ComponentInspector<BoundingBox> {
    public BoundingBoxInspector() {
        super(BoundingBox.class);
    }

    @Override
    protected void inspect(BoundingBox b, EditorContext ctx) {
        draw(b);
    }

    static void draw(BoundingBox b) {
        Vector3f size = b.getSize();
        Vector3f center = b.getCenter();
        ImGui.text(String.format("Min:    (%.2f, %.2f, %.2f)", b.min.x, b.min.y, b.min.z));
        ImGui.text(String.format("Max:    (%.2f, %.2f, %.2f)", b.max.x, b.max.y, b.max.z));
        ImGui.text(String.format("Center: (%.2f, %.2f, %.2f)", center.x, center.y, center.z));
        ImGui.text(String.format("Size:   (%.2f, %.2f, %.2f)", size.x, size.y, size.z));
        ImGui.text(String.format("Radius: %.2f", b.getRadius()));
    }
}
