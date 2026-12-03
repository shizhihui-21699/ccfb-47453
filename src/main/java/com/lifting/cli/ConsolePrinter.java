package com.lifting.cli;

import com.lifting.agent.ToolTrace;
import com.lifting.domain.LiftRequest;
import com.lifting.domain.LiftPlan;
import com.lifting.json.Json;

import java.util.List;
import java.util.Map;

/** 终端输出格式化：口述要素、工具调用轨迹（含每次工具的关键结果）、审批状态。 */
public final class ConsolePrinter {

    private ConsolePrinter() {
    }

    public static void banner(String title) {
        System.out.println();
        System.out.println("============================================================");
        System.out.println("  " + title);
        System.out.println("============================================================");
    }

    public static void hr() {
        System.out.println("------------------------------------------------------------");
    }

    public static void printRequest(LiftRequest r) {
        var e = r.equipment();
        System.out.println("【结构化需求】");
        System.out.printf("  设备: %s  %.2ft  外形 %.2fm×%.2fm×%.2fm%n",
                e.name(), e.weightT(), e.lengthM(), e.widthM(), e.heightM());
        System.out.printf("  就位: %s  标高 %.2fm  坐标(%.1f, %.1f)%n",
                r.targetLabel(), r.targetElevationM(), r.targetX(), r.targetY());
        System.out.printf("  场地: %s  地基承载力 %.0fkPa  障碍物 %d 个%n",
                r.site().groundType(), r.site().groundBearingKpa(), r.site().obstacles().size());
        System.out.printf("  吊索: %d肢 夹角=%s 单肢WLL=%st  索具 %.1ft 吊钩 %.1ft%n",
                r.sling().legCount(),
                r.sling().includedAngleDeg() == null ? "几何推算" : r.sling().includedAngleDeg() + "°",
                trimNum(r.sling().wllPerLegT()), r.riggingWeightT(), r.hookWeightT());
        if (!r.stands().isEmpty()) {
            for (var s : r.stands()) {
                System.out.printf("  站位: %s (%s) 坐标(%.1f, %.1f)%n", s.id(), s.label(), s.x(), s.y());
            }
        }
        if (r.hasTandem()) {
            for (var l : r.tandemLegs()) {
                double computed = Math.hypot(l.stand().x() - l.liftPoint().x(), l.stand().y() - l.liftPoint().y());
                System.out.printf("  双机腿: %s 站位%s(%.0f,%.0f) 吊点%s(%.0f,%.0f) 半径 %.1fm%n",
                        l.label(), l.stand().id(), l.stand().x(), l.stand().y(),
                        l.liftPoint().id(), l.liftPoint().x(), l.liftPoint().y(),
                        l.radiusOr(computed));
            }
        }
    }

    @SuppressWarnings("unchecked")
    public static void printTrace(List<ToolTrace> traces) {
        System.out.println();
        System.out.println("【模型工具调用轨迹】（本地替身模型 -> 起重性能等工具）");
        for (ToolTrace t : traces) {
            String status = t.ok() ? (t.elapsedMs() + "ms") : "ERROR: " + t.error();
            System.out.printf("  %2d. 🔧 %-24s %s%n", t.seq(), t.tool(), status);
            printToolDetail(t);
        }
    }

