package com.lifting.web;

import com.lifting.agent.AgentResult;
import com.lifting.agent.ToolTrace;
import com.lifting.bootstrap.AppContext;
import com.lifting.domain.LiftPlan;
import com.lifting.json.Json;
import com.lifting.plan.PlanJson;
import com.lifting.report.ReportRenderer;
import com.lifting.util.Resources;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 零依赖嵌入式 Web 服务（JDK HttpServer）：
 * 提供中文控制台页面与 JSON API（口述分析、示例场景、方案列表/详情、审批流转、Markdown 报告）。
 * 全部数据与模型在本机，工地断网可用。
 */
public class AssistantHttpServer {

    private final AppContext ctx;
    private final String host;
    private final int requestedPort;
    private HttpServer server;
    private ExecutorService executor;
    private int actualPort;

    public AssistantHttpServer(AppContext ctx, String host, int port) {
        this.ctx = ctx;
        this.host = host;
        this.requestedPort = port;
    }

    public int actualPort() {
        return actualPort;
    }

    public void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress(host, requestedPort), 0);
        server.createContext("/", this::handle);
        AtomicInteger seq = new AtomicInteger();
        ThreadFactory daemonFactory = r -> {
            Thread t = new Thread(r, "lifting-http-" + seq.incrementAndGet());
            t.setDaemon(true);
            return t;
        };
        executor = Executors.newFixedThreadPool(4, daemonFactory);
        server.setExecutor(executor);
        server.start();
        actualPort = server.getAddress().getPort();
    }

    public void stop() {
        if (server != null) {
            server.stop(0);
        }
        if (executor != null) {
            executor.shutdownNow();
        }
    }

    // ---------------- 路由 ----------------

    private void handle(HttpExchange ex) {
        try {
            String method = ex.getRequestMethod();
            String path = ex.getRequestURI().getPath();
            if ("GET".equals(method) && ("/" .equals(path) || "/index.html".equals(path))) {
                sendText(ex, 200, Resources.readClasspathText("/web/console.html"), "text/html; charset=utf-8");
                return;
            }
            if ("GET".equals(method) && "/favicon.ico".equals(path)) {
                sendBytes(ex, 204, new byte[0], "image/x-icon");
                return;
            }
            if ("GET".equals(method) && "/api/health".equals(path)) {
                sendJson(ex, 200, Map.of("ok", true, "app", "lifting-plan-assistant",
                        "model", "local-stub", "version", "1.0.0"));
                return;
            }
            if ("GET".equals(method) && "/api/catalog".equals(path)) {
                handleCatalog(ex);
                return;
            }
            if ("POST".equals(method) && "/api/scenario/run".equals(path)) {
                handleScenarioRun(ex);
                return;
            }
            if ("POST".equals(method) && "/api/assistant/chat".equals(path)) {
                handleChat(ex);
                return;
            }
            if ("GET".equals(method) && "/api/plans".equals(path)) {
                handlePlanList(ex);
                return;
            }
            if (path.startsWith("/api/plans/")) {
                handlePlanSubRoute(ex, path, method);
                return;
            }
            sendJson(ex, 404, Map.of("error", "not found: " + method + " " + path));
        } catch (Exception e) {
            try {
                sendJson(ex, 500, Map.of("error", e.getClass().getSimpleName() + ": " + e.getMessage()));
            } catch (IOException ignored) {
            }
        } finally {
            ex.close();
        }
    }

    private void handleCatalog(HttpExchange ex) throws IOException {
        List<Map<String, Object>> cranes = new ArrayList<>();
        for (var c : ctx.catalog.cranes()) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", c.id());
            m.put("name", c.name());
            m.put("type", c.type());
            m.put("maxRatedCapacityT", c.maxRatedCapacityT());
            m.put("boomLengthsM", c.charts().stream().map(b -> b.boomLengthM()).toList());
            cranes.add(m);
        }
        sendJson(ex, 200, Map.of(
                "cranes", cranes,
                "slings", ctx.catalog.slings(),
                "pads", ctx.catalog.pads()));
    }

    private void handleScenarioRun(HttpExchange ex) throws IOException {
        Map<String, Object> body = readBody(ex);
        String scenario = Json.str(body, "scenario");
        if (scenario == null || (!"single".equals(scenario) && !"tandem".equals(scenario))) {
            sendJson(ex, 400, Map.of("error", "scenario 必须是 single 或 tandem"));
            return;
        }
        String text = Resources.readDataText("dictation/" + scenario + ".txt");
        AgentResult result = ctx.agent.run(text);
        LiftPlan plan = ctx.plans.create(result.request().title(), scenario,
                result.request(), result.recommendation(), "王磊(技术员)");
        // submit 从仓库重载并迁移状态，必须使用返回的最新实例序列化给前端
        LiftPlan submitted = ctx.plans.submit(plan.id, "王磊(技术员)");
        sendJson(ex, 200, resultResponse(result, submitted));
    }

    private void handleChat(HttpExchange ex) throws IOException {
        Map<String, Object> body = readBody(ex);
        String text = Json.str(body, "text");
        if (text == null || text.isBlank()) {
            sendJson(ex, 400, Map.of("error", "text 不能为空"));
            return;
        }
        AgentResult result = ctx.agent.run(text);
        LiftPlan plan = ctx.plans.create(result.request().title(), "chat",
                result.request(), result.recommendation(), "技术员");
        sendJson(ex, 200, resultResponse(result, plan));
    }

    private Map<String, Object> resultResponse(AgentResult result, LiftPlan plan) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("ok", true);
        m.put("answer", result.answer());
        m.put("modelEvents", result.modelEvents());
        m.put("traces", tracesToMaps(result.traces()));
        m.put("plan", Json.parseObject(PlanJson.toJson(plan)));
        return m;
    }

    private List<Map<String, Object>> tracesToMaps(List<ToolTrace> traces) {
        List<Map<String, Object>> list = new ArrayList<>();
        for (ToolTrace t : traces) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("seq", t.seq());
            m.put("tool", t.tool());
            m.put("args", t.args());
            m.put("result", t.result());
            m.put("elapsedMs", t.elapsedMs());
            m.put("error", t.error());
            list.add(m);
        }
        return list;
    }

    private void handlePlanList(HttpExchange ex) throws IOException {
        List<Map<String, Object>> plans = new ArrayList<>();
        for (LiftPlan p : ctx.plans.list()) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", p.id);
            m.put("title", p.title);
            m.put("scenarioId", p.scenarioId);
            m.put("status", p.status.name());
            m.put("statusChinese", p.status.chinese());
            m.put("createdAt", p.createdAt);
            m.put("updatedAt", p.updatedAt);
            plans.add(m);
        }
        sendJson(ex, 200, Map.of("ok", true, "plans", plans));
    }

    private void handlePlanSubRoute(HttpExchange ex, String path, String method) throws IOException {
        // /api/plans/{id} 或 /api/plans/{id}/report|submit|approve|reject
        String[] parts = path.split("/"); // ["", "api", "plans", id, action?]
        if (parts.length < 4) {
            sendJson(ex, 404, Map.of("error", "bad plan path"));
            return;
        }
        String id = parts[3];
        String action = parts.length >= 5 ? parts[4] : null;

        if (action == null && "GET".equals(method)) {
            LiftPlan plan = ctx.plans.repository().find(id).orElse(null);
            if (plan == null) {
                sendJson(ex, 404, Map.of("error", "方案不存在: " + id));
                return;
            }
            sendJsonString(ex, 200, PlanJson.toJson(plan));
            return;
        }
        if ("report".equals(action) && "GET".equals(method)) {
            LiftPlan plan = ctx.plans.require(id);
            sendText(ex, 200, ReportRenderer.markdown(plan), "text/markdown; charset=utf-8");
            return;
        }
        Map<String, Object> body = "POST".equals(method) ? readBody(ex) : Map.of();
        String actor = Json.str(body, "actor");
        String comment = Json.str(body, "comment");
        try {
            LiftPlan updated = switch (action == null ? "" : action) {
                case "submit" -> ctx.plans.submit(id, actor == null ? "王磊(技术员)" : actor);
                case "approve" -> ctx.plans.approve(id, actor == null ? "李建国(技术负责人)" : actor, comment);
                case "reject" -> ctx.plans.reject(id, actor == null ? "李建国(技术负责人)" : actor, comment);
                default -> null;
            };
            if (updated == null) {
                sendJson(ex, 404, Map.of("error", "未知审批动作: " + action));
                return;
            }
            sendJsonString(ex, 200, PlanJson.toJson(updated));
        } catch (IllegalArgumentException | IllegalStateException e) {
            sendJson(ex, 409, Map.of("error", e.getMessage()));
        }
    }

    // ---------------- HTTP 基础 ----------------

    private Map<String, Object> readBody(HttpExchange ex) throws IOException {
        String raw = new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
        if (raw.isBlank()) {
            return new LinkedHashMap<>();
        }
        return Json.parseObject(raw);
    }

    private void sendJson(HttpExchange ex, int code, Object body) throws IOException {
        sendJsonString(ex, code, Json.stringify(body));
    }

    private void sendJsonString(HttpExchange ex, int code, String json) throws IOException {
        byte[] bytes = json.getBytes(StandardCharsets.UTF_8);
        ex.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
        ex.getResponseHeaders().set("Cache-Control", "no-store");
        ex.sendResponseHeaders(code, bytes.length);
        try (OutputStream os = ex.getResponseBody()) {
            os.write(bytes);
        }
    }

    private void sendText(HttpExchange ex, int code, String text, String contentType) throws IOException {
        byte[] bytes = text.getBytes(StandardCharsets.UTF_8);
        ex.getResponseHeaders().set("Content-Type", contentType);
        ex.sendResponseHeaders(code, bytes.length);
        try (OutputStream os = ex.getResponseBody()) {
            os.write(bytes);
        }
    }

    private void sendBytes(HttpExchange ex, int code, byte[] bytes, String contentType) throws IOException {
        ex.getResponseHeaders().set("Content-Type", contentType);
        ex.sendResponseHeaders(code, bytes.length);
        try (OutputStream os = ex.getResponseBody()) {
            os.write(bytes);
        }
    }
}
