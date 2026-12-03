package com.lifting.domain;

/** 审批流事件（提交/批准/驳回），actor 为操作人，role 如“技术员”“技术负责人”。 */
public record ApprovalEvent(
        String actor,
        String role,
        String action,
        String comment,
        String at
) {
}
