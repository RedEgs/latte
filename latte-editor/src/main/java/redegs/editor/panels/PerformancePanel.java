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
        ImGui.end();
    }
}
