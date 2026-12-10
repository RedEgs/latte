package redegs.editor.panels;

import imgui.ImGui;
import imgui.ImGuiIO;
import imgui.extension.imguizmo.ImGuizmo;
import imgui.flag.ImGuiMouseButton;
import imgui.flag.ImGuiStyleVar;
import imgui.flag.ImGuiWindowFlags;
import redegs.Engine;
import redegs.editor.EditorContext;
import imgui.extension.imguizmo.flag.Operation;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import redegs.engine.graphics.Model;
import redegs.engine.graphics.Transform;

import static org.lwjgl.glfw.GLFW.*;

/**
 * Shows the renderer's offscreen output and resizes it to fit the panel. While editing, the scene is
 * seen through the {@link redegs.editor.EditorCamera}; while playing, through the game's camera.
 */
public class ViewportPanel {
    private boolean flying = false;
    private boolean hovered = false;
    private boolean focused = false;
    /** Screen rectangle of the scene image (x, y, w, h), in ImGui coordinates. */
    private final float[] imageRect = new float[4];
    /** Mouse is over the gizmo, or it is being dragged (last frame). */
    private boolean gizmoHot = false;

    public void draw(EditorContext ctx, float dt, Runnable toolbar) {
        ImGui.pushStyleVar(ImGuiStyleVar.WindowPadding, 0, 0);
        int flags = ImGuiWindowFlags.NoScrollbar | ImGuiWindowFlags.NoScrollWithMouse;
        // A click on the gizmo must not start moving the window (e.g. when the viewport is undocked).
        if (gizmoHot) flags |= ImGuiWindowFlags.NoMove;
        // Keep the title constant: renaming a docked window makes ImGui reallocate its name, and ImGuizmo finds
        // its window through the draw list's (now stale) pointer to the old name. After Play changed the title,
        // the gizmo could stop seeing the mouse and clicks went through it. The toolbar shows the play state.
        boolean visible = ImGui.begin("Viewport###Viewport", flags);
        ImGui.popStyleVar();
        dockId = ImGui.getWindowDockID();

        if (!visible) {
            ImGui.end();
            stopFlying();
            return;
        }

        // Toolbar row, then the scene image fills the rest.
        ImGui.setCursorPos(ImGui.getCursorPosX() + 6, ImGui.getCursorPosY() + 4);
        toolbar.run();
        ImGui.setCursorPosY(ImGui.getCursorPosY() + 2);

        float w = ImGui.getContentRegionAvailX();
        float h = ImGui.getContentRegionAvailY();
        ImGuiIO io = ImGui.getIO();
        int pw = Math.max(1, (int) (w * io.getDisplayFramebufferScaleX()));
        int ph = Math.max(1, (int) (h * io.getDisplayFramebufferScaleY()));

        // Takes effect next frame (the scene was already rendered this frame).
        if (pw != ctx.renderer().getWidth() || ph != ctx.renderer().getHeight()) {
            ctx.renderer().resize(pw, ph);
        }

        float x = ImGui.getCursorScreenPosX();
        float y = ImGui.getCursorScreenPosY();
        // GL textures start bottom-left; flip V.
        ImGui.image(ctx.renderer().getOutputTexture(), w, h, 0, 1, 1, 0);
        imageRect[0] = x; imageRect[1] = y; imageRect[2] = w; imageRect[3] = h;

        hovered = ImGui.isItemHovered();
        focused = ImGui.isWindowFocused();

        if (!ctx.isPlaying()) {
            ctx.renderer().setCameraOverride(ctx.camera());
            updateFlying(hovered);
            ctx.camera().update(dt, flying, hovered);
            gizmo(ctx, x, y, w, h);

            if (hovered && !flying && ImGui.isMouseClicked(ImGuiMouseButton.Left) && !ImGuizmo.isOver()) {
                // Clicking empty viewport space clears the selection.
                ctx.clearSelection();
            }
        } else {
            ctx.renderer().setCameraOverride(null);
            stopFlying();
        }

        ImGui.end();
    }

    private void updateFlying(boolean hovered) {
        if (!flying && hovered && ImGui.isMouseClicked(ImGuiMouseButton.Right)) {
            flying = true;
            glfwSetInputMode(Engine.getWindow(), GLFW_CURSOR, GLFW_CURSOR_DISABLED);
        } else if (flying && !ImGui.isMouseDown(ImGuiMouseButton.Right)) {
            stopFlying();
        }
    }

