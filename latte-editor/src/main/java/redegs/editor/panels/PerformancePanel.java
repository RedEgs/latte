package redegs.editor.panels;

import imgui.ImGui;
import redegs.engine.engine.system.PerformanceMetricManager;

public class PerformancePanel {
    public void draw() {
        if (!ImGui.begin("Performance")) {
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
        ImGui.text(String.format("  Sun shadow  %5d / %d", rc.sunShadowDrawn, rc.sunShadowTotal));
        ImGui.text(String.format("  Point shadows %3d / %d  (all cube faces)", rc.pointShadowDrawn, rc.pointShadowTotal));
        ImGui.end();
    }
}
