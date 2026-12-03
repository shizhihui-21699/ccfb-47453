package com.lifting.report;

import com.lifting.domain.ApprovalEvent;
import com.lifting.domain.Check;
import com.lifting.domain.CraneSelection;
import com.lifting.domain.LiftPlan;
import com.lifting.domain.PlanOption;
import com.lifting.domain.PlanStatus;
import com.lifting.domain.Recommendation;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;

/**
 * 把推荐结果渲染为两类文本：
 * 1) {@link #answerSummary}：本地替身模型的最终口头/对话结论；
 * 2) {@link #markdown}：可归档、可打印的《吊装方案（助手生成稿）》Markdown 方案书，含审批栏。
 */
public final class ReportRenderer {

    private static final DateTimeFormatter TS = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private ReportRenderer() {
    }

    private static String icon(Check c) {
        return switch (c.status()) {
            case PASS -> "✅";
            case WARN -> "⚠️";
            case FAIL -> "❌";
            case INFO -> "ℹ️";
        };
    }

    /** 模型最终回答（控制台/聊天/API 的 answer 字段）。 */
    public static String answerSummary(Recommendation rec) {
        PlanOption opt = rec.recommended();
        StringBuilder sb = new StringBuilder();
        if (opt == null) {
            sb.append("未能形成可行推荐方案。诊断信息：\n");
            rec.diagnostics().forEach(d -> sb.append("- ").append(d).append('\n'));
            return sb.toString();
        }
        sb.append("【推荐方案】").append(opt.mode().label()).append("：").append(opt.title()).append('\n');
        sb.append("总体结论：").append(opt.feasible() ? "全部硬性校核通过，可提交技术负责人确认" : "存在不合格项，需按下列措施调整后复核")
                .append("（预警项不阻断但应落实）。\n\n");

        sb.append("一、吊车工况与负荷率\n");
        for (CraneSelection s : opt.selections()) {
            sb.append(String.format(
                    "  · %s %s：臂长%.1fm，作业半径%.0fm，臂角%.1f°，额定起重量%.1ft，计算载荷%.2ft（分配比例%.0f%%），负荷率%.1f%%，控制上限%.0f%%\n",
                    s.legLabel(), s.craneName(), s.boomLengthM(), s.radiusM(), s.boomAngleDeg(),
                    s.ratedCapacityT(), s.liftedMassT(), s.shareFraction() * 100,
                    s.loadRatio() * 100, s.policyLimit() * 100));
        }

        sb.append("\n二、专项校核\n");
        for (Check c : opt.checks()) {
            sb.append("  ").append(icon(c)).append(' ').append(c.title()).append("：").append(c.message()).append('\n');
        }

        if (!opt.measures().isEmpty()) {
            sb.append("\n三、设计/整改措施（已纳入推荐工况并复核）\n");
            for (int i = 0; i < opt.measures().size(); i++) {
                sb.append("  ").append(i + 1).append(". ").append(opt.measures().get(i)).append('\n');
            }
        }

        if (!opt.syncRequirements().isEmpty()) {
            sb.append("\n四、双机抬吊同步与管控要求\n");
            for (String r : opt.syncRequirements()) {
                sb.append("  - ").append(r).append('\n');
            }
        }

        sb.append("\n说明：性能表为内置示例数据的插值结果，正式方案须核对厂家最新性能表、现场勘察与企业制度，")
                .append("并经技术负责人审批签字后实施。");
        return sb.toString();
    }

