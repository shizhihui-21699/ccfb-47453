package com.lifting.agent.remote;

import com.lifting.json.Json;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * OpenAI 兼容 Chat Completions 客户端（仅 JDK HttpClient，零依赖）。
 * 用于将来把本地替身替换为远程大模型；工地网络不稳时由 Agent 循环捕获异常并回退本地替身。
 * 超时设短（连接 5s / 请求 8s），避免弱网下长时间卡住现场作业。
 */
public class RemoteLlmClient {

    private final String endpoint;
    private final String apiKey;
    private final String model;
    private final HttpClient http;

    public RemoteLlmClient(String baseUrl, String apiKey, String model) {
        String base = baseUrl == null || baseUrl.isBlank() ? "http://127.0.0.1:8000/v1" : baseUrl.trim();
        if (base.endsWith("/")) {
            base = base.substring(0, base.length() - 1);
        }
        this.endpoint = base + "/chat/completions";
        this.apiKey = apiKey == null ? "" : apiKey;
        this.model = model == null || model.isBlank() ? "lifting-local-model" : model;
        this.http = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(5))
                .build();
    }

    /** 发送一轮对话（含工具定义），返回 choices[0].message 的 Map。 */
    public Map<String, Object> chatCompletion(List<Map<String, Object>> messages,
                                              List<Map<String, Object>> tools) throws Exception {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("model", model);
        body.put("messages", messages);
        body.put("temperature", 0.1);
        if (tools != null && !tools.isEmpty()) {
            body.put("tools", tools);
            body.put("tool_choice", "auto");
        }
        HttpRequest.Builder req = HttpRequest.newBuilder(URI.create(endpoint))
                .timeout(Duration.ofSeconds(8))
                .header("Content-Type", "application/json; charset=utf-8")
                .header("Accept", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(Json.stringify(body), StandardCharsets.UTF_8));
        if (!apiKey.isBlank()) {
            req.header("Authorization", "Bearer " + apiKey);
        }
        HttpResponse<String> resp = http.send(req.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        if (resp.statusCode() < 200 || resp.statusCode() >= 300) {
            throw new java.io.IOException("远程模型返回 HTTP " + resp.statusCode()
                    + ": " + (resp.body() == null ? "" : resp.body().substring(0, Math.min(200, resp.body().length()))));
        }
        Map<String, Object> root = Json.parseObject(resp.body());
        List<Object> choices = Json.asList(root.get("choices"));
        if (choices.isEmpty()) {
            throw new java.io.IOException("远程模型响应无 choices: " + resp.body().substring(0, Math.min(200, resp.body().length())));
        }
        return Json.asMap(Json.asMap(choices.get(0)).get("message"));
    }
}
