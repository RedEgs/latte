package redegs.editor.panels;

import imgui.ImGui;
import redegs.engine.engine.system.PerformanceMetricManager;

public class PerformancePanel {
    private int dockId;

    /** Dock node the panel is in (the bottom area of the default layout), or 0. */
    public int getDockId() {
        return dockId;
    }

    public void draw() {
        boolean open = ImGui.begin("Performance");
        dockId = ImGui.getWindowDockID();
        if (!open) {
            ImGui.end();
            return;
        }
        PerformanceMetricManager pm = PerformanceMetricManager.getInstance();
        ImGui.text(String.format("FPS: %d   (%.2f ms)", pm.getFps(), pm.getLastFrametime()));
        ImGui.plotLines("##frametime", pm.getFrametimeHistory(), PerformanceMetricManager.FRAMETIME_HISTORY_SIZE,
                pm.getFrametimeOffset(), "frame ms", 0f, 33.3f, ImGui.getContentRegionAvailX(), 60f);

        var rc = redegs.Engine.getRenderer().getRenderContext();
        ImGui.text(String.format("Meshes drawn%s:", rc.frustumCulling ? "" : " (culling off)"));
        ImGui.text(String.format("  Camera      %5d / %d", rc.geometryDrawn, rc.geometryTotal));
        ImGui.text(rc.sunShadowCached ? "  Sun shadow  reused (static)"
                : String.format("  Sun shadow  %5d / %d", rc.sunShadowDrawn, rc.sunShadowTotal));
        ImGui.text(String.format("  Point shadows %3d / %d  (all cube faces)%s", rc.pointShadowDrawn, rc.pointShadowTotal,
                rc.pointShadowCached > 0 ? ", " + rc.pointShadowCached + " reused (static)" : ""));
        ImGui.end();
    }
}
