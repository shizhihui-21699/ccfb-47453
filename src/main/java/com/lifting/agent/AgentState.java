package com.lifting.agent;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Agent 运行状态：用户口述、工具轨迹与按工具名保存的最近结果。 */
public class AgentState {

    private final String userText;
    private final List<ToolTrace> traces = new ArrayList<>();
    private final Map<String, Object> lastResultByTool = new LinkedHashMap<>();

    public AgentState(String userText) {
        this.userText = userText;
    }

    public String userText() {
        return userText;
    }

    public List<ToolTrace> traces() {
        return traces;
    }

    public void record(ToolTrace trace) {
        traces.add(trace);
        lastResultByTool.put(trace.tool(), trace.result());
    }

    public Object lastResult(String toolName) {
        return lastResultByTool.get(toolName);
    }

    @SuppressWarnings("unchecked")
    public Map<String, Object> lastResultMap(String toolName) {
        Object v = lastResultByTool.get(toolName);
        return v instanceof Map<?, ?> ? (Map<String, Object>) v : Map.of();
    }
}