    /** 完整 Markdown 方案书。 */
    public static String markdown(LiftPlan plan) {
        Recommendation rec = plan.recommendation;
        PlanOption opt = rec.recommended();
        var req = plan.request;
        StringBuilder md = new StringBuilder();

        md.append("# 大件吊装方案（吊装方案助手生成稿）\n\n");
        md.append("| 项目 | 内容 |\n|---|---|\n");
        md.append("| 方案编号 | ").append(plan.id).append(" |\n");
        md.append("| 方案名称 | ").append(plan.title == null ? req.title() : plan.title).append(" |\n");
        md.append("| 生成时间 | ").append(plan.createdAt).append(" |\n");
        md.append("| 当前状态 | ").append(plan.status.chinese()).append("（").append(plan.status.name()).append("） |\n");
        md.append("| 生成方式 | 本地替身模型 + 起重性能工具/工程校核引擎（离线可用） |\n");
        md.append("| 数据声明 | 性能表/索具/垫板为演示数据，正式实施以厂家随机文件与现场实测为准 |\n\n");

        md.append("## 1. 工程概况与口述要素\n\n");
        var eq = req.equipment();
        md.append("- 被吊设备：").append(eq.name()).append("，重量 **").append(num(eq.weightT())).append("t**");
        if (eq.cgOffsetXM() != 0) {
            md.append("，重心沿吊点连线偏移 ").append(num(eq.cgOffsetXM())).append("m");
        }
        md.append('\n');
        md.append("- 外形尺寸：长 ").append(num(eq.lengthM())).append("m × 宽 ").append(num(eq.widthM()))
                .append("m × 高 ").append(num(eq.heightM())).append("m\n");
        md.append("- 就位位置：").append(req.targetLabel()).append("，坐标 (").append(num(req.targetX()))
                .append(", ").append(num(req.targetY())).append(")，就位标高 **").append(num(req.targetElevationM())).append("m**\n");
        md.append("- 场地条件：").append(req.site().groundType()).append("，地基承载力特征值 **")
                .append(num(req.site().groundBearingKpa())).append("kPa**\n");
        if (req.site().note() != null) {
            md.append("- 场地备注：").append(req.site().note()).append('\n');
        }
        if (!req.site().obstacles().isEmpty()) {
            md.append("- 障碍物：\n");
            for (var o : req.site().obstacles()) {
                md.append("  - ").append(o.name()).append("（坐标(").append(num(o.x())).append(",")
                        .append(num(o.y())).append(")，高 ").append(num(o.heightM())).append("m，半径约 ")
                        .append(num(o.radiusM())).append("m）\n");
            }
        }
        md.append("- 索具自重 ").append(num(req.riggingWeightT())).append("t/车，吊钩自重 ")
                .append(num(req.hookWeightT())).append("t/车\n");
        md.append("\n> 口述原文：\n> ").append(req.utterance().replace("\n", "\n> ")).append("\n\n");

        if (opt == null) {
            md.append("## 2. 推荐结论\n\n未能形成可行方案。诊断：\n\n");
            rec.diagnostics().forEach(d -> md.append("- ").append(d).append('\n'));
            appendApprovalBlock(md, plan);
            return md.toString();
        }

        md.append("## 2. 推荐方案\n\n");
        md.append("**模式：").append(opt.mode().label()).append("**；").append(opt.title()).append("；")
                .append("校核结论：").append(opt.feasible() ? "✅ 全部硬性校核通过" : "❌ 仍存在不合格项").append("。\n\n");

        md.append("### 2.1 吊车工况与起重性能复核\n\n");
        md.append("| 侧别 | 吊车 | 臂长(m) | 半径(m) | 臂角(°) | 额定起重量(t) | 计算载荷(t) | 分配比例 | 负荷率 | 控制上限 | 判定 |\n");
        md.append("|---|---|---:|---:|---:|---:|---:|---:|---:|---:|---|\n");
        for (CraneSelection s : opt.selections()) {
            boolean ok = s.loadRatio() <= s.policyLimit() + 1e-9;
            md.append("| ").append(s.legLabel()).append(" | ").append(s.craneName())
                    .append(" | ").append(num(s.boomLengthM())).append(" | ").append(num(s.radiusM()))
                    .append(" | ").append(num(s.boomAngleDeg())).append(" | ").append(num(s.ratedCapacityT()))
                    .append(" | ").append(num(s.liftedMassT())).append(" | ").append(pct(s.shareFraction()))
                    .append(" | **").append(pct(s.loadRatio())).append("** | ").append(pct(s.policyLimit()))
                    .append(" | ").append(ok ? "✅" : "❌").append(" |\n");
        }
        md.append("\n> 额定起重量按内置性能表在相邻半径行间线性插值；双机抬吊执行更严的 80% 负荷率上限（GB 6067.1），单机默认 90%。\n\n");

        md.append("### 2.2 专项校核明细\n\n");
        for (Check c : opt.checks()) {
            md.append("#### ").append(icon(c)).append(' ').append(c.title()).append("（").append(c.status().chinese()).append("）\n\n");
            md.append(c.message()).append("\n\n");
            if (!c.metrics().isEmpty()) {
                md.append("<details><summary>计算指标</summary>\n\n```json\n")
                        .append(com.lifting.json.Json.pretty(c.metrics()))
                        .append("\n```\n\n</details>\n\n");
            }
        }

        if (!opt.measures().isEmpty()) {
            md.append("### 2.3 设计与整改措施（已纳入推荐工况）\n\n");
            for (int i = 0; i < opt.measures().size(); i++) {
                md.append(i + 1).append(". ").append(opt.measures().get(i)).append('\n');
            }
            md.append('\n');
        }

        if (!opt.syncRequirements().isEmpty()) {
            md.append("### 2.4 双机抬吊同步与管控要求\n\n");
            for (String r : opt.syncRequirements()) {
                md.append("- ").append(r).append('\n');
            }
            md.append('\n');
        }

        md.append("## 3. 安全管理要求\n\n");
        for (String r : com.lifting.domain.Policy.GENERAL_SAFETY_REQUIREMENTS) {
            md.append("- ").append(r).append('\n');
        }
        md.append('\n');

        // 初核暴露的问题（as-is 推荐）作为对照
        PlanOption asIs = rec.asIsRecommended();
        if (asIs != null && asIs.hasFailure()) {
            md.append("## 4. 口述原始工况初核问题（整改前对照）\n\n");
            md.append("按技术员最初口述参数直接复核，").append(asIs.title()).append(" 存在以下不合格项：\n\n");
            asIs.checks().stream().filter(Check::failed).forEach(c ->
                    md.append("- ❌ **").append(c.title()).append("**：").append(c.message()).append('\n'));
            md.append('\n');
        }

        appendApprovalBlock(md, plan);
        return md.toString();
    }