    @SuppressWarnings("unchecked")
    private static void printToolDetail(ToolTrace t) {
        if (!(t.result() instanceof Map<?, ?> raw)) {
            if (t.error() != null) {
                System.out.println("       └─ " + t.error());
            }
            return;
        }
        Map<String, Object> r = (Map<String, Object>) raw;
        switch (t.tool()) {
            case "parse_dictation" -> System.out.println("       └─ " + r.get("summary"));
            case "crane_capacity" -> {
                Object cfgs = r.get("configs");
                if (cfgs instanceof List<?> list) {
                    int shown = 0;
                    for (Object o : list) {
                        if (!(o instanceof Map<?, ?> c)) {
                            continue;
                        }
                        System.out.printf("       └─ %-8s 臂%5sm R%4sm -> 额定 %6st  臂角%4s° 头高%sm%n",
                                c.get("craneId"), c.get("boomLengthM"), c.get("radiusM"),
                                c.get("ratedCapacityT"), c.get("boomAngleDeg"), c.get("tipHeightM"));
                        if (++shown >= 18) {
                            System.out.printf("       └─ ……其余 %d 条工况略%n", list.size() - shown);
                            break;
                        }
                    }
                }
            }
            case "recommend_lifting_plan" -> {
                if (r.get("recommended") instanceof Map<?, ?> opt) {
                    System.out.printf("       └─ 推荐: %s | feasible=%s | 措施 %d 条%n",
                            opt.get("title"), opt.get("feasible"),
                            opt.get("measures") instanceof List<?> m ? m.size() : 0);
                }
                if (r.get("diagnostics") instanceof List<?> ds && !ds.isEmpty()) {
                    for (Object d : ds) {
                        System.out.println("       └─ 诊断: " + d);
                    }
                }
            }
            case "sling_check" -> {
                System.out.printf("       └─ 夹角 %s°（竖直 %s°）状态=%s 最大利用率=%s%n",
                        r.get("includedAngleDeg"), r.get("angleFromVerticalDeg"),
                        r.get("status"), r.get("maxUtilization"));
                if (r.get("check") instanceof Map<?, ?> ch && ch.get("metrics") instanceof Map<?, ?> mm
                        && mm.get("legs") instanceof List<?> legs) {
                    for (Object o : legs) {
                        if (o instanceof Map<?, ?> leg) {
                            System.out.printf("          · %s: 单肢 %skN(≈%st) 利用率 %s [%s]%n",
                                    leg.get("label"), leg.get("perLegForceKn"),
                                    leg.get("perLegEquivalentMassT"), leg.get("utilization"), leg.get("status"));
                        }
                    }
                }
            }
            case "ground_bearing_check" -> System.out.printf(
                    "       └─ %s %s: 最不利反力 %skN, 压力 %skPa / 承载力 %skPa, 利用率 %s [%s]%n",
                    r.get("check") instanceof Map<?, ?> ch ? ch.get("title") : "",
                    r.get("suggestedPadId") == null ? "" : "建议垫板=" + r.get("suggestedPadName"),
                    r.get("maxReactionKn"), r.get("pressureKpa"), r.get("bearingKpa"),
                    r.get("utilization"), r.get("status"));
            case "site_obstacle_check" -> {
                if (r.get("checks") instanceof List<?> checks) {
                    for (Object o : checks) {
                        if (o instanceof Map<?, ?> c) {
                            System.out.println("       └─ [" + c.get("statusChinese") + "] " + c.get("message"));
                        }
                    }
                }
            }
            default -> {
                String s = Json.stringify(r);
                System.out.println("       └─ " + (s.length() > 300 ? s.substring(0, 300) + "…" : s));
            }
        }
        if (t.error() != null) {
            System.out.println("       └─ 工具异常: " + t.error());
        }
    }

    public static void printPlanFlow(LiftPlan plan) {
        System.out.println();
        hr();
        System.out.println("【方案审批流】");
        System.out.printf("  方案编号: %s%n  状态: %s%n", plan.id, plan.status.chinese());
        for (var e : plan.events) {
            System.out.printf("  %s  %s(%s) %s%s  @%s%n",
                    switch (e.action()) {
                        case "APPROVE" -> "✅";
                        case "REJECT" -> "❌";
                        case "SUBMIT" -> "📤";
                        default -> "📝";
                    },
                    e.actor(), e.role(), e.action(),
                    e.comment() == null || e.comment().isBlank() ? "" : "：" + e.comment(),
                    e.at());
        }
        if (plan.reportFile != null) {
            System.out.println("  方案书(Markdown): " + plan.reportFile);
        }
        System.out.println("  方案JSON: " + System.getProperty("user.dir")
                + "/lifting-data/plans/" + plan.id + ".json");
    }

    private static String trimNum(double v) {
        if (v == Math.rint(v)) {
            return Long.toString((long) v);
        }
        return Double.toString(v);
    }
}
