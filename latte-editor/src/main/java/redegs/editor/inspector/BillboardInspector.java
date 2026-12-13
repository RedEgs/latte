package redegs.editor.inspector;

import imgui.ImGui;
import redegs.editor.EditorContext;
import redegs.editor.FileDialogs;
import redegs.editor.Widgets;
import redegs.engine.engine.components.Billboard;
import redegs.engine.graphics.Texture;

import java.util.ArrayList;

public class BillboardInspector extends ComponentInspector<Billboard> {

    public BillboardInspector() {
        super(Billboard.class);
    }

    @Override
    protected void inspect(Billboard b, EditorContext ctx) {
        if (ImGui.checkbox("Always on top", b.getOntop())) b.setOntop(!b.getOntop());
        if (ImGui.checkbox("Lock Y axis", b.getYLock())) b.setYLock(!b.getYLock());

        float[] size = {b.getSize()};
        if (ImGui.dragFloat("Size", size, 0.01f, 0.01f, 100f)) b.setSize(size[0]);

        Texture picked = Widgets.textureSlot("Texture", b.getTexture());
        if (picked != b.getTexture() && picked != null) b.setTexture(picked);

        if (ImGui.button("Load image ...")) {
            String path = FileDialogs.openFile("Select image file...", FileDialogs.assetDirectory("textures"),
                    new String[]{"*.png", "*.jpg", "*.jpeg"}, "Image files");
            if (!FileDialogs.cancelled(path)) b.setTexture(new Texture(redegs.editor.ProjectImport.file(path)));
        }

        if (b.getTexture() != null && ImGui.treeNode("Texture details")) {
            Widgets.textureDetails(b.getTexture());
            ImGui.treePop();
        }
    }
}
