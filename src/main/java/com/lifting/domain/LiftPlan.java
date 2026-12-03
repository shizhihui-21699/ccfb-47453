package com.lifting.domain;

import java.util.ArrayList;
import java.util.List;

/** 吊装方案聚合根：需求 + 推荐结果 + 审批状态与事件 + 报告路径。 */
public class LiftPlan {

    public String id;
    public String title;
    public String scenarioId;
    public String createdAt;
    public String updatedAt;
    public String reportFile;

    public LiftRequest request;
    public Recommendation recommendation;

    public PlanStatus status = PlanStatus.DRAFT;
    public List<ApprovalEvent> events = new ArrayList<>();

    public LiftPlan() {
    }

    public LiftPlan(String id, String title, String scenarioId, String createdAt, LiftRequest request,
                    Recommendation recommendation) {
        this.id = id;
        this.title = title;
        this.scenarioId = scenarioId;
        this.createdAt = createdAt;
        this.updatedAt = createdAt;
        this.request = request;
        this.recommendation = recommendation;
    }

    public void addEvent(ApprovalEvent event) {
        events.add(event);
        this.updatedAt = event.at();
    }
}
