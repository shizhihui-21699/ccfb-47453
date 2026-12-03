package com.lifting.domain;

import java.util.List;

/**
 * 一次吊装任务的完整结构化输入（技术员口述经本地替身模型解析，或由 JSON 直接给出）。
 */
public record LiftRequest(
        String title,
        String utterance,
        Equipment equipment,
        String targetLabel,
        double targetX,
        double targetY,
        double targetElevationM,
        SiteInfo site,
        PlanMode mode,
        double riggingWeightT,
        double hookWeightT,
        SlingSpec sling,
        List<Stand> stands,
        List<TandemLeg> tandemLegs
) {
    public boolean hasTandem() {
        return tandemLegs != null && tandemLegs.size() >= 2;
    }
}
