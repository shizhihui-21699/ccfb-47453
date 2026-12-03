package com.lifting.domain;

import java.util.List;

/**
 * 推荐结果：asIsOptions 为按口述原始参数的复核候选（暴露问题），
 * designedOptions 为完成索具/垫板工程设计后的候选（可直接形成方案）。
 * recommended 为 designedOptions 中排序最优者。
 */
public record Recommendation(
        LiftRequest request,
        List<PlanOption> asIsOptions,
        List<PlanOption> designedOptions,
        PlanOption asIsRecommended,
        PlanOption recommended,
        List<String> diagnostics
) {
    public PlanOption finalized() {
        return recommended;
    }
}
