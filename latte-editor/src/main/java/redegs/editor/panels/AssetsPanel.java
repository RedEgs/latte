package redegs.editor.panels;

import imgui.ImGui;
import org.joml.Vector3f;
import redegs.editor.EditorContext;
import redegs.editor.FileDialogs;
import redegs.editor.Widgets;
import redegs.engine.engine.system.asset.AssetManager;
import redegs.engine.engine.system.asset.ModelAsset;
import redegs.engine.graphics.Material;
import redegs.engine.graphics.Model;
import redegs.engine.graphics.Texture;

import java.util.ArrayList;
import java.util.List;

/** Shared assets (models, materials, textures) of the open scene. */
public class AssetsPanel {
    private Material selectedMaterial;
    private Texture selectedTexture;
    private int dockId;

    /** Dock node the Assets window is in (new bottom panels join it). */
    public int getDockId() {
        return dockId;
    }

    public void draw(EditorContext ctx) {
        boolean open = ImGui.begin("Assets");
        dockId = ImGui.getWindowDockID();
        if (!open) {
            ImGui.end();
            return;
        }

        if (ImGui.beginTabBar("AssetTabs")) {
            if (ImGui.beginTabItem("Models")) {
                models(ctx);
                ImGui.endTabItem();
            }
            if (ImGui.beginTabItem("Materials")) {
                materials();
                ImGui.endTabItem();
            }
            if (ImGui.beginTabItem("Textures")) {
                textures();
                ImGui.endTabItem();
            }
            ImGui.endTabBar();
        }

        ImGui.end();
    }

    private void models(EditorContext ctx) {
        if (ImGui.button("Import model ...")) {
            String path = FileDialogs.openFile("Select model", FileDialogs.assetDirectory("meshes"),
                    new String[]{"*.gltf", "*.glb", "*.obj"}, "Model files (gltf, glb, obj)");
            if (!FileDialogs.cancelled(path)) ModelAsset.importFile(redegs.editor.ProjectImport.file(path));
        }

        int entity = ctx.getSelectedEntity();
        boolean canAssign = entity != -1 && ctx.esm().hasComponent(entity, Model.class);
        ImGui.textDisabled(canAssign ? "Click a model to use it on the selected entity." : "Select an entity with a Model to assign.");

        List<ModelAsset> assets = new ArrayList<>(AssetManager.getAll(ModelAsset.class));
        if (assets.isEmpty()) ImGui.textDisabled("No model assets imported.");
        for (int i = 0; i < assets.size(); i++) {
            ModelAsset asset = assets.get(i);
            ImGui.pushID(i);
            if (ImGui.selectable(asset.getName()) && canAssign) {
                ctx.esm().getComponent(entity, Model.class).loadAsset(asset);
            }
            ImGui.setItemTooltip(asset.getPath());
            ImGui.popID();
        }
    }

    private void materials() {
        if (ImGui.button("New material")) {
            selectedMaterial = new Material(nextMaterialName(), new Vector3f(1, 1, 1), null, null, null, 32.0f);
        }

        Material picked = Widgets.materialPickerGrid();
        if (picked != null) selectedMaterial = picked;

        if (selectedMaterial != null) {
            ImGui.separator();
            Widgets.materialProperties(selectedMaterial);
        }
    }

    private void textures() {
        if (ImGui.button("Import texture ...")) {
            String path = FileDialogs.openFile("Select texture", FileDialogs.assetDirectory("textures"),
                    new String[]{"*.png", "*.jpg", "*.jpeg", "*.bmp"}, "Texture files");
            if (!FileDialogs.cancelled(path)) selectedTexture = new Texture(redegs.editor.ProjectImport.file(path));
        }
        ImGui.sameLine();
        if (ImGui.button("Black")) selectedTexture = Texture.black();
        ImGui.sameLine();
        if (ImGui.button("Empty")) selectedTexture = Texture.empty();

        Texture picked = Widgets.texturePickerGrid();
        if (picked != null) selectedTexture = picked;

        if (selectedTexture != null) {
            ImGui.separator();
            Widgets.textureDetails(selectedTexture);
        }
    }

    private static String nextMaterialName() {
        int index = AssetManager.getAll(Material.class).size() + 1;
        String name = "Material " + index;
        while (AssetManager.get(Material.class, name) != null) {
            name = "Material " + (++index);
        }
        return name;
    }
}
