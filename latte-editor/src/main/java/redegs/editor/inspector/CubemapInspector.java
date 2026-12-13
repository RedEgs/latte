package redegs.editor.inspector;

import imgui.ImGui;
import imgui.flag.ImGuiSliderFlags;
import redegs.editor.EditorContext;
import redegs.editor.FileDialogs;
import redegs.engine.graphics.Cubemap;
import redegs.engine.graphics.Texture;

import java.util.List;

public class CubemapInspector extends ComponentInspector<Cubemap> {
    private static final String[] FACES = {"Right", "Left", "Top", "Bottom", "Front", "Back"};

    private String error;

    public CubemapInspector() {
        super(Cubemap.class);
    }

    @Override
    protected void inspect(Cubemap c, EditorContext ctx) {
        if (ImGui.button("Load HDRI ...")) {
            String path = FileDialogs.openFile("Select an HDR panorama", FileDialogs.assetDirectory("skybox"),
                    new String[]{"*.hdr", "*.exr"}, "HDR panoramas (.hdr, .exr)");
            if (!FileDialogs.cancelled(path)) {
                try {
                    c.fromHdri(redegs.editor.ProjectImport.file(path));
                    error = null;
                } catch (RuntimeException e) {
                    error = e.getMessage();
                }
            }
        }
        ImGui.sameLine();
        if (ImGui.button("Load from folder ...")) {
            String path = FileDialogs.selectFolder("Select cubemap folder (right/left/top/bottom/front/back)",
                    FileDialogs.assetDirectory("skybox"));
            if (!FileDialogs.cancelled(path)) c.fromFile(redegs.editor.ProjectImport.folder(path, "skybox"));
        }
        if (error != null) ImGui.textColored(0xFF5555FF, error);

        float[] v = {c.intensity};
        if (ImGui.sliderFloat("Intensity", v, 0.01f, 20f, "%.2f", ImGuiSliderFlags.Logarithmic)) c.intensity = v[0];
        v[0] = c.rotation;
        if (ImGui.sliderFloat("Rotation", v, -180f, 180f, "%.0f deg")) c.rotation = v[0];

        if (c.isHdri()) {
            ImGui.textWrapped("HDRI: " + c.getHdri());
            if (c.getHdriPreview() != 0) {
                float w = ImGui.getContentRegionAvailX();
                ImGui.image(c.getHdriPreview(), w, w * 0.5f);
                ImGui.textDisabled(c.getHdriWidth() + " x " + c.getHdriHeight() + "  ->  6 faces of "
                        + c.getHdriFaceSize() + " px");
            } else {
                ImGui.textColored(0xFF5555FF, "Could not be loaded.");
            }
            return;
        }

        ImGui.textWrapped("Folder: " + (c.getLocation() == null ? "(none)" : c.getLocation()));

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
