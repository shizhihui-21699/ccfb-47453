package com.lifting.test;

import com.lifting.agent.AgentResult;
import com.lifting.agent.DictationParser;
import com.lifting.agent.ToolTrace;
import com.lifting.bootstrap.AppContext;
import com.lifting.data.DataLoader;
import com.lifting.domain.CraneSelection;
import com.lifting.domain.DomainMaps;
import com.lifting.domain.EquipmentCatalog;
import com.lifting.domain.LiftPlan;
import com.lifting.domain.LiftRequest;
import com.lifting.domain.PlanOption;
import com.lifting.domain.PlanStatus;
import com.lifting.domain.Recommendation;
import com.lifting.domain.SlingSpec;
import com.lifting.engine.GroundBearingCalculator;
import com.lifting.engine.LoadChartService;
import com.lifting.engine.PlanRecommender;
import com.lifting.engine.SlingCalculator;
import com.lifting.json.Json;
import com.lifting.plan.PlanService;
import com.lifting.util.Resources;
import com.lifting.web.AssistantHttpServer;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

/**
 * 自带断言的测试套件（不依赖 JUnit，build.sh 与 gradle testAll 均运行本类）。
 * 覆盖：JSON、性能表插值、吊索公式、地基反力、推荐引擎双场景、口述解析、
 * 审批工作流、Agent 工具循环、HTTP API 端到端。
 */
public class LiftingTestSuite {

    static int passed = 0;
    static int failed = 0;

    public static void main(String[] args) throws Exception {
        LiftingTestSuite t = new LiftingTestSuite();
        t.jsonTests();
        t.capacityTests();
        t.slingTests();
        t.groundTests();
        t.parserTests();
        t.recommenderTests();
        t.workflowTests();
        t.agentTests();
        t.httpTests();

        System.out.println();
        System.out.println("============================================================");
        System.out.println("测试结果: " + passed + " 通过, " + failed + " 失败");
        System.out.println("============================================================");
        // 显式退出：HTTP 测试的服务线程等非守护资源不影响测试进程结束
        System.exit(failed == 0 ? 0 : 1);
    }

    static void check(boolean cond, String msg) {
        if (cond) {
            passed++;
            System.out.println("  ✓ " + msg);
        } else {
            failed++;
            System.out.println("  ✗ 失败: " + msg);
        }
    }

    static void approx(double actual, double expected, double tol, String msg) {
        check(Math.abs(actual - expected) <= tol,
                msg + " [actual=" + round(actual) + ", expected≈" + expected + "]");
    }

    static void section(String name) {
        System.out.println("\n▶ " + name);
    }

    static double round(double v) {
        return Math.round(v * 1000) / 1000.0;
    }

    static EquipmentCatalog catalog() {
        return DataLoader.loadCatalog();
    }

    static LiftRequest scenario(String name) {
        String json = Resources.readDataText("scenarios/" + name + "-request.json");
        return DomainMaps.requestFromMap(Json.parseObject(json));
    }

    // ---------------- JSON ----------------

    void jsonTests() {
        section("JSON 编解码");
        Map<String, Object> m = Json.parseObject("{\"a\":1,\"b\":[1,2.5,\"x\"],\"c\":null,\"d\":true}");
        check(Json.dbl(m, "a") == 1, "整数解析");
        check(((Number) Json.asList(m.get("b")).get(1)).doubleValue() == 2.5, "数组小数解析");
        check("x".equals(Json.asList(m.get("b")).get(2)), "数组字符串解析");
        check(Boolean.TRUE.equals(m.get("d")), "布尔解析");
        check(m.get("c") == null, "null 解析");
        String back = Json.stringify(m);
        check(back.contains("\"a\":1") && back.contains("\"d\":true"), "序列化回写");
    }

    // ---------------- 性能表 ----------------

