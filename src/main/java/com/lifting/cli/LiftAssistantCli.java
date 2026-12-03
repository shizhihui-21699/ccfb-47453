package com.lifting.cli;

import com.lifting.agent.AgentResult;
import com.lifting.agent.remote.RemoteLlmBrain;
import com.lifting.agent.remote.RemoteLlmClient;
import com.lifting.bootstrap.AppContext;
import com.lifting.domain.DomainMaps;
import com.lifting.domain.LiftPlan;
import com.lifting.domain.LiftRequest;
import com.lifting.json.Json;
import com.lifting.util.Resources;
import com.lifting.web.AssistantHttpServer;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Scanner;

/**
 * 吊装方案助手命令行入口。
 *
 * <pre>
 *   ./run.sh demo [single|tandem|all] [--home DIR]
 *   ./run.sh chat [--text "口述..."] [--model local|remote] [--home DIR]
 *   ./run.sh parse "口述文本"
 *   ./run.sh recommend --file data/scenarios/tandem-request.json [--save]
 *   ./run.sh serve [--port 8080] [--host 127.0.0.1] [--home DIR] [--model local|remote]
 *   ./run.sh plans list
 *   ./run.sh show &lt;planId&gt;
 *   ./run.sh submit &lt;planId&gt; [--by 技术员]
 *   ./run.sh approve &lt;planId&gt; [--by 李建国] [--comment "..."]
 *   ./run.sh reject &lt;planId&gt; [--by 李建国] [--comment "..."]
 * </pre>
 */
public final class LiftAssistantCli {

    private LiftAssistantCli() {
    }

    public static void main(String[] args) throws Exception {
        if (args.length == 0 || hasHelp(args)) {
            printUsage();
            return;
        }
        String command = args[0];
        String[] rest = new String[args.length - 1];
        System.arraycopy(args, 1, rest, 0, rest.length);

        switch (command) {
            case "demo" -> cmdDemo(rest);
            case "chat" -> cmdChat(rest);
            case "parse" -> cmdParse(rest);
            case "recommend" -> cmdRecommend(rest);
            case "serve" -> cmdServe(rest);
            case "plans" -> cmdPlans(rest);
            case "show" -> cmdShow(rest);
            case "submit" -> cmdSubmitOrDecide(rest, true);
            case "approve" -> cmdSubmitOrDecide(rest, false);
            case "reject" -> cmdReject(rest);
            case "help", "--help", "-h" -> printUsage();
            default -> {
                System.err.println("未知命令: " + command);
                printUsage();
                System.exit(2);
            }
        }
    }

    // ---------------- demo ----------------

    private static void cmdDemo(String[] args) throws Exception {
        Map<String, String> opts = parseOpts(args);
        List<String> positional = positional(args);
        String which = positional.isEmpty() ? "all" : positional.get(0);
        Path home = home(opts);
        AppContext ctx = AppContext.local(home);
        applyModel(ctx, opts);

        List<String> scenarios = switch (which) {
            case "single", "1", "单机" -> List.of("single");
            case "tandem", "2", "双机", "双机抬吊" -> List.of("tandem");
            default -> List.of("single", "tandem");
        };

        for (String scenario : scenarios) {
            runDemoScenario(ctx, scenario);
        }
        ConsolePrinter.banner("演示完成");
        System.out.println("  本地产物目录: " + home.toAbsolutePath());
        System.out.println("  启动 Web 控制台: ./run.sh serve  (默认 http://127.0.0.1:8080)");
        System.out.println("  查看方案: ./run.sh plans list");
    }

