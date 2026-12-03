package com.lifting.domain;

/** 方案审批状态机：DRAFT -> SUBMITTED -> APPROVED / REJECTED（REJECTED 后可修改重新提交）。 */
public enum PlanStatus {
    DRAFT("草稿"),
    SUBMITTED("待技术负责人确认"),
    APPROVED("已批准"),
    REJECTED("已驳回");

    private final String chinese;

    PlanStatus(String chinese) {
        this.chinese = chinese;
    }

    public String chinese() {
        return chinese;
    }
}
