package redegs.editor.inspector;

import imgui.ImGui;
import redegs.editor.EditorContext;
import redegs.editor.FileDialogs;
import redegs.editor.Widgets;
import redegs.engine.engine.components.BoundingBox;
import redegs.engine.engine.system.asset.AssetManager;
import redegs.engine.engine.system.asset.ModelAsset;
import redegs.engine.graphics.Material;
import redegs.engine.graphics.Mesh;
import redegs.engine.graphics.Model;

import java.util.ArrayList;
import java.util.List;

public class ModelInspector extends ComponentInspector<Model> {
    public ModelInspector() {
        super(Model.class);
    }

    @Override
    protected void onSelect(Model m, EditorContext ctx) {
        if (m.isRenderInDebug()) ctx.renderer().selectModel(m); // outline
    }

    @Override
    protected void onDeselect(Model m, EditorContext ctx) {
        if (ctx.renderer().getSelectedModel() == m) ctx.renderer().selectModel(null);
    }

    @Override
    protected void inspect(Model m, EditorContext ctx) {
        ImGui.textWrapped("Mesh: " + m.getDisplayLocation());

        if (ImGui.button("Import model ...")) {
            String path = FileDialogs.openFile("Select model", FileDialogs.assetDirectory("meshes"),
                    new String[]{"*.gltf", "*.glb", "*.obj"}, "Model files (gltf, glb, obj)");
            if (!FileDialogs.cancelled(path)) m.loadAsset(ModelAsset.importFile(path));
        }
        if (m.getPath() != null && !m.getPath().isBlank()) {
            ImGui.sameLine();
            if (ImGui.button("Reload")) m.loadFromFile(m.getPath());
        }

        if (ImGui.treeNode("Model assets")) {
            List<ModelAsset> assets = new ArrayList<>(AssetManager.getAll(ModelAsset.class));
            if (assets.isEmpty()) ImGui.textDisabled("No model assets imported.");
            for (int i = 0; i < assets.size(); i++) {
                ModelAsset asset = assets.get(i);
                ImGui.pushID(i);
                boolean current = asset.getPath().equals(m.getPath());
                if (ImGui.selectable(asset.getName(), current)) m.loadAsset(asset);
                ImGui.setItemTooltip(asset.getPath());
                ImGui.popID();
            }
            ImGui.treePop();
        }

        BoundingBox box = m.computeBoundingBox();
        if (box != null && ImGui.treeNode("Bounding box")) {
            BoundingBoxInspector.draw(box);
            ImGui.treePop();
        }

        if (ImGui.treeNode("Materials")) {
            List<Mesh> meshes = m.getMeshes();
            for (int mi = 0; mi < meshes.size(); mi++) {
                List<Material> materials = meshes.get(mi).getMaterials();
                for (int i = 0; i < materials.size(); i++) {
                    Material material = materials.get(i);
                    if (material == null) continue;
                    ImGui.pushID(mi + "-" + i);
                    if (ImGui.treeNode("Mesh " + mi + " / " + material.getName())) {
                        Material swapped = Widgets.materialThumbnail(material, true);
                        if (swapped != null) {
                            materials.set(i, swapped);
                            material = swapped;
                        }
                        Widgets.materialProperties(material);
                        ImGui.treePop();
                    }
                    ImGui.popID();
                }
            }
            ImGui.treePop();
        }
    }
}
