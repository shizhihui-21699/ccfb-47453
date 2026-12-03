package com.lifting.agent;

import java.util.Map;

/** 一次工具调用的完整轨迹记录（用于终端演示、Web 时间线与评测取证）。 */
public record ToolTrace(
        int seq,
        String tool,
        Map<String, Object> args,
        Object result,
        long elapsedMs,
        String error
) {
    public boolean ok() {
        return error == null;
    }
}
