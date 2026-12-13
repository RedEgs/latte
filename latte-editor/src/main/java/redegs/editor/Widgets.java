package redegs.editor;

import imgui.ImGui;
import imgui.flag.ImGuiStyleVar;
import org.joml.Vector3f;
import redegs.engine.engine.system.asset.AssetManager;
import redegs.engine.graphics.Material;
import redegs.engine.graphics.SurfaceShader;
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
            Texture dropped = acceptImageDrop();
            if (dropped != null) selected = dropped;
            ImGui.sameLine();
        }
        if (ImGui.button("Select")) ImGui.openPopup("SelectTexture");
        if (current == null) {
            Texture dropped = acceptImageDrop();
            if (dropped != null) selected = dropped;
        }
        ImGui.setItemTooltip("Pick a loaded texture, or drag an image file here from the Project panel");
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

    /** An image file dropped from the Project panel on the last item, as a texture (or null). */
    private static Texture acceptImageDrop() {
        if (!ImGui.beginDragDropTarget()) return null;
        Texture t = null;
        Object payload = ImGui.getDragDropPayload();
        boolean image = payload instanceof String s && redegs.editor.ProjectFiles.typeOf(java.nio.file.Path.of(s)).equals("texture");
        String path = image ? ImGui.acceptDragDropPayload(redegs.editor.panels.ProjectPanel.FILE_PAYLOAD, String.class) : null;
        if (path != null) {
            try {
                t = new Texture(path);
            } catch (RuntimeException e) {
                System.err.println("(Editor) Could not load " + path + ": " + e.getMessage());
            }
        }
        ImGui.endDragDropTarget();
        return t;
    }

    /** A material file dropped from the Project panel on the last item (or null). */
    public static Material acceptMaterialDrop() {
        if (!ImGui.beginDragDropTarget()) return null;
        Material m = null;
        Object payload = ImGui.getDragDropPayload();
        boolean mat = payload instanceof String s && redegs.engine.graphics.MaterialFiles.isMaterialFile(s);
        String path = mat ? ImGui.acceptDragDropPayload(redegs.editor.panels.ProjectPanel.FILE_PAYLOAD, String.class) : null;
        if (path != null) m = redegs.engine.graphics.MaterialFiles.load(path);
        ImGui.endDragDropTarget();
        return m;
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
        if (m.diffuse != null) return m.diffuse.getId();
        for (Object v : m.getParams().values()) if (v instanceof Texture t) return t.getId();   // custom shaders
        return Texture.defaultTexture().getId();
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
        if (m.getFile() != null) {
            ImGui.sameLine();
            ImGui.textDisabled("(" + java.nio.file.Path.of(m.getFile()).getFileName() + ")");
            ImGui.setItemTooltip("Stored in " + m.getFile() + ": changes are saved to the file and every model using it updates.");
        }
        SurfaceShader picked = shaderPicker("Shader", m.getShader());
        if (picked != null) m.setShader(picked);
        SurfaceShader shader = m.getShader();
        String error = shader.getError();
        if (error != null) ImGui.textColored(1f, 0.42f, 0.42f, 1f, error);

        if (shader.isStandard()) {
            color3("Ambient", m.ambient);

            float[] shininess = {m.shininess};
            if (ImGui.sliderFloat("Shininess", shininess, 0, 256)) m.shininess = shininess[0];

            m.diffuse = textureSlot("Diffuse", m.diffuse);
            m.specular = textureSlot("Specular", m.specular);
            Texture normal = textureSlot("Normal", m.normal);
            // Normal maps hold directions, not colours (linear copy, or converted if it's a greyscale height map).
            m.normal = normal == null ? null : normal.asNormalMap();
            return;
        }
        shaderParams(m, shader);
    }

    /** Widgets for every parameter a (non-standard) shader declares. */
    public static void shaderParams(Material m, SurfaceShader shader) {
        if (shader.getParams().isEmpty()) ImGui.textDisabled("This shader has no parameters.");
        for (SurfaceShader.Param p : shader.getParams()) {
            ImGui.pushID(p.name());
            Object v = m.getParam(p.name());
            String label = p.name();
            switch (p.type()) {
                case FLOAT -> {
                    float[] f = {v instanceof Number n ? n.floatValue() : (Float) p.defaultValue()};
                    boolean changed = p.hasRange() ? ImGui.sliderFloat(label, f, p.min(), p.max()) : ImGui.dragFloat(label, f, 0.01f);
                    if (changed) m.setParam(p.name(), f[0]);
                }
                case INT -> {
                    int[] i = {v instanceof Number n ? n.intValue() : (Integer) p.defaultValue()};
                    boolean changed = p.hasRange() ? ImGui.sliderInt(label, i, (int) p.min(), (int) p.max()) : ImGui.dragInt(label, i);
                    if (changed) m.setParam(p.name(), i[0]);
                }
                case VEC2, VEC3, VEC4, COLOR, COLOR4 -> {
                    float[] def = (float[]) p.defaultValue();
                    float[] f = (v instanceof float[] a && a.length >= def.length ? a : def).clone();
                    boolean changed = switch (p.type()) {
                        case VEC2 -> ImGui.dragFloat2(label, f, 0.01f);
                        case VEC3 -> ImGui.dragFloat3(label, f, 0.01f);
                        case VEC4 -> ImGui.dragFloat4(label, f, 0.01f);
                        case COLOR -> ImGui.colorEdit3(label, f);
                        default -> ImGui.colorEdit4(label, f);
                    };
                    if (changed) m.setParam(p.name(), f);
                }
                case TEXTURE -> {
                    Texture current = v instanceof Texture t ? t : null;
                    Texture chosen = textureSlot(label, current);
                    if (chosen != current) {
                        if (chosen != null && p.normalMap()) chosen = chosen.asNormalMap();
                        else if (chosen != null && p.linear()) chosen = chosen.asLinear();
                        m.setParam(p.name(), chosen);
                    }
                    if (current == null) {
                        ImGui.sameLine();
                        ImGui.textDisabled("default: " + p.defaultValue());
                    }
                }
            }
            if (v != null && p.type() != SurfaceShader.Type.TEXTURE) {
                ImGui.sameLine();
                if (ImGui.smallButton("Reset")) m.setParam(p.name(), null);
            }
            ImGui.popID();
        }
    }

    private static List<String> projectShaders = List.of();
    private static double projectShadersAt = -10;

    /** .lshader files in the project (rescanned every few seconds). */
    public static List<String> projectShaders() {
        double now = ImGui.getTime();
        if (now - projectShadersAt > 3) {
            projectShadersAt = now;
            List<String> out = new ArrayList<>();
            var project = redegs.engine.engine.system.project.Project.current();
            if (project != null) {
                try (var walk = java.nio.file.Files.walk(project.getRoot(), 8)) {
                    walk.filter(f -> SurfaceShader.isShaderFile(f.toString()))
                            .filter(f -> !project.getRoot().relativize(f).toString().startsWith("."))
                            .forEach(f -> out.add(f.toAbsolutePath().normalize().toString()));
                } catch (Exception ignored) {
                }
            }
            out.sort(String::compareToIgnoreCase);
            projectShaders = out;
        }
        return projectShaders;
    }

    /** A drop-down of built-in and project shaders (a .lshader can also be dropped on it). Returns the new pick or null. */
    public static SurfaceShader shaderPicker(String label, SurfaceShader current) {
        SurfaceShader chosen = null;
        if (ImGui.beginCombo(label, current.getName() + (current.isBuiltin() ? " (built-in)" : ""))) {
            for (String path : SurfaceShader.builtinPaths()) {
                SurfaceShader s = SurfaceShader.get(path);
                if (ImGui.selectable(s.getName() + " (built-in)", s == current)) chosen = s;
            }
            List<String> files = projectShaders();
            if (!files.isEmpty()) ImGui.separator();
            var project = redegs.engine.engine.system.project.Project.current();
            for (String path : files) {
                String shown = project != null ? project.getRoot().relativize(java.nio.file.Path.of(path)).toString() : path;
                SurfaceShader s = SurfaceShader.get(path);
                if (ImGui.selectable(shown, s == current)) chosen = s;
            }
            if (files.isEmpty()) ImGui.textDisabled("(Project panel > right-click > New > Shader makes one)");
            ImGui.endCombo();
        }
        if (ImGui.beginDragDropTarget()) {
            Object payload = ImGui.getDragDropPayload();
            if (payload instanceof String sp && SurfaceShader.isShaderFile(sp)) {
                String path = ImGui.acceptDragDropPayload(redegs.editor.panels.ProjectPanel.FILE_PAYLOAD, String.class);
                if (path != null) chosen = SurfaceShader.get(path);
            }
            ImGui.endDragDropTarget();
        }
        ImGui.setItemTooltip("The surface shader. Its parameters are listed below. Drop a .lshader file here to use it.");
        return chosen;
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

    private static final String[] MOBILITY = {"Dynamic", "Static"};

    /**
     * The Static/Dynamic choice for a light. Returns the new value ({@code isStatic} unchanged if not edited).
     * Static lights reuse their shadow map until something it depends on changes.
     */
    public static boolean lightMobility(boolean isStatic) {
        imgui.type.ImInt i = new imgui.type.ImInt(isStatic ? 1 : 0);
        boolean changed = ImGui.combo("Mobility", i, MOBILITY);
        ImGui.setItemTooltip("""
                Static: the shadow map is kept and only redrawn when the light, or something in its range,
                moves or changes. Much cheaper for lights that stay put.
                Dynamic: the shadow map is redrawn every frame.""");
        return changed ? i.get() == 1 : isStatic;
    }
}