    private static void runDemoScenario(AppContext ctx, String scenario) {
        String label = "single".equals(scenario) ? "场景一 · 单机吊装（换热器 46t）"
                : "场景二 · 双机抬吊（加氢反应器 118t，含夹角/地基整改）";
        ConsolePrinter.banner("吊装方案助手 · " + label);
        String text = Resources.readDataText("dictation/" + scenario + ".txt");
        System.out.println("【技术员口述录音转写】");
        System.out.println(text.trim());

        AgentResult result = ctx.agent.run(text);
        for (String ev : result.modelEvents()) {
            System.out.println("[模型事件] " + ev);
        }
        ConsolePrinter.printRequest(result.request());
        ConsolePrinter.printTrace(result.traces());

        System.out.println();
        ConsolePrinter.hr();
        System.out.println("【助手（本地替身模型）最终结论】");
        System.out.println(result.answer());

        String title = result.request().title();
        LiftPlan plan = ctx.plans.create(title, scenario, result.request(), result.recommendation(), "王磊(技术员)");
        ctx.plans.submit(plan.id, "王磊(技术员)");
        System.out.println();
        System.out.println("📤 方案 " + plan.id + " 已由技术员王磊提交，等待技术负责人确认。");

        String comment;
        if ("tandem".equals(scenario)) {
            comment = "双机负荷率均在80%以内，吊索按60°夹角与50t索具、支腿垫板加固措施可行；同步要求到位，同意实施，作业前复核厂家性能表与垫板沉降。";
        } else {
            comment = "性能工况、吊索与地基校核齐全，余量合理，同意按方案实施；作业前现场核对站位与障碍。";
        }
        plan = ctx.plans.approve(plan.id, "李建国(技术负责人)", comment);
        ConsolePrinter.printPlanFlow(plan);
        System.out.println("✅ " + scenario + " 场景闭环完成：分析 → 工具校核 → 方案生成 → 提交 → 技术负责人批准。");
    }

    // ---------------- chat ----------------

    private static void cmdChat(String[] args) throws Exception {
        Map<String, String> opts = parseOpts(args);
        Path home = home(opts);
        AppContext ctx = AppContext.local(home);
        applyModel(ctx, opts);

        String text = opts.get("text");
        if (text != null) {
            runOneChat(ctx, text);
            return;
        }
        ConsolePrinter.banner("吊装方案助手 · 交互式口述（输入口述内容后回车；输入 exit 退出）");
        try (Scanner scanner = new Scanner(System.in, java.nio.charset.StandardCharsets.UTF_8)) {
            while (true) {
                System.out.print("\n口述> ");
                if (!scanner.hasNextLine()) {
                    break;
                }
                String line = scanner.nextLine().trim();
                if (line.isEmpty()) {
                    continue;
                }
                if (line.equalsIgnoreCase("exit") || line.equalsIgnoreCase("quit") || line.equals("退出")) {
                    break;
                }
                try {
                    runOneChat(ctx, line);
                } catch (Exception e) {
                    System.out.println("处理失败: " + e.getMessage());
                }
            }
        }
    }

    private static void runOneChat(AppContext ctx, String text) {
        AgentResult result = ctx.agent.run(text);
        ConsolePrinter.printRequest(result.request());
        ConsolePrinter.printTrace(result.traces());
        System.out.println();
        System.out.println(result.answer());
        LiftPlan plan = ctx.plans.create(result.request().title(), "chat",
                result.request(), result.recommendation(), "技术员");
        System.out.println("\n📝 已生成草稿方案 " + plan.id + "；提交审批: ./run.sh submit " + plan.id
                + " --by 王磊");
    }

    // ---------------- parse ----------------

    private static void cmdParse(String[] args) {
        List<String> positional = positional(args);
        if (positional.isEmpty()) {
            System.err.println("用法: ./run.sh parse \"<口述文本>\"");
            System.exit(2);
        }
        String text = String.join(" ", positional);
        var req = new com.lifting.agent.DictationParser().parse(text);
        System.out.println(Json.pretty(DomainMaps.requestToMap(req)));
    }

    // ---------------- recommend ----------------

    private static void cmdRecommend(String[] args) throws Exception {
        Map<String, String> opts = parseOpts(args);
        String file = opts.get("file");
        if (file == null) {
            System.err.println("用法: ./run.sh recommend --file data/scenarios/tandem-request.json [--save]");
            System.exit(2);
        }
        String json = java.nio.file.Files.readString(Path.of(file), java.nio.charset.StandardCharsets.UTF_8);
        LiftRequest request = DomainMaps.requestFromMap(Json.parseObject(json));
        AppContext ctx = AppContext.local(home(opts));
        var rec = ctx.recommender.recommend(request);
        System.out.println(Json.pretty(DomainMaps.recommendationToMap(rec)));
        if (opts.containsKey("save")) {
            LiftPlan plan = ctx.plans.create(request.title(), "file:" + Path.of(file).getFileName(),
                    request, rec, "技术员");
            System.out.println("\n已保存方案: " + plan.id + " -> " + plan.reportFile);
        }
    }

