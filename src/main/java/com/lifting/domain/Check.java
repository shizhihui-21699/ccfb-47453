package com.lifting.domain;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 单项校核结果（性能表/负荷率、吊索、地基、场地障碍等）。
 * metrics 中的数值全部为 JSON 友好类型，便于工具轨迹、Web API 与报告共用。
 */
public record Check(
        String code,
        String title,
        CheckStatus status,
        String message,
        Map<String, Object> metrics
) {
    public Check(String code, String title, CheckStatus status, String message) {
        this(code, title, status, message, new LinkedHashMap<>());
    }

    public Check with(String key, Object value) {
        Map<String, Object> m = new LinkedHashMap<>(metrics);
        m.put(key, value);
        return new Check(code, title, status, message, m);
    }

    public boolean failed() {
        return status == CheckStatus.FAIL;
    }
}
