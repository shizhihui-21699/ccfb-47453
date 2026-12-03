package com.lifting.agent;

import com.lifting.domain.DomainMaps;
import com.lifting.domain.LiftRequest;
import com.lifting.domain.PlanOption;
import com.lifting.domain.Recommendation;
import com.lifting.engine.PlanRecommender;
import com.lifting.report.ReportRenderer;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 本地替身模型：以确定性的“工具使用脚本”模拟大模型的工具调用决策。
 *
 * <p>它先理解口述（{@link DictationParser}），然后像真实模型一样依次：
 * 调用 {@code parse_dictation} → 对每个作业半径调用 {@code crane_capacity} 查性能表
 * → 调用 {@code recommend_lifting_plan} 做完整推荐 → 读取推荐工况后分别调用
 * {@code sling_check} / {@code ground_bearing_check} / {@code site_obstacle_check}
 * 独立复核 → 输出中文方案结论。整个过程产生与真实 LLM tool-calling 同构的轨迹。
 */
public class StubModelBrain implements ModelBrain {

    private final String text;
    private final DictationParser parser = new DictationParser();
    private final LiftRequest request;

    private int stage = 0;
    private int index = 0;
    private List<Map<String, Object>> capacityCalls;
    private List<BrainAction.ToolCall> verifyCalls;

    public StubModelBrain(String text) {
        this.text = text;
        this.request = parser.parse(text);
    }

    public LiftRequest request() {
        return request;
    }

    @Override
    public BrainAction decide(AgentState state) {
        switch (stage) {
            case 0 -> {
                stage = 1;
                return new BrainAction.ToolCall("parse_dictation", Map.of("text", text));
            }
            case 1 -> {
                if (capacityCalls == null) {
                    capacityCalls = buildCapacityCalls();
                }
                if (index < capacityCalls.size()) {
                    return new BrainAction.ToolCall("crane_capacity", capacityCalls.get(index++));
                }
                index = 0;
                stage = 2;
                return decide(state);
            }
            case 2 -> {
                stage = 3;
                Map<String, Object> args = new LinkedHashMap<>();
                args.put("request", DomainMaps.requestToMap(request));
                return new BrainAction.ToolCall("recommend_lifting_plan", args);
            }
            case 3 -> {
                if (verifyCalls == null) {
                    verifyCalls = buildVerifyCalls(state);
                }
                if (index < verifyCalls.size()) {
                    return verifyCalls.get(index++);
                }
                stage = 4;
                return decide(state);
            }
            case 4 -> {
                Recommendation rec = DomainMaps.recommendationFromMap(
                        state.lastResultMap("recommend_lifting_plan"));
                return new BrainAction.FinalAnswer(ReportRenderer.answerSummary(rec));
            }
            default -> throw new IllegalStateException("StubModelBrain 状态越界: " + stage);
        }
    }

    /** 模型根据解析出的半径，逐点调用起重性能工具。 */
    private List<Map<String, Object>> buildCapacityCalls() {
        List<Map<String, Object>> calls = new ArrayList<>();
        if (request.hasTandem()) {
            for (var leg : request.tandemLegs()) {
                double computed = Math.hypot(
                        leg.stand().x() - leg.liftPoint().x(),
                        leg.stand().y() - leg.liftPoint().y());
                double radius = leg.radiusOr(computed);
                calls.add(Map.of("radiusM", round1(radius)));
            }
        } else {
            for (var stand : request.stands()) {
                double radius = Math.hypot(stand.x() - request.targetX(), stand.y() - request.targetY());
                calls.add(Map.of("radiusM", round1(radius)));
            }
        }
        if (calls.isEmpty()) {
            calls.add(Map.of("radiusM", 10.0));
        }
        return calls;
    }

    /** 读取推荐方案（designed）的工况，组装三个复核工具的调用参数。 */
    private List<BrainAction.ToolCall> buildVerifyCalls(AgentState state) {
        List<BrainAction.ToolCall> calls = new ArrayList<>();
        Map<String, Object> recMap = state.lastResultMap("recommend_lifting_plan");
        Map<String, Object> optionMap = recMap.get("recommended") instanceof Map<?, ?> m
                ? new LinkedHashMap<>((Map<String, Object>) m) : new LinkedHashMap<>();
        List<Map<String, Object>> selections = new ArrayList<>();
        if (optionMap.get("selections") instanceof List<?> list) {
            for (Object o : list) {
                if (o instanceof Map<?, ?> sm) {
                    @SuppressWarnings("unchecked")
                    Map<String, Object> cast = (Map<String, Object>) sm;
                    selections.add(cast);
                }
            }
        }

        // 1) 吊索复核（使用推荐方案实际采用的吊索配置与各侧载荷）
        Map<String, Object> slingArgs = new LinkedHashMap<>();
        slingArgs.put("sling", optionMap.getOrDefault("resolvedSling", Map.of()));
        List<Map<String, Object>> loads = new ArrayList<>();
        for (Map<String, Object> s : selections) {
            Map<String, Object> load = new LinkedHashMap<>();
            load.put("label", s.get("legLabel"));
            load.put("massT", s.get("liftedMassT"));
            loads.add(load);
        }
        slingArgs.put("loads", loads);
        calls.add(new BrainAction.ToolCall("sling_check", slingArgs));

        // 2) 每台吊车的地基承载力复核（使用设计垫板尺寸）
        for (Map<String, Object> s : selections) {
            Map<String, Object> g = new LinkedHashMap<>();
            g.put("label", s.get("legLabel"));
            g.put("craneId", s.get("craneId"));
            g.put("bearingKpa", s.get("bearingKpa"));
            g.put("padLengthM", s.get("padLengthM"));
            g.put("padWidthM", s.get("padWidthM"));
            g.put("liftedMassT", s.get("liftedMassT"));
            g.put("radiusM", s.get("radiusM"));
            g.put("designPads", false);
            calls.add(new BrainAction.ToolCall("ground_bearing_check", g));
        }

        // 3) 场地障碍核查
        Map<String, Object> siteArgs = new LinkedHashMap<>();
        siteArgs.put("request", recMap.getOrDefault("request", DomainMaps.requestToMap(request)));
        siteArgs.put("selections", selections);
        calls.add(new BrainAction.ToolCall("site_obstacle_check", siteArgs));

        return calls;
    }

    private static double round1(double v) {
        return Math.round(v * 10) / 10.0;
    }

    /** 供测试/CLI 判断本次推荐是否双机。 */
    public PlanOption recommendedOption(AgentState state) {
        Recommendation rec = DomainMaps.recommendationFromMap(
                state.lastResultMap("recommend_lifting_plan"));
        return rec.recommended();
    }

    /** 避免未使用导入告警：PlanRecommender 仅用于文档化依赖关系。 */
    @SuppressWarnings("unused")
    private static Class<?> engineAnchor() {
        return PlanRecommender.class;
    }
}
