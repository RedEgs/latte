package redegs.editor.panels;

import imgui.ImGui;
import imgui.ImGuiIO;
import imgui.extension.imguizmo.ImGuizmo;
import imgui.flag.ImGuiMouseButton;
import imgui.flag.ImGuiStyleVar;
import imgui.flag.ImGuiWindowFlags;
import redegs.Engine;
import redegs.editor.EditorContext;
import redegs.editor.ViewportPicker;
import java.util.List;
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
        // The game's mouse coordinates are relative to this image (in its pixels).
        redegs.engine.engine.system.Input.setViewport(x, y, w, h, ctx.renderer().getWidth(), ctx.renderer().getHeight());

        hovered = ImGui.isItemHovered();
        focused = ImGui.isWindowFocused();

        if (!ctx.isPlaying()) {
            ctx.renderer().setCameraOverride(ctx.camera());
            updateFlying(hovered);
            ctx.camera().update(dt, flying, hovered);
            gizmo(ctx, x, y, w, h);

            leftMouse(ctx);
            acceptDrops(ctx);
            contextMenu.draw(ctx, this);
        } else {
            ctx.renderer().setCameraOverride(null);
            stopFlying();
        }

        ImGui.end();
    }

    // Right button: a quick click opens the context menu, holding/dragging (or WASD while held) flies.
    private boolean rightPending = false;
    private double rightPressTime;
    private float rightPressX, rightPressY;
    private static final float FLY_DRAG_PX = 4f;
    private static final double FLY_HOLD_SECONDS = 0.35;

    private void updateFlying(boolean hovered) {
        if (!flying && !rightPending && hovered && ImGui.isMouseClicked(ImGuiMouseButton.Right)) {
            rightPending = true;
            rightPressTime = ImGui.getTime();
            rightPressX = ImGui.getMousePosX();
            rightPressY = ImGui.getMousePosY();
        }
        if (rightPending) {
            if (!ImGui.isMouseDown(ImGuiMouseButton.Right)) {
                rightPending = false;   // released without flying: a click
                contextMenu.open(rightPressX, rightPressY);
            } else if (ImGui.isMouseDragging(ImGuiMouseButton.Right, FLY_DRAG_PX)
                    || ImGui.getTime() - rightPressTime > FLY_HOLD_SECONDS || movementKeyDown()) {
                rightPending = false;
                flying = true;
                glfwSetInputMode(Engine.getWindow(), GLFW_CURSOR, GLFW_CURSOR_DISABLED);
            }
        } else if (flying && !ImGui.isMouseDown(ImGuiMouseButton.Right)) {
            stopFlying();
        }
    }

    private static boolean movementKeyDown() {
        for (int k : new int[]{imgui.flag.ImGuiKey.W, imgui.flag.ImGuiKey.A, imgui.flag.ImGuiKey.S,
                imgui.flag.ImGuiKey.D, imgui.flag.ImGuiKey.Q, imgui.flag.ImGuiKey.E}) {
            if (ImGui.isKeyDown(k)) return true;
        }
        return false;
    }

    // ------------------------------------------------------------------
    // Picking
    // ------------------------------------------------------------------

    private final ViewportContextMenu contextMenu = new ViewportContextMenu();
    private float lastClickX = Float.NaN, lastClickY;

    /**
     * Selects what is under the cursor (nearest first). Clicking the same spot again steps to the next
     * thing behind it, so overlapping objects can all be reached. Empty space clears the selection.
     */
    private void clickSelect(EditorContext ctx, float mx, float my, boolean add) {
        List<ViewportPicker.Hit> hits = ViewportPicker.pickAll(ctx, mx, my, imageRect);
        boolean sameSpot = Math.abs(mx - lastClickX) < 3f && Math.abs(my - lastClickY) < 3f;
        lastClickX = mx;
        lastClickY = my;
        if (hits.isEmpty()) {
            if (!add) ctx.clearSelection();
            return;
        }
        int pick = hits.get(0).entity();
        if (add) {
            ctx.toggleSelect(pick);   // Ctrl/Shift+click: add or remove what is under the cursor
            return;
        }
        if (sameSpot) {
            int current = ctx.getSelectedEntity();
            for (int i = 0; i < hits.size(); i++) {
                if (hits.get(i).entity() == current) {
                    pick = hits.get((i + 1) % hits.size()).entity();
                    break;
                }
            }
        }
        ctx.select(pick);
    }

    // Left button: click to pick (Ctrl/Shift: add or remove), drag on the scene for a selection box.
    private boolean leftPending, boxing;
    private float leftX, leftY;

    private void leftMouse(EditorContext ctx) {
        if (hovered && !flying && ImGui.isMouseClicked(ImGuiMouseButton.Left) && !ImGuizmo.isOver() && !ImGuizmo.isUsing()) {
            leftPending = true;
            leftX = ImGui.getMousePosX();
            leftY = ImGui.getMousePosY();
        }
        if (!leftPending) return;
        float mx = ImGui.getMousePosX(), my = ImGui.getMousePosY();
        if (ImGui.isMouseDown(ImGuiMouseButton.Left)) {
            if (!boxing && (Math.abs(mx - leftX) > 4 || Math.abs(my - leftY) > 4)) boxing = true;
            if (boxing) {
                var dl = ImGui.getWindowDrawList();
                float x0 = Math.min(leftX, mx), y0 = Math.min(leftY, my), x1 = Math.max(leftX, mx), y1 = Math.max(leftY, my);
                dl.addRectFilled(x0, y0, x1, y1, ImGui.colorConvertFloat4ToU32(0.35f, 0.6f, 1f, 0.15f));
                dl.addRect(x0, y0, x1, y1, ImGui.colorConvertFloat4ToU32(0.45f, 0.7f, 1f, 0.9f));
            }
            return;
        }
        // Released.
        leftPending = false;
        boolean add = ImGui.getIO().getKeyCtrl() || ImGui.getIO().getKeyShift();
        if (boxing) {
            boxing = false;
            List<Integer> inside = ViewportPicker.inRectangle(ctx, leftX, leftY, mx, my, imageRect);
            if (add) ctx.addToSelection(inside);
            else ctx.setSelection(inside);
        } else {
            clickSelect(ctx, leftX, leftY, add);
        }
    }

    /** Files dragged in from the Project panel: models become new entities where they land. */
    private void acceptDrops(EditorContext ctx) {
        if (!ImGui.beginDragDropTarget()) return;
        String path = ImGui.acceptDragDropPayload(ProjectPanel.FILE_PAYLOAD, String.class);
        if (path != null) {
            String type = redegs.engine.engine.system.project.AssetDatabase.typeOf(java.nio.file.Path.of(path));
            if (type.equals("model")) contextMenu.dropModel(ctx, this, path, ImGui.getMousePosX(), ImGui.getMousePosY());
            else if (type.equals("scene")) ctx.requestOpenScene(path);
            else System.out.println("(Viewport) Drop a model or a scene here; " + java.nio.file.Path.of(path).getFileName() + " is a " + type + ".");
        }
        ImGui.endDragDropTarget();
    }

    private void stopFlying() {
        rightPending = false;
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
        Matrix4f worldBefore = new Matrix4f(parentWorld).mul(before);
        Matrix4f worldAfter = new Matrix4f().set(matrix);
        Vector3f scaleBefore = new Vector3f(t.scale);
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
        moveOthers(ctx, entity, op, worldBefore, worldAfter, scaleBefore, t.scale);
    }

    /**
     * With several entities selected the gizmo sits on the primary one; the others follow: moved by the
     * same amount, turned around the gizmo, or scaled by the same factor (each about its own origin).
     * Children of selected entities move with their parent anyway, so they're skipped.
     */
    private static void moveOthers(EditorContext ctx, int primary, int op, Matrix4f w0, Matrix4f w1,
                                   Vector3f scaleBefore, Vector3f scaleAfter) {
        List<Integer> roots = ctx.selectionRoots();
        if (roots.size() < 2) return;
        Matrix4f delta = new Matrix4f(w1).mul(new Matrix4f(w0).invert());
        for (int e : roots) {
            if (e == primary) continue;
            Transform o = ctx.transformOf(e);
            if (o == null) continue;
            Matrix4f parentWorld = o.getParentWorldMatrix();
            Matrix4f parentInv = new Matrix4f(parentWorld).invert();
            if (op == Operation.TRANSLATE) {
                Vector3f d = w1.getTranslation(new Vector3f()).sub(w0.getTranslation(new Vector3f()));
                parentInv.transformDirection(d);
                o.position.add(d);
            } else if (op == Operation.ROTATE) {
                Matrix4f world = new Matrix4f(parentWorld).mul(o.getLocalMatrix(new Matrix4f()));
                Matrix4f local = new Matrix4f(parentInv).mul(new Matrix4f(delta).mul(world));
                local.getTranslation(o.position);
                Vector3f euler = local.normalize3x3(new Matrix4f()).getEulerAnglesXYZ(new Vector3f());
                o.rotation.set((float) Math.toDegrees(euler.x), (float) Math.toDegrees(euler.y), (float) Math.toDegrees(euler.z));
            } else if (op == Operation.SCALE) {
                o.scale.set(
                        o.scale.x * ratio(scaleAfter.x, scaleBefore.x),
                        o.scale.y * ratio(scaleAfter.y, scaleBefore.y),
                        o.scale.z * ratio(scaleAfter.z, scaleBefore.z));
            }
            o.updateModelMatrix();
            Model m = ctx.esm().getComponent(e, Model.class);
            if (m != null) m.updateModelMatrix();
        }
    }

    private static float ratio(float after, float before) {
        return Math.abs(before) < 1e-6f ? 1f : after / before;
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