    void capacityTests() {
        section("起重性能表插值与几何筛选");
        EquipmentCatalog cat = catalog();
        var xca220 = cat.crane("XCA220");
        var xca300 = cat.crane("XCA300");
        var qy25 = cat.crane("QY25K5");

        approx(LoadChartService.ratedCapacity(xca220, 30, 7), 97.0, 0.01, "XCA220 臂30 R7 线性插值=97t");
        approx(LoadChartService.ratedCapacity(xca220, 30, 10), 63.0, 0.01, "XCA220 臂30 R10 表值=63t");
        approx(LoadChartService.ratedCapacity(xca300, 32, 8), 110.0, 0.01, "XCA300 臂32 R8 表值=110t");
        approx(LoadChartService.ratedCapacity(qy25, 24, 10), 7.0, 0.01, "QY25K5 臂24 R10=7t");
        check(LoadChartService.ratedCapacity(xca220, 14, 20) == null, "半径超表范围返回 null");
        check(LoadChartService.ratedCapacity(xca220, 99, 10) == null, "未知臂长返回 null");

        LiftRequest single = scenario("single");
        double hReq = PlanRecommender.requiredTipHeight(single, single.sling());
        var best = LoadChartService.bestConfig(xca220, 10, hReq);
        check(best != null && best.boomLengthM() == 30.0, "单机场景 XCA220 R10 最短可行臂=30m (hReq=" + round(hReq) + ")");
        check(best != null && best.ratedCapacityT() == 63.0, "该工况额定 63t");

        var all = LoadChartService.allConfigsAtRadius(cat.cranes(), 9);
        check(all.size() == 15, "R9 全吊车全臂长查询返回 15 条工况 [got " + all.size() + "]");
    }

    // ---------------- 吊索 ----------------

    void slingTests() {
        section("吊索夹角与单肢受力");
        // 2 肢、夹角 60°、总载 100t、WLL 100t/肢
        SlingSpec s60 = new SlingSpec("TWO_LEG", 2, 60.0, null, null, 2.0, null, null, 100.0);
        var e60 = SlingCalculator.evaluate(s60, List.of(new SlingCalculator.Load("t", 100)));
        approx(e60.legs().get(0).perLegEquivalentMassT(), 100 / (2 * Math.cos(Math.toRadians(30))), 0.01,
                "α=60° 单肢等效质量=57.74t");
        check(e60.status() == com.lifting.domain.CheckStatus.PASS, "α=60° WLL充足 判定合格");

        check(SlingCalculator.perLegMassFactor(60, 2) < SlingCalculator.perLegMassFactor(90, 2)
                && SlingCalculator.perLegMassFactor(90, 2) < SlingCalculator.perLegMassFactor(120, 2),
                "夹角越大单肢受力系数越大 (60/90/120)");
        // 单肢等效质量系数（相对总质量，含 1/n 分肢）：1/(n·cos(α/2))
        approx(SlingCalculator.perLegMassFactor(90, 2), 1 / Math.sqrt(2), 0.001, "α=90° 单肢系数=0.707");
        approx(SlingCalculator.perLegMassFactor(120, 2), 1.0, 0.001, "α=120° 单肢系数=1.0");
        // 相对“竖直分肢”的受力放大倍数：1/cos(α/2)
        approx(1 / Math.cos(Math.toRadians(45)), Math.sqrt(2), 0.001, "α=90° 相对竖直放大=1.414");
        approx(1 / Math.cos(Math.toRadians(60)), 2.0, 0.001, "α=120° 相对竖直放大=2.0");

        // 双机场景原始：α=100°, WLL30, A侧 55.6t
        SlingSpec s100 = new SlingSpec("TWO_LEG", 2, 100.0, null, null, 2.4, null, null, 30.0);
        var raw = SlingCalculator.evaluate(s100,
                List.of(new SlingCalculator.Load("A侧", 55.6), new SlingCalculator.Load("B侧", 67.4)));
        check(raw.status() == com.lifting.domain.CheckStatus.FAIL, "α=100° 超硬限且索具不足 判定不合格");
        approx(raw.legs().get(0).perLegEquivalentMassT(), 55.6 / (2 * Math.cos(Math.toRadians(50))), 0.05,
                "α=100° A侧单肢等效≈43.25t > 30t");
        approx(raw.legs().get(1).utilization(), 67.4 / (2 * Math.cos(Math.toRadians(50))) / 30.0, 0.01,
                "B侧利用率≈1.75");

        // 整改后：α=60°, WLL50
        SlingSpec fixed = new SlingSpec("TWO_LEG", 2, 60.0, null, null, 2.4, null, null, 50.0);
        var ok = SlingCalculator.evaluate(fixed,
                List.of(new SlingCalculator.Load("A侧", 55.6), new SlingCalculator.Load("B侧", 67.4)));
        check(ok.status() == com.lifting.domain.CheckStatus.PASS, "整改为 α≤60°+50t索具后合格");
        check(ok.legs().get(1).utilization() < 0.80, "B侧整改后利用率 " + round(ok.legs().get(1).utilization()) + " <0.80");

        // 4 肢几何反算夹角：L=6，吊点矩形 5.6×2.0
        SlingSpec four = new SlingSpec("MULTI_LEG", 4, null, null, 6.0, null, 5.6, 2.0, 20.0);
        var g = SlingCalculator.geometry(four);
        check(g.includedAngleDeg() > 58 && g.includedAngleDeg() < 61,
                "4肢几何反算等效夹角≈59.4° [actual=" + round(g.includedAngleDeg()) + "]");
    }

