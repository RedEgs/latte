package redegs.editor.inspector;

import imgui.ImGui;
import redegs.editor.EditorContext;
import redegs.editor.FileDialogs;
import redegs.engine.graphics.Cubemap;
import redegs.engine.graphics.Texture;

import java.util.List;

public class CubemapInspector extends ComponentInspector<Cubemap> {
    private static final String[] FACES = {"Right", "Left", "Top", "Bottom", "Front", "Back"};

    public CubemapInspector() {
        super(Cubemap.class);
    }

    @Override
    protected void inspect(Cubemap c, EditorContext ctx) {
        ImGui.textWrapped("Folder: " + (c.getLocation() == null ? "(none)" : c.getLocation()));
        if (ImGui.button("Load from folder ...")) {
            String path = FileDialogs.selectFolder("Select cubemap folder (right/left/top/bottom/front/back)",
                    FileDialogs.assetDirectory("skybox"));
            if (!FileDialogs.cancelled(path)) c.fromFile(path);
        }

        List<Texture> textures = c.getTextures();
        if (textures == null) return;
        for (int i = 0; i < textures.size(); i++) {
            Texture t = textures.get(i);
            if (t == null) continue;
            if (i % 3 != 0) ImGui.sameLine();
            ImGui.beginGroup();
            ImGui.imageWithBg(t.getId(), 64, 64);
            ImGui.textDisabled(i < FACES.length ? FACES[i] : "Face " + i);
            ImGui.endGroup();
        }
    }
}
