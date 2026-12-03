package com.lifting.agent;

import java.util.LinkedHashMap;
import java.util.Map;

/** 工具注册表：名称 -> 工具。 */
public class ToolRegistry {

    private final Map<String, Tool> tools = new LinkedHashMap<>();

    public ToolRegistry register(Tool tool) {
        tools.put(tool.name(), tool);
        return this;
    }

    public Tool require(String name) {
        Tool t = tools.get(name);
        if (t == null) {
            throw new IllegalArgumentException("未注册的工具: " + name + "，可用: " + tools.keySet());
        }
        return t;
    }

    public Map<String, Tool> all() {
        return Map.copyOf(tools);
    }
}