    // ---------------- 地基 ----------------

    void groundTests() {
        section("支腿地基承载力与垫板选型");
        EquipmentCatalog cat = catalog();
        var xca220 = cat.crane("XCA220");
        var xca300 = cat.crane("XCA300");

        var aRaw = GroundBearingCalculator.evaluate("A侧", xca220, 90, 2.0, 2.0, 55.6, 7, cat, false);
        check(aRaw.status() == com.lifting.domain.CheckStatus.FAIL, "双机A侧 2m垫板/90kPa 原始判定不合格");
        approx(aRaw.pressureKpa(), 141.9, 2.0, "A侧接地压力≈142kPa");
        check("PAD-30".equals(aRaw.suggestedPadId()), "A侧建议垫板 PAD-30(3×3) [got " + aRaw.suggestedPadId() + "]");

        var aDesigned = GroundBearingCalculator.evaluate("A侧", xca220, 90, 2.0, 2.0, 55.6, 7, cat, true);
        check(aDesigned.status() == com.lifting.domain.CheckStatus.PASS, "A侧改用3×3后合格");
        approx(aDesigned.pressureKpa(), 63.1, 1.5, "A侧设计压力≈63kPa");

        var bRaw = GroundBearingCalculator.evaluate("B侧", xca300, 90, 2.0, 2.0, 67.4, 8, cat, false);
        check(bRaw.status() == com.lifting.domain.CheckStatus.FAIL, "双机B侧原始判定不合格");
        approx(bRaw.pressureKpa(), 177.8, 2.0, "B侧接地压力≈178kPa");
        var bDesigned = GroundBearingCalculator.evaluate("B侧", xca300, 90, 2.0, 2.0, 67.4, 8, cat, true);
        check(bDesigned.status() == com.lifting.domain.CheckStatus.PASS, "B侧改用3×3后合格 [p=" + round(bDesigned.pressureKpa()) + "]");
        check(bDesigned.pressureKpa() <= 90, "B侧设计压力≤承载力90kPa");

        var single = GroundBearingCalculator.evaluate("S1", xca220, 200, 2.5, 2.5, 48, 10, cat, false);
        check(single.status() == com.lifting.domain.CheckStatus.PASS, "单机场景 XCA220 默认2.5垫板/200kPa 合格");
        approx(single.pressureKpa(), 95.1, 2.0, "单机接地压力≈95kPa");

        check(cat.smallestPad(6.31).map(p -> "PAD-30".equals(p.id())).orElse(false), "垫板目录选型 6.31m²→PAD-30");
    }

