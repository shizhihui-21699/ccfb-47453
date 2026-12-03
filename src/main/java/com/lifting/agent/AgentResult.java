package com.lifting.agent;

import com.lifting.domain.LiftRequest;
import com.lifting.domain.Recommendation;

import java.util.List;

/** 一次助手运行的完整产物：解析请求、推荐结果、工具轨迹、模型最终回答与模型事件。 */
public record AgentResult(
        String utterance,
        LiftRequest request,
        Recommendation recommendation,
        List<ToolTrace> traces,
        String answer,
        List<String> modelEvents
) {
}