    // ---------------- serve ----------------

    private static void cmdServe(String[] args) throws Exception {
        Map<String, String> opts = parseOpts(args);
        int port = Integer.parseInt(opts.getOrDefault("port", "8080"));
        String host = opts.getOrDefault("host", "127.0.0.1");
        Path home = home(opts);
        AppContext ctx = AppContext.local(home);
        applyModel(ctx, opts);
        AssistantHttpServer server = new AssistantHttpServer(ctx, host, port);
        server.start();
        ConsolePrinter.banner("吊装方案助手 Web 控制台已启动");
        System.out.println("  本机访问: http://" + host + ":" + server.actualPort() + "/");
        System.out.println("  API 健康检查: http://" + host + ":" + server.actualPort() + "/api/health");
        System.out.println("  模型: " + (ctx.agent == null ? "?" :
                (opts.getOrDefault("model", "local").equalsIgnoreCase("remote") ? "远程大模型(失败自动回退本地替身)" : "本地替身模型(离线)")));
        System.out.println("  按 Ctrl+C 停止。");
        Thread.currentThread().join();
    }

    // ---------------- plans / approval ----------------

    private static void cmdPlans(String[] args) {
        Map<String, String> opts = parseOpts(args);
        AppContext ctx = AppContext.local(home(opts));
        String sub = positional(args).isEmpty() ? "list" : positional(args).get(0);
        if (!"list".equals(sub)) {
            System.err.println("用法: ./run.sh plans list");
            System.exit(2);
        }
        List<LiftPlan> plans = ctx.plans.list();
        if (plans.isEmpty()) {
            System.out.println("暂无方案。先运行 ./run.sh demo 或 ./run.sh chat。");
            return;
        }
        System.out.printf("%-22s %-12s %-10s %s%n", "方案编号", "状态", "场景", "名称/时间");
        for (LiftPlan p : plans) {
            System.out.printf("%-22s %-12s %-10s %s (%s)%n",
                    p.id, p.status.chinese(), p.scenarioId, p.title, p.createdAt);
        }
    }

    private static void cmdShow(String[] args) {
        List<String> pos = positional(args);
        if (pos.isEmpty()) {
            System.err.println("用法: ./run.sh show <planId>");
            System.exit(2);
        }
        AppContext ctx = AppContext.local(home(parseOpts(args)));
        LiftPlan plan = ctx.plans.require(pos.get(0));
        System.out.println(com.lifting.report.ReportRenderer.markdown(plan));
        System.out.println("\n[JSON] " + ctx.plans.repository().plansDir().resolve(plan.id + ".json"));
    }

    private static void cmdSubmitOrDecide(String[] args, boolean submit) {
        Map<String, String> opts = parseOpts(args);
        List<String> pos = positional(args);
        if (pos.isEmpty()) {
            System.err.println(submit ? "用法: ./run.sh submit <planId> [--by 姓名]"
                    : "用法: ./run.sh approve <planId> [--by 姓名] [--comment 意见]");
            System.exit(2);
        }
        AppContext ctx = AppContext.local(home(opts));
        String by = opts.getOrDefault("by", submit ? "王磊(技术员)" : "李建国(技术负责人)");
        LiftPlan plan;
        if (submit) {
            plan = ctx.plans.submit(pos.get(0), by);
        } else {
            plan = ctx.plans.approve(pos.get(0), by, opts.get("comment"));
        }
        ConsolePrinter.printPlanFlow(plan);
    }

    private static void cmdReject(String[] args) {
        Map<String, String> opts = parseOpts(args);
        List<String> pos = positional(args);
        if (pos.isEmpty()) {
            System.err.println("用法: ./run.sh reject <planId> [--by 姓名] [--comment 意见]");
            System.exit(2);
        }
        AppContext ctx = AppContext.local(home(opts));
        LiftPlan plan = ctx.plans.reject(pos.get(0), opts.getOrDefault("by", "李建国(技术负责人)"),
                opts.get("comment"));
        ConsolePrinter.printPlanFlow(plan);
    }

    // ---------------- 选项解析 / 模型装配 ----------------