    // ---------------- 口述解析 ----------------

    void parserTests() {
        section("中文口述解析（本地替身 NLU）");
        DictationParser parser = new DictationParser();

        String singleText = Resources.readDataText("dictation/single.txt");
        LiftRequest s = parser.parse(singleText);
        check(s.equipment().weightT() == 46, "单机: 重量46t");
        check(s.equipment().lengthM() == 7.2 && s.equipment().widthM() == 3.0 && s.equipment().heightM() == 3.6,
                "单机: 外形 7.2×3.0×3.6");
        check(s.targetElevationM() == 12, "单机: 就位标高12m");
        check(s.site().groundBearingKpa() == 200, "单机: 承载力200kPa");
        check(s.targetX() == 10 && s.targetY() == 0, "单机: 就位点(10,0)");
        check(s.stands().size() == 1 && s.stands().get(0).x() == 0, "单机: 站位(0,0)");
        check(s.site().obstacles().size() == 1 && s.site().obstacles().get(0).name().contains("配电箱"),
                "单机: 识别配电箱障碍");
        check(s.sling().legCount() == 4 && s.sling().slingLengthM() == 6.0 && s.sling().wllPerLegT() == 20,
                "单机: 4肢/索长6m/WLL20t");
        check(s.riggingWeightT() == 0.8 && s.hookWeightT() == 1.2, "单机: 索具0.8/吊钩1.2");

        String tandemText = Resources.readDataText("dictation/tandem.txt");
        LiftRequest t = parser.parse(tandemText);
        check(t.equipment().weightT() == 118, "双机: 重量118t");
        check(Math.abs(t.equipment().cgOffsetXM() - 0.6) < 1e-9, "双机: 重心偏B侧+0.6m");
        check(t.targetElevationM() == 15 && t.site().groundBearingKpa() == 90, "双机: 标高15/承载力90");
        check(t.hasTandem() && t.tandemLegs().size() == 2, "双机: 解析出两条抬吊腿");
        var legA = t.tandemLegs().get(0);
        var legB = t.tandemLegs().get(1);
        check(legA.stand().x() == -13 && legA.liftPoint().x() == -6 && legA.radiusM() == 7,
                "双机A: 站位(-13,0)/吊点(-6,0)/半径7");
        check(legB.stand().x() == 14 && legB.liftPoint().x() == 6 && legB.radiusM() == 8,
                "双机B: 站位(14,0)/吊点(6,0)/半径8");
        check(legA.stand().padLengthM() == 2.0 && legA.stand().padWidthM() == 2.0, "双机A: 垫板2.0×2.0");
        check(t.sling().includedAngleDeg() == 100 && t.sling().wllPerLegT() == 30 && t.sling().spanM() == 2.4,
                "双机: 夹角100°/WLL30/横向间距2.4");
        check(t.site().obstacles().stream().anyMatch(o -> o.name().contains("管廊")), "双机: 识别管廊障碍");
        check(t.riggingWeightT() == 1.0 && t.hookWeightT() == 1.5, "双机: 索具1.0/吊钩1.5");

        // 另一种口语写法
        LiftRequest alt = parser.parse("设备重80吨，长10米宽4米高4米，就位标高20米，地基承载力120千帕。"
                + "站位坐标(0,0)，就位点坐标(12,0)。吊索2肢，吊索夹角90度，单肢额定载荷40吨。");
        check(alt.equipment().weightT() == 80 && alt.targetElevationM() == 20
                && alt.site().groundBearingKpa() == 120, "变体口述: 重量/标高/承载力");
        check(alt.stands().size() == 1 && alt.targetX() == 12, "变体口述: 单机站位与目标");
        check(alt.sling().includedAngleDeg() == 90 && alt.sling().wllPerLegT() == 40 && alt.sling().legCount() == 2,
                "变体口述: 2肢90°/40t");
    }