    private void stopFlying() {
        if (flying) {
            flying = false;
            glfwSetInputMode(Engine.getWindow(), GLFW_CURSOR, GLFW_CURSOR_NORMAL);
        }
    }

    private void gizmo(EditorContext ctx, float x, float y, float w, float h) {
        gizmoHot = false;
        int entity = ctx.getSelectedEntity();
        Transform t = ctx.transformOf(entity);
        if (t == null) return;

        Model model = ctx.esm().getComponent(entity, Model.class);
        Vector3f offset = model != null ? model.getOriginOffset() : new Vector3f();

        // Same matrix the renderer uses: parent world * T(position) * R(rotation XYZ, degrees) * S(scale) * T(offset).
        // The gizmo works in world space; its result is taken back into the parent's space below,
        // so `before`/`after` and the write-back are all local.
        Matrix4f parentWorld = t.getParentWorldMatrix();
        Matrix4f before = new Matrix4f().translate(t.position)
                .rotateXYZ((float) Math.toRadians(t.rotation.x), (float) Math.toRadians(t.rotation.y), (float) Math.toRadians(t.rotation.z))
                .scale(t.scale)
                .translate(offset);

        float[] view = new float[16];
        float[] proj = new float[16];
        float[] matrix = new float[16];
        ctx.camera().getView().get(view);
        ctx.camera().getProjection().get(proj);
        new Matrix4f(parentWorld).mul(before).get(matrix);

        ImGuizmo.setOrthographic(false);
        ImGuizmo.setDrawList();
        ImGuizmo.setRect(x, y, w, h);
        ImGuizmo.manipulate(view, proj, ctx.getGizmoOperation(), ctx.getGizmoMode(), matrix);
        gizmoHot = ImGuizmo.isOver() || ImGuizmo.isUsing();

        if (!ImGuizmo.isUsing()) return;

        // Decompose with JOML: ImGuizmo's decomposeMatrixToComponents uses a different Euler order
        // than Transform (rotateXYZ), which rewrote the rotation of multi-axis-rotated objects every frame.
        // Only the part the current tool edits is written back, so the rest never drifts.
        Matrix4f after = new Matrix4f(parentWorld).invert().mul(new Matrix4f().set(matrix));
        Vector3f pivotBefore = before.getTranslation(new Vector3f());
        Vector3f pivotAfter = after.getTranslation(new Vector3f());

        int op = ctx.getGizmoOperation();
        if (op == Operation.TRANSLATE) {
            t.position.add(pivotAfter.sub(pivotBefore));
        } else {
            if (op == Operation.ROTATE) {
                // Matrix (not quaternion) extraction: Quaternionf.getEulerAnglesXYZ in JOML 1.10.9 doesn't invert rotateXYZ.
                Vector3f euler = after.normalize3x3(new Matrix4f()).getEulerAnglesXYZ(new Vector3f());
                t.rotation.set((float) Math.toDegrees(euler.x), (float) Math.toDegrees(euler.y), (float) Math.toDegrees(euler.z));
            } else if (op == Operation.SCALE) {
                after.getScale(t.scale);
            }
            // Keep the gizmo pivot in place when the model has an origin offset.
            if (offset.lengthSquared() > 0) {
                Matrix4f rs = new Matrix4f()
                        .rotateXYZ((float) Math.toRadians(t.rotation.x), (float) Math.toRadians(t.rotation.y), (float) Math.toRadians(t.rotation.z))
                        .scale(t.scale);
                t.position.set(pivotAfter).sub(rs.transformPosition(new Vector3f(offset)));
            }
        }

        t.updateModelMatrix();
        if (model != null) model.updateModelMatrix();
    }

    public float[] getImageRect() {
        return imageRect;
    }

    public boolean isHovered() {
        return hovered;
    }

    public boolean isFocused() {
        return focused;
    }

    private int dockId;

    /** Dock node the viewport is in (script editor tabs open next to it), or 0. */
    public int getDockId() {
        return dockId;
    }

    public boolean isFlying() {
        return flying;
    }
}
