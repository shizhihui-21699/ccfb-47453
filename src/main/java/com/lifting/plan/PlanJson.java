package com.lifting.plan;

import com.lifting.domain.ApprovalEvent;
import com.lifting.domain.DomainMaps;
import com.lifting.domain.LiftPlan;
import com.lifting.domain.PlanStatus;
import com.lifting.json.Json;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** LiftPlan 与 JSON 之间的序列化（方案文件即审计凭证，含完整推荐结果与轨迹外的审批事件）。 */
public final class PlanJson {

    private PlanJson() {
    }

    public static String toJson(LiftPlan plan) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", plan.id);
        m.put("title", plan.title);
        m.put("scenarioId", plan.scenarioId);
        m.put("createdAt", plan.createdAt);
        m.put("updatedAt", plan.updatedAt);
        m.put("reportFile", plan.reportFile);
        m.put("status", plan.status.name());
        List<Map<String, Object>> events = new ArrayList<>();
        for (ApprovalEvent e : plan.events) {
            Map<String, Object> em = new LinkedHashMap<>();
            em.put("actor", e.actor());
            em.put("role", e.role());
            em.put("action", e.action());
            em.put("comment", e.comment());
            em.put("at", e.at());
            events.add(em);
        }
        m.put("events", events);
        m.put("request", DomainMaps.requestToMap(plan.request));
        m.put("recommendation", DomainMaps.recommendationToMap(plan.recommendation));
        return Json.pretty(m);
    }

    public static LiftPlan fromJson(String json) {
        Map<String, Object> m = Json.parseObject(json);
        LiftPlan plan = new LiftPlan();
        plan.id = Json.str(m, "id");
        plan.title = Json.str(m, "title");
        plan.scenarioId = Json.str(m, "scenarioId");
        plan.createdAt = Json.str(m, "createdAt");
        plan.updatedAt = Json.str(m, "updatedAt");
        plan.reportFile = Json.str(m, "reportFile");
        try {
            plan.status = PlanStatus.valueOf(Json.str(m, "status"));
        } catch (Exception e) {
            plan.status = PlanStatus.DRAFT;
        }
        for (Object o : Json.asList(m.get("events"))) {
            Map<String, Object> em = Json.asMap(o);
            plan.events.add(new ApprovalEvent(
                    Json.str(em, "actor"), Json.str(em, "role"), Json.str(em, "action"),
                    Json.str(em, "comment"), Json.str(em, "at")));
        }
        plan.request = DomainMaps.requestFromMap(Json.asMap(m.get("request")));
        plan.recommendation = DomainMaps.recommendationFromMap(Json.asMap(m.get("recommendation")));
        return plan;
    }
}