    // ---------------- 推荐引擎 ----------------

    void recommenderTests() {
        section("推荐引擎：单机场景");
        EquipmentCatalog cat = catalog();
        PlanRecommender rec = new PlanRecommender(cat);
        Recommendation r1 = rec.recommend(scenario("single"));
        PlanOption best1 = r1.recommended();
        check(best1 != null && best1.mode() == com.lifting.domain.PlanMode.SINGLE, "单机推荐模式=SINGLE");
        check(best1.feasible(), "单机推荐方案硬性校核全部通过");
        CraneSelection s1 = best1.selections().get(0);
        check("XCA220".equals(s1.craneId()) && s1.boomLengthM() == 30.0 && s1.radiusM() == 10,
                "单机推荐 XCA220 臂30/R10 [got " + s1.craneId() + " 臂" + s1.boomLengthM() + "]");
        approx(s1.loadRatio(), 48.0 / 63.0, 0.01, "单机负荷率=48/63≈76.2%");
        check(s1.policyLimit() == 0.9, "单机上限90%");
        check(best1.checks().stream().noneMatch(c -> c.status() == com.lifting.domain.CheckStatus.FAIL),
                "单机方案无 FAIL 校核");
        check(best1.measures().isEmpty(), "单机原始条件即满足，无需整改措施");
        check(r1.asIsRecommended() != null && r1.asIsRecommended().feasible(), "单机 as-is 初核也可行");

        section("推荐引擎：双机场景");
        Recommendation r2 = rec.recommend(scenario("tandem"));
        PlanOption best2 = r2.recommended();
        check(best2 != null && best2.mode() == com.lifting.domain.PlanMode.TANDEM, "双机推荐模式=TANDEM");
        check(best2.feasible(), "双机推荐（整改设计后）全部硬性校核通过");
        check(best2.selections().size() == 2, "双机两台吊车");
        check("XCA220".equals(best2.selections().get(0).craneId())
                        && "XCA300".equals(best2.selections().get(1).craneId()),
                "双机选型 A=XCA220 / B=XCA300 [got " + best2.selections().get(0).craneId()
                        + "+" + best2.selections().get(1).craneId() + "]");
        for (CraneSelection s : best2.selections()) {
            check(s.loadRatio() <= 0.80 + 1e-9,
                    s.legLabel() + " 负荷率 " + round(s.loadRatio() * 100) + "% ≤ 80%");
        }
        check(best2.measures().size() >= 3, "双机生成整改措施≥3条（吊索角度/索具+两侧垫板），实际 " + best2.measures().size());
        check(best2.syncRequirements().size() >= 5, "双机同步要求 " + best2.syncRequirements().size() + " 条");
        check(best2.checks().stream().noneMatch(c -> c.status() == com.lifting.domain.CheckStatus.FAIL),
                "双机推荐方案无 FAIL");
        check(r2.asIsRecommended() != null && r2.asIsRecommended().hasFailure(),
                "口述原始工况初核存在 FAIL（夹角/地基问题被暴露）");
        long asIsFails = r2.asIsOptions().stream().filter(PlanOption::hasFailure).count();
        check(asIsFails >= 10, "as-is 候选普遍暴露索具/地基问题（" + asIsFails + " 个方案含 FAIL）");

        // XCA220+XCA220 对在 B 侧 R8 负荷率 82.2%，应被 80% 严限淘汰
        PlanOption twin220 = r2.designedOptions().stream()
                .filter(o -> o.title().contains("XCA220 + XCA220")).findFirst().orElse(null);
        check(twin220 != null && !twin220.feasible(), "XCA220+XCA220 组合因双机80%上限被判定不可行");
        boolean capFail = twin220 != null && twin220.checks().stream()
                .filter(c -> c.code().startsWith("capacity_"))
                .anyMatch(c -> c.status() == com.lifting.domain.CheckStatus.FAIL);
        check(capFail, "XCA220+XCA220 存在负荷率 FAIL（B侧≈82%>80%）");

        // 载荷分配比例
        double[] shares = PlanRecommender.shares(scenario("tandem"), scenario("tandem").tandemLegs());
        approx(shares[0], 0.45, 1e-6, "A侧分配45%（重心偏B 0.6m）");
        approx(shares[1], 0.55, 1e-6, "B侧分配55%");
    }

