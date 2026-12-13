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
            if (!FileDialogs.cancelled(path)) m.loadAsset(ModelAsset.importFile(redegs.editor.ProjectImport.file(path)));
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
                    boolean open = ImGui.treeNode("Mesh " + mi + " / " + material.getName()
                            + (material.getFile() != null ? "  [" + java.nio.file.Path.of(material.getFile()).getFileName() + "]" : "") + "###slot");
                    Material droppedOnNode = Widgets.acceptMaterialDrop();
                    if (droppedOnNode != null) materials.set(i, droppedOnNode);
                    if (open) {
                        Material swapped = Widgets.materialThumbnail(material, true);
                        Material dropped = Widgets.acceptMaterialDrop();
                        if (dropped != null) swapped = dropped;
                        if (swapped != null) {
                            materials.set(i, swapped);
                            material = swapped;
                        }
                        ImGui.sameLine();
                        if (material.getFile() == null) {
                            if (ImGui.smallButton("Save as material file")) saveMaterialFile(m, material);
                            ImGui.setItemTooltip("Writes this material to a .mat file next to the model and uses the file from now on,\nso it can be edited from the Project panel and shared with other models.");
                        } else if (ImGui.smallButton("Unlink file")) {
                            Material copy = redegs.engine.graphics.Material.fromJson(material.saveData(), m.getEntity(), material.getName());
                            materials.set(i, copy);
                            material = copy;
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

    private static void saveMaterialFile(Model model, Material material) {
        String path = model.getPath();
        java.nio.file.Path dir = path != null ? java.nio.file.Path.of(path).getParent().resolve("materials")
                : redegs.engine.engine.system.project.Project.current() != null
                        ? redegs.engine.engine.system.project.Project.current().getRoot().resolve("assets/materials")
                        : java.nio.file.Path.of("materials");
        try {
            java.nio.file.Path file = redegs.editor.ProjectFiles.extractMaterial(material, dir);
            System.out.println("(Editor) Saved material " + material.getName() + " to " + file);
        } catch (java.io.IOException e) {
            System.err.println("(Editor) Could not save the material: " + e.getMessage());
        }
    }
}
