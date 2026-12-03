package com.lifting.agent;

import com.lifting.domain.DomainMaps;
import com.lifting.domain.Recommendation;
import com.lifting.json.Json;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Agent 执行循环：模型大脑每一步返回工具调用或最终回答；本类负责执行工具、
 * 记录轨迹、处理工具异常，并在主模型不可用时回退到本地替身。
 *
 * <p>这是与具体模型解耦的 tool-calling 循环：{@link StubModelBrain} 是默认本地替身；
 * {@code RemoteLlmBrain} 是远程大模型适配器（工地网络不稳时由本循环自动回退）。
 */
public class LiftingAssistantAgent {

    private final ToolRegistry registry;
    private final ModelBrain primaryBrain;

    public LiftingAssistantAgent(ToolRegistry registry) {
        this(registry, null);
    }

    public LiftingAssistantAgent(ToolRegistry registry, ModelBrain primaryBrain) {
        this.registry = registry;
        this.primaryBrain = primaryBrain;
    }

    public AgentResult run(String utterance) {
        AgentState state = new AgentState(utterance);
        List<String> events = new ArrayList<>();
        ModelBrain brain = primaryBrain != null ? primaryBrain : new StubModelBrain(utterance);

        String finalAnswer = null;
        int maxSteps = 20;
        for (int step = 0; step < maxSteps; step++) {
            ModelBrain.BrainAction action;
            try {
                action = brain.decide(state);
            } catch (ModelBrain.ModelUnavailableException e) {
                events.add("远程模型不可用：" + e.getMessage() + "；已自动切换本地替身模型继续完成方案");
                brain = new StubModelBrain(utterance);
                continue;
            }

            if (action instanceof ModelBrain.BrainAction.FinalAnswer fa) {
                finalAnswer = fa.text();
                break;
            }
            if (!(action instanceof ModelBrain.BrainAction.ToolCall tc)) {
                throw new IllegalStateException("未知动作类型: " + action);
            }

            Tool tool = registry.require(tc.tool());
            long started = System.currentTimeMillis();
            Object result;
            String error = null;
            try {
                result = tool.execute(tc.args());
            } catch (Exception e) {
                error = e.getClass().getSimpleName() + ": " + e.getMessage();
                result = Map.of("error", error);
            }
            long elapsed = System.currentTimeMillis() - started;
            ToolTrace trace = new ToolTrace(state.traces().size() + 1, tc.tool(), tc.args(),
                    result, elapsed, error);
            state.record(trace);
        }

        if (finalAnswer == null) {
            throw new IllegalStateException("Agent 在 " + maxSteps + " 步内未给出最终回答");
        }

        Recommendation recommendation = DomainMaps.recommendationFromMap(
                state.lastResultMap("recommend_lifting_plan"));
        return new AgentResult(utterance, recommendation.request(), recommendation,
                List.copyOf(state.traces()), finalAnswer, List.copyOf(events));
    }

    /** 把工具轨迹序列化为 JSON（供 API/调试）。 */
    public static String tracesJson(List<ToolTrace> traces) {
        List<Map<String, Object>> list = new ArrayList<>();
        for (ToolTrace t : traces) {
            Map<String, Object> m = new java.util.LinkedHashMap<>();
            m.put("seq", t.seq());
            m.put("tool", t.tool());
            m.put("args", t.args());
            m.put("result", t.result());
            m.put("elapsedMs", t.elapsedMs());
            m.put("error", t.error());
            list.add(m);
        }
        return Json.pretty(list);
    }
}