    // ---------------- 审批工作流 ----------------

    void workflowTests() throws Exception {
        section("方案审批状态机与持久化");
        Path home = Files.createTempDirectory("lifting-wf-");
        PlanService svc = new PlanService(home);
        Recommendation rec = new PlanRecommender(catalog()).recommend(scenario("single"));
        LiftPlan plan = svc.create("测试方案", "single", scenario("single"), rec, "王磊");
        check(plan.status == PlanStatus.DRAFT, "创建后为 DRAFT");
        check(Files.exists(Path.of(plan.reportFile)), "Markdown 报告已导出");

        boolean rejectedIllegal = false;
        try {
            svc.approve(plan.id, "李建国", "ok");
        } catch (IllegalStateException e) {
            rejectedIllegal = true;
        }
        check(rejectedIllegal, "草稿状态直接批准被守卫拒绝");

        svc.submit(plan.id, "王磊");
        check(svc.require(plan.id).status == PlanStatus.SUBMITTED, "提交后 SUBMITTED");
        svc.approve(plan.id, "李建国(技术负责人)", "同意");
        LiftPlan reloaded = svc.repository().find(plan.id).orElseThrow();
        check(reloaded.status == PlanStatus.APPROVED, "批准后 APPROVED 并落盘");
        check(reloaded.events.size() == 3, "审批事件 3 条（创建/提交/批准）");
        check(ReportContains(reloaded, "技术负责人"), "报告含审批栏");

        Recommendation rec2 = new PlanRecommender(catalog()).recommend(scenario("tandem"));
        LiftPlan p2 = svc.create("双机测试", "tandem", scenario("tandem"), rec2, "王磊");
        svc.submit(p2.id, "王磊");
        svc.reject(p2.id, "李建国", "角度过大，重新出方案");
        check(svc.require(p2.id).status == PlanStatus.REJECTED, "驳回后 REJECTED");
        check(svc.list().size() == 2, "方案库列出 2 个方案");
    }

    static boolean ReportContains(LiftPlan plan, String text) {
        try {
            return Files.readString(Path.of(plan.reportFile), StandardCharsets.UTF_8).contains(text);
        } catch (Exception e) {
            return false;
        }
    }

    // ---------------- Agent 工具循环 ----------------

    void agentTests() throws Exception {
        section("Agent + 本地替身模型工具循环");
        Path home = Files.createTempDirectory("lifting-agent-");
        AppContext ctx = AppContext.local(home);

        AgentResult ar1 = ctx.agent.run(Resources.readDataText("dictation/single.txt"));
        List<String> tools1 = ar1.traces().stream().map(ToolTrace::tool).toList();
        check(tools1.get(0).equals("parse_dictation"), "首个工具=parse_dictation");
        check(tools1.contains("crane_capacity"), "调用起重性能工具 crane_capacity");
        check(tools1.contains("recommend_lifting_plan"), "调用推荐引擎");
        check(tools1.contains("sling_check") && tools1.contains("ground_bearing_check")
                && tools1.contains("site_obstacle_check"), "推荐后调用三个复核工具");
        check(ar1.traces().stream().allMatch(ToolTrace::ok), "单机轨迹全部工具成功无错误");
        check(ar1.recommendation().recommended().selections().get(0).craneId().equals("XCA220"),
                "Agent 结果推荐 XCA220");
        check(ar1.answer().contains("XCA220"), "最终回答包含推荐吊车");
        check(ar1.traces().size() >= 6, "单机轨迹步数 " + ar1.traces().size() + " ≥6");

        AgentResult ar2 = ctx.agent.run(Resources.readDataText("dictation/tandem.txt"));
        List<ToolTrace> capCalls = ar2.traces().stream()
                .filter(t -> "crane_capacity".equals(t.tool())).toList();
        check(capCalls.size() == 2, "双机对两个半径各调用一次性能工具（2次）");
        long groundCalls = ar2.traces().stream().filter(t -> "ground_bearing_check".equals(t.tool())).count();
        check(groundCalls == 2, "双机两侧各一次地基复核（2次）");
        check(ar2.traces().stream().allMatch(ToolTrace::ok), "双机轨迹全部工具成功");
        check(ar2.recommendation().recommended().mode() == com.lifting.domain.PlanMode.TANDEM,
                "Agent 双机结果模式=TANDEM");
        check(ar2.answer().contains("双机抬吊"), "回答包含双机抬吊结论");
    }

