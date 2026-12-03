package com.lifting.plan;

import com.lifting.domain.ApprovalEvent;
import com.lifting.domain.LiftPlan;
import com.lifting.domain.PlanStatus;
import com.lifting.domain.Recommendation;
import com.lifting.report.ReportRenderer;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 方案生命周期与审批工作流：创建（草稿）→ 技术员提交 → 技术负责人批准/驳回。
 * 所有状态迁移做守卫并落盘，同时导出 Markdown 方案书。
 */
public class PlanService {

    private final PlanRepository repository;
    private final Path reportsDir;
    private final AtomicInteger sequence = new AtomicInteger(0);

    public PlanService(Path homeDir) {
        this.repository = new PlanRepository(homeDir);
        this.reportsDir = homeDir.resolve("reports");
        try {
            Files.createDirectories(reportsDir);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public PlanRepository repository() {
        return repository;
    }

    /** 由 Agent 结果创建草稿方案并导出报告。 */
    public LiftPlan create(String title, String scenarioId,
                           com.lifting.domain.LiftRequest request, Recommendation recommendation,
                           String technician) {
        String ts = ReportRenderer.now();
        String id = "PLAN-" + ts.replaceAll("[-: ]", "").substring(0, 14)
                + "-" + String.format("%03d", sequence.incrementAndGet());
        LiftPlan plan = new LiftPlan(id, title, scenarioId, ts, request, recommendation);
        plan.addEvent(new ApprovalEvent(technician == null ? "技术员" : technician,
                "技术员", "CREATE", "口述需求解析并由助手生成推荐方案（含全部校核）", ts));
        writeReport(plan);
        repository.save(plan);
        return plan;
    }

    public LiftPlan submit(String id, String actor) {
        LiftPlan plan = require(id);
        if (plan.status != PlanStatus.DRAFT && plan.status != PlanStatus.REJECTED) {
            throw new IllegalStateException("当前状态 " + plan.status.chinese() + " 不允许提交（仅草稿/驳回可提交）");
        }
        String ts = ReportRenderer.now();
        plan.status = PlanStatus.SUBMITTED;
        plan.addEvent(new ApprovalEvent(actor == null ? "技术员" : actor, "技术员",
                "SUBMIT", "提交技术负责人确认", ts));
        writeReport(plan);
        repository.save(plan);
        return plan;
    }

    public LiftPlan approve(String id, String director, String comment) {
        return decide(id, director, "技术负责人", "APPROVE", PlanStatus.APPROVED,
                comment == null || comment.isBlank() ? "同意按本方案组织施工，落实各项措施后实施" : comment);
    }

    public LiftPlan reject(String id, String director, String comment) {
        return decide(id, director, "技术负责人", "REJECT", PlanStatus.REJECTED,
                comment == null || comment.isBlank() ? "方案需补充校核/调整后重新提交" : comment);
    }

    private LiftPlan decide(String id, String actor, String role, String action,
                            PlanStatus target, String comment) {
        LiftPlan plan = require(id);
        if (plan.status != PlanStatus.SUBMITTED) {
            throw new IllegalStateException("仅“待技术负责人确认”状态的方案可审批，当前为 " + plan.status.chinese());
        }
        String ts = ReportRenderer.now();
        plan.status = target;
        plan.addEvent(new ApprovalEvent(actor == null ? "技术负责人" : actor, role, action, comment, ts));
        writeReport(plan);
        repository.save(plan);
        return plan;
    }

    public LiftPlan require(String id) {
        return repository.find(id)
                .orElseThrow(() -> new IllegalArgumentException("方案不存在: " + id));
    }

    public List<LiftPlan> list() {
        return repository.all();
    }

    /** 重新渲染并写入 Markdown 报告，回填 reportFile。 */
    public Path writeReport(LiftPlan plan) {
        String md = ReportRenderer.markdown(plan);
        Path file = reportsDir.resolve(plan.id + ".md");
        try {
            Files.writeString(file, md, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException("写入方案报告失败: " + file, e);
        }
        plan.reportFile = file.toAbsolutePath().toString();
        return file;
    }

    public Path reportsDir() {
        return reportsDir;
    }
}