    private static void applyModel(AppContext ctx, Map<String, String> opts) {
        String model = opts.getOrDefault("model", System.getenv().getOrDefault("LIFTING_MODEL", "local"));
        if ("remote".equalsIgnoreCase(model)) {
            String base = System.getenv().getOrDefault("LLM_BASE_URL", "http://127.0.0.1:8000/v1");
            String key = System.getenv().getOrDefault("LLM_API_KEY", "");
            String m = System.getenv().getOrDefault("LLM_MODEL", "gpt-4o-mini");
            ctx.agent = new com.lifting.agent.LiftingAssistantAgent(ctx.registry,
                    new RemoteLlmBrain(new RemoteLlmClient(base, key, m), ctx.registry));
            System.out.println("[boot] 已装配远程模型 " + base + " / " + m + "；不可用时自动回退本地替身");
        }
    }

    private static Path home(Map<String, String> opts) {
        String h = opts.get("home");
        if (h == null) {
            h = System.getenv().getOrDefault("LIFTING_HOME", "lifting-data");
        }
        return Path.of(h);
    }

    /** 解析 --key value 与 --flag；返回选项 map（flag 值为 ""）。 */
    private static Map<String, String> parseOpts(String[] args) {
        Map<String, String> opts = new LinkedHashMap<>();
        for (int i = 0; i < args.length; i++) {
            String a = args[i];
            if (a.startsWith("--")) {
                String key = a.substring(2);
                if (key.contains("=")) {
                    String[] kv = key.split("=", 2);
                    opts.put(kv[0], kv[1]);
                } else if (i + 1 < args.length && !args[i + 1].startsWith("--")) {
                    opts.put(key, args[++i]);
                } else {
                    opts.put(key, "");
                }
            }
        }
        return opts;
    }

    /** 去掉 --选项 及其值后的位置参数。 */
    private static List<String> positional(String[] args) {
        List<String> out = new ArrayList<>();
        Map<String, String> opts = parseOpts(args);
        for (int i = 0; i < args.length; i++) {
            String a = args[i];
            if (a.startsWith("--")) {
                String key = a.substring(2).split("=", 2)[0];
                if (!a.contains("=") && i + 1 < args.length && !args[i + 1].startsWith("--")) {
                    i++; // 跳过选项值
                }
                continue;
            }
            out.add(a);
        }
        return out;
    }

    private static boolean hasHelp(String[] args) {
        for (String a : args) {
            if ("-h".equals(a) || "--help".equals(a) || "help".equals(a)) {
                return true;
            }
        }
        return false;
    }

    private static void printUsage() {
        System.out.println("""
                大件吊装方案助手 (Java, 离线优先, 本地替身模型)

                用法:
                  ./run.sh demo [single|tandem|all] [--home DIR]
                      端到端演示：口述解析 -> 工具调用轨迹 -> 方案推荐与全部校核 -> 提交 -> 技术负责人批准
                  ./run.sh chat [--text "口述内容"] [--model local|remote]
                      交互式口述录入（不带 --text 进入 REPL），每次生成草稿方案
                  ./run.sh parse "口述文本"
                      仅输出口述结构化解析 JSON
                  ./run.sh recommend --file data/scenarios/single-request.json [--save]
                      对结构化请求 JSON 运行推荐引擎并输出结果
                  ./run.sh serve [--port 8080] [--host 127.0.0.1] [--model local|remote]
                      启动本地 Web 控制台与 HTTP API
                  ./run.sh plans list [--home DIR]
                      列出本地方案
                  ./run.sh show <planId>
                      输出方案 Markdown 方案书
                  ./run.sh submit <planId> [--by 姓名]
                      技术员提交方案
                  ./run.sh approve <planId> [--by 姓名] [--comment 意见]
                      技术负责人批准
                  ./run.sh reject <planId> [--by 姓名] [--comment 意见]
                      技术负责人驳回

                环境变量（可选，用于远程模型）:
                  LLM_BASE_URL (OpenAI 兼容地址, 默认 http://127.0.0.1:8000/v1)
                  LLM_API_KEY, LLM_MODEL, LIFTING_MODEL=remote, LIFTING_HOME

                构建: ./build.sh （JDK17+，零外部依赖，含测试套件）
                """);
    }
}