    // ---------------- HTTP 端到端 ----------------

    void httpTests() throws Exception {
        section("Web API 端到端");
        Path home = Files.createTempDirectory("lifting-http-");
        AppContext ctx = AppContext.local(home);
        AssistantHttpServer server = new AssistantHttpServer(ctx, "127.0.0.1", 0);
        server.start();
        int port = server.actualPort();
        HttpClient client = HttpClient.newHttpClient();
        String base = "http://127.0.0.1:" + port;

        HttpResponse<String> health = client.send(HttpRequest.newBuilder(URI.create(base + "/api/health")).GET().build(),
                HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        check(health.statusCode() == 200 && health.body().contains("local-stub"), "GET /api/health");

        HttpResponse<String> page = client.send(HttpRequest.newBuilder(URI.create(base + "/")).GET().build(),
                HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        check(page.statusCode() == 200 && page.body().contains("大件吊装方案助手"), "GET / 控制台页面");

        HttpRequest runReq = HttpRequest.newBuilder(URI.create(base + "/api/scenario/run"))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString("{\"scenario\":\"single\"}", StandardCharsets.UTF_8))
                .build();
        HttpResponse<String> run = client.send(runReq, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        check(run.statusCode() == 200, "POST /api/scenario/run 200");
        Map<String, Object> runBody = Json.parseObject(run.body());
        Map<String, Object> plan = Json.asMap(runBody.get("plan"));
        String planId = Json.str(plan, "id");
        check(planId != null && Json.str(plan, "status").equals("SUBMITTED"), "场景运行生成并提交方案 " + planId);
        check(Json.asList(runBody.get("traces")).size() >= 6, "响应含工具轨迹");
        check(String.valueOf(runBody.get("answer")).contains("XCA220"), "响应含助手结论");

        HttpRequest appr = HttpRequest.newBuilder(URI.create(base + "/api/plans/" + planId + "/approve"))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString("{\"actor\":\"李建国(技术负责人)\",\"comment\":\"同意\"}",
                        StandardCharsets.UTF_8))
                .build();
        HttpResponse<String> apprResp = client.send(appr, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        check(apprResp.statusCode() == 200 && apprResp.body().contains("APPROVED"), "API 批准方案 -> APPROVED");

        HttpResponse<String> list = client.send(HttpRequest.newBuilder(URI.create(base + "/api/plans")).GET().build(),
                HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        check(list.body().contains(planId), "GET /api/plans 含新方案");

        HttpResponse<String> report = client.send(
                HttpRequest.newBuilder(URI.create(base + "/api/plans/" + planId + "/report")).GET().build(),
                HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        check(report.statusCode() == 200 && report.body().contains("技术负责人"), "GET  Markdown 报告");

        // 非法审批状态冲突（已批准再批准）→ 409
        HttpResponse<String> conflict = client.send(appr, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        check(conflict.statusCode() == 409, "重复审批返回 409");

        server.stop();
    }
}
