package com.lifting.agent.tools;

import com.lifting.agent.Tool;
import com.lifting.domain.DomainMaps;
import com.lifting.domain.LiftRequest;
import com.lifting.engine.PlanRecommender;
import com.lifting.json.Json;

import java.util.Map;

/**
 * 工具：完整方案推荐。内部串联起重性能查询、负荷率政策、吊索、地基、场地核查，
 * 并完成吊索/垫板工程化设计，返回 as-is 初核候选与 designed 推荐方案。
 */
public class RecommendPlanTool implements Tool {

    private final PlanRecommender recommender;

    public RecommendPlanTool(PlanRecommender recommender) {
        this.recommender = recommender;
    }

    @Override
    public String name() {
        return "recommend_lifting_plan";
    }

    @Override
    public String description() {
        return "输入结构化吊装需求，枚举 站位×吊车×臂长 工况，完成全部校核并推荐单机或双机抬吊方案；"
                + "返回候选方案、各项校核、整改措施、同步要求与推荐方案。参数: {\"request\": {…LiftRequest…}}";
    }

    @Override
    public Object execute(Map<String, Object> args) {
        Map<String, Object> requestMap = Json.asMap(args.get("request"));
        LiftRequest request = DomainMaps.requestFromMap(requestMap);
        var recommendation = recommender.recommend(request);
        return DomainMaps.recommendationToMap(recommendation);
    }
}