    private static void appendApprovalBlock(StringBuilder md, LiftPlan plan) {
        md.append("## 5. 审批\n\n");
        md.append("| 角色 | 姓名 | 意见 | 时间 |\n|---|---|---|---|\n");
        String technician = "（技术员）";
        String director = "（技术负责人）";
        for (ApprovalEvent e : plan.events) {
            md.append("| ").append(e.role()).append(" | ").append(e.actor())
                    .append(" | ").append(e.action()).append(e.comment() == null || e.comment().isBlank() ? "" : "：" + e.comment())
                    .append(" | ").append(e.at()).append(" |\n");
            if ("技术员".equals(e.role())) {
                technician = e.actor();
            }
            if ("技术负责人".equals(e.role())) {
                director = e.actor();
            }
        }
        if (plan.events.stream().noneMatch(e -> "技术员".equals(e.role()))) {
            md.append("| 技术员（编制） | ").append(technician).append(" | 编制并提交 | |\n");
        }
        if (plan.status != PlanStatus.APPROVED) {
            md.append("| 技术负责人（审批） | ").append(director).append(" | □ 同意实施　□ 修改后重报　□ 驳回 | |\n");
        }
        md.append('\n');
        md.append("---\n");
        md.append("*本方案由吊装方案助手（本地替身模型 + 工程校核引擎）生成，所有计算均在公司内网/本机完成，"
                + "不依赖公网。方案须经技术负责人确认并结合厂家正式性能表、现场勘察与企业管理制度执行。*\n");
    }

    private static String num(double v) {
        if (v == Math.rint(v) && Math.abs(v) < 1e15) {
            return Long.toString((long) v);
        }
        return String.format(java.util.Locale.ROOT, "%.2f", v).replaceAll("\\.?0+$", "");
    }

    private static String pct(double ratio) {
        return String.format(java.util.Locale.ROOT, "%.1f%%", ratio * 100);
    }

    /** 当前时间戳（集中格式）。 */
    public static String now() {
        return LocalDateTime.now().format(TS);
    }

    public static List<String> noop() {
        return List.of();
    }
}
