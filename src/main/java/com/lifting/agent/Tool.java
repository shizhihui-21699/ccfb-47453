package com.lifting.agent;

import java.util.Map;

/**
 * 模型可调用的工具。参数为 JSON 友好的 Map，返回值同样为 JSON 友好对象
 * （Map/List/String/Number/Boolean），由 agent 序列化为工具轨迹与模型上下文。
 */
public interface Tool {

    /** 工具名（模型调用时使用，snake_case）。 */
    String name();

    /** 给模型看的工具说明（含用途与关键参数）。 */
    String description();

    /** 可选的参数 JSON Schema 片段（远程模型 function calling 使用）。 */
    default Map<String, Object> parameterSchema() {
        return Map.of();
    }

    /** 执行工具；参数缺失/非法时抛出异常，由 agent 捕获并记录为工具错误。 */
    Object execute(Map<String, Object> args) throws Exception;
}
