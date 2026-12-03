package com.lifting.agent.remote;

import com.lifting.agent.AgentState;
import com.lifting.agent.ModelBrain;
import com.lifting.agent.ToolRegistry;
import com.lifting.agent.ToolTrace;
import com.lifting.json.Json;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 远程大模型大脑：把 Agent 状态重组为 OpenAI 风格 messages（系统提示 + 用户口述 +
 * 已发生的工具调用/结果），携带工具 schema 调用 {@link RemoteLlmClient}，
 * 解析 tool_calls 或最终文本。任何网络/协议异常都抛 {@link ModelUnavailableException}，
 * 由 {@code LiftingAssistantAgent} 回退到 {@link com.lifting.agent.StubModelBrain}。
 */
public class RemoteLlmBrain implements ModelBrain {

    private static final String SYSTEM_PROMPT = """
            你是大件吊装公司的吊装方案助手，服务于 Java 吊装方案系统。技术员用中文口述设备重量、外形尺寸、
            就位位置和场地情况，你必须通过调用工具完成方案：
            1) 先调用 parse_dictation 结构化口述；
            2) 对每个作业半径调用 crane_capacity 查询各吊车不同臂长下的额定起重量（额定值随臂长和半径变化，必须查表/插值，不能臆造）；
            3) 调用 recommend_lifting_plan 得到完整推荐与校核；
            4) 读取推荐工况后，调用 sling_check、ground_bearing_check、site_obstacle_check 独立复核；
            5) 最后用中文给出结论，包含推荐吊车/臂长/半径、负荷率（单机≤90%，双机抬吊每台≤80%）、
               吊索夹角与单肢受力、支腿地基承载力、障碍净空、整改措施和双机同步要求，并提示方案须经技术负责人确认。
            所有数值以工具返回为准；工具失败或数据不足时明确说明，不要编造性能表数据。
            """;

    private final RemoteLlmClient client;
    private final ToolRegistry registry;

    public RemoteLlmBrain(RemoteLlmClient client, ToolRegistry registry) {
        this.client = client;
        this.registry = registry;
    }

    @Override
    public BrainAction decide(AgentState state) throws ModelUnavailableException {
        try {
            List<Map<String, Object>> messages = buildMessages(state);
            List<Map<String, Object>> tools = buildToolSchemas();
            Map<String, Object> message = client.chatCompletion(messages, tools);

            Object toolCalls = message.get("tool_calls");
            if (toolCalls instanceof List<?> calls && !calls.isEmpty()) {
                Map<String, Object> call = Json.asMap(calls.get(0));
                Map<String, Object> fn = Json.asMap(call.get("function"));
                String name = Json.str(fn, "name");
                String argsText = Json.str(fn, "arguments");
                Map<String, Object> args;
                try {
                    args = argsText == null || argsText.isBlank() ? new LinkedHashMap<>() : Json.parseObject(argsText);
                } catch (Exception e) {
                    args = new LinkedHashMap<>();
                }
                return new BrainAction.ToolCall(name, args);
            }
            String content = Json.str(message, "content");
            if (content != null && !content.isBlank()) {
                return new BrainAction.FinalAnswer(content);
            }
            throw new ModelUnavailableException("远程模型返回既无 tool_calls 也无 content", null);
        } catch (ModelUnavailableException e) {
            throw e;
        } catch (Exception e) {
            throw new ModelUnavailableException(e.getClass().getSimpleName() + ": " + e.getMessage(), e);
        }
    }

    private List<Map<String, Object>> buildMessages(AgentState state) {
        List<Map<String, Object>> messages = new ArrayList<>();
        messages.add(Map.of("role", "system", "content", SYSTEM_PROMPT));
        messages.add(Map.of("role", "user", "content", state.userText()));

        for (ToolTrace t : state.traces()) {
            String callId = "call-" + t.seq();
            Map<String, Object> assistant = new LinkedHashMap<>();
            assistant.put("role", "assistant");
            assistant.put("content", null);
            Map<String, Object> fn = new LinkedHashMap<>();
            fn.put("name", t.tool());
            fn.put("arguments", Json.stringify(t.args()));
            Map<String, Object> tc = new LinkedHashMap<>();
            tc.put("id", callId);
            tc.put("type", "function");
            tc.put("function", fn);
            assistant.put("tool_calls", List.of(tc));
            messages.add(assistant);

            Map<String, Object> toolMsg = new LinkedHashMap<>();
            toolMsg.put("role", "tool");
            toolMsg.put("tool_call_id", callId);
            toolMsg.put("content", Json.stringify(t.result()));
            messages.add(toolMsg);
        }
        return messages;
    }

    private List<Map<String, Object>> buildToolSchemas() {
        List<Map<String, Object>> tools = new ArrayList<>();
        for (var entry : registry.all().entrySet()) {
            var tool = entry.getValue();
            Map<String, Object> function = new LinkedHashMap<>();
            function.put("name", tool.name());
            function.put("description", tool.description());
            Map<String, Object> schema = tool.parameterSchema();
            function.put("parameters", schema != null && !schema.isEmpty()
                    ? schema : Map.of("type", "object", "properties", Map.of()));
            Map<String, Object> wrapper = new LinkedHashMap<>();
            wrapper.put("type", "function");
            wrapper.put("function", function);
            tools.add(wrapper);
        }
        return tools;
    }
}
