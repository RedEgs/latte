package redegs.editor;

import imgui.ImGui;
import imgui.flag.ImGuiStyleVar;
import org.joml.Vector3f;
import redegs.engine.engine.system.asset.AssetManager;
import redegs.engine.graphics.Material;
import redegs.engine.graphics.Texture;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

/** Reusable editor widgets (vectors, colours, texture/material pickers). */
public final class Widgets {
    private Widgets() {}

    private static final float THUMB = 40f;

    public static boolean dragVec3(String label, Vector3f v, float speed) {
        float[] a = {v.x, v.y, v.z};
        if (ImGui.dragFloat3(label, a, speed)) {
            v.set(a[0], a[1], a[2]);
            return true;
        }
        return false;
    }

    public static boolean color3(String label, Vector3f v) {
        float[] a = {v.x, v.y, v.z};
        if (ImGui.colorEdit3(label, a)) {
            v.set(a[0], a[1], a[2]);
            return true;
        }
        return false;
    }

    public static void header(String text) {
        ImGui.spacing();
        ImGui.separatorText(text);
    }

    // ------------------------------------------------------------------
    // Textures
    // ------------------------------------------------------------------

    /** Grid of all texture assets; returns the one clicked this frame, or null. */
    public static Texture texturePickerGrid() {
        return thumbnailGrid(new ArrayList<>(AssetManager.getAll(Texture.class)), Texture::getId, Texture::getDisplayName);
    }

    /** Label + thumbnail + Select/Clear buttons for a texture slot; returns the (possibly new) texture. */
    public static Texture textureSlot(String label, Texture current) {
        Texture selected = current;
        ImGui.pushID(label);
        ImGui.text(label + ": " + (current == null ? "(none)" : current.getDisplayName()));

        if (current != null) {
            ImGui.imageWithBg(current.getId(), THUMB, THUMB);
            ImGui.sameLine();
        }
        if (ImGui.button("Select")) ImGui.openPopup("SelectTexture");
        ImGui.sameLine();
        if (ImGui.button("Clear")) selected = null;

        ImGui.setNextWindowSize(ImGui.getStyle().getItemSpacingX() * 6 + THUMB * 5 + 20, 300);
        if (ImGui.beginPopup("SelectTexture")) {
            ImGui.separatorText("Select texture");
            Texture picked = texturePickerGrid();
            if (picked != null) {
                selected = picked;
                ImGui.closeCurrentPopup();
            }
            ImGui.endPopup();
        }
        ImGui.popID();
        return selected;
    }

    /** Info and sampling controls for a texture asset. */
    public static void textureDetails(Texture texture) {
        ImGui.text("Location: " + texture.getDisplayLocation());
        ImGui.text("ID: " + texture.getId() + "   Size: " + texture.getWidth() + " x " + texture.getHeight());
        if (texture.getTextureType() != null) ImGui.text("Type: " + texture.getTextureType());
        if (texture.getAttachmentType() != null) ImGui.text("Attachment: " + texture.getAttachmentType());
        ImGui.imageWithBg(texture.getId(), 128, 128);

        ImGui.text("Filtering");
        ImGui.sameLine();
        if (ImGui.button("Nearest")) texture.setNearestFiltering();
        ImGui.sameLine();
        if (ImGui.button("Linear")) texture.setLinearFiltering();

        ImGui.text("Wrapping ");
        ImGui.sameLine();
        if (ImGui.button("Repeat")) texture.setRepeatWrapping();
        ImGui.sameLine();
        if (ImGui.button("Clamp")) texture.setClampWrapping();
    }

    // ------------------------------------------------------------------
    // Materials
    // ------------------------------------------------------------------

    private static int previewTexture(Material m) {
        return (m.diffuse != null ? m.diffuse : Texture.defaultTexture()).getId();
    }

    /** Grid of all material assets; returns the one clicked this frame, or null. */
    public static Material materialPickerGrid() {
        return thumbnailGrid(new ArrayList<>(AssetManager.getAll(Material.class)), Widgets::previewTexture, Material::getName);
    }

    /**
     * Thumbnail of a material with a big preview on hover. With {@code allowSwap}, right-clicking it
     * opens a picker; returns the material chosen there (or null).
     */
    public static Material materialThumbnail(Material material, boolean allowSwap) {
        Material ret = null;
        ImGui.pushStyleVar(ImGuiStyleVar.ImageBorderSize, 1.0f);
        ImGui.imageWithBg(previewTexture(material), THUMB, THUMB);
        ImGui.popStyleVar();

        if (ImGui.beginItemTooltip()) {
            ImGui.text(material.getName() + (material.diffuse == null ? " (no diffuse)" : ""));
            ImGui.image(previewTexture(material), 256, 256);
            ImGui.endTooltip();
        }

        if (allowSwap) {
            ImGui.setNextWindowSize(ImGui.getStyle().getItemSpacingX() * 6 + THUMB * 5 + 20, 300);
            if (ImGui.beginPopupContextItem("SwapMaterial")) {
                ImGui.separatorText("Replace with material");
                Material picked = materialPickerGrid();
                if (picked != null) {
                    ret = picked;
                    ImGui.closeCurrentPopup();
                }
                ImGui.endPopup();
            }
            ImGui.setItemTooltip("Right-click to swap material");
        }
        return ret;
    }

    public static void materialProperties(Material m) {
        ImGui.text("Material: " + m.getName());
        color3("Ambient", m.ambient);

        float[] shininess = {m.shininess};
        if (ImGui.sliderFloat("Shininess", shininess, 0, 256)) m.shininess = shininess[0];

        m.diffuse = textureSlot("Diffuse", m.diffuse);
        m.specular = textureSlot("Specular", m.specular);
        Texture normal = textureSlot("Normal", m.normal);
        // Normal maps hold directions, not colours (linear copy, or converted if it's a greyscale height map).
        m.normal = normal == null ? null : normal.asNormalMap();
    }

    // ------------------------------------------------------------------

    private static <T> T thumbnailGrid(List<T> items, Function<T, Integer> textureId, Function<T, String> tooltip) {
        T clicked = null;
        float rightEdge = ImGui.getCursorScreenPosX() + ImGui.getContentRegionAvailX();

        if (items.isEmpty()) ImGui.textDisabled("(none)");

        for (int i = 0; i < items.size(); i++) {
            T item = items.get(i);
            ImGui.pushID(i);
            ImGui.imageWithBg(textureId.apply(item), THUMB, THUMB);
            if (ImGui.isItemClicked()) clicked = item;
            ImGui.setItemTooltip(tooltip.apply(item));

            float next = ImGui.getItemRectMaxX() + ImGui.getStyle().getItemSpacingX() + THUMB;
            if (i + 1 < items.size() && next < rightEdge) ImGui.sameLine();
            ImGui.popID();
        }
        return clicked;
    }
}
