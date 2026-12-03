package com.lifting.domain;

import java.util.List;

/**
 * 一个候选吊装方案（单机或一对双机）。
 *
 * @param designed   true 表示该方案的索具/垫板已按校核结论完成工程化设计（推荐方案）；
 *                   false 表示按口述原始参数直接复核（用于暴露问题）
 * @param feasible   所有硬性校核（FAIL）是否通过；WARN 不阻断
 * @param score      控制利用率最大值（负荷率/索具/地基），越小越优
 * @param costWeightT 选型成本代理指标：所用吊车整机自重之和，越小越经济（同级约束下优先小吊车）
 * @param measures   该方案相对口述原始条件采取的整改/设计措施
 * @param syncRequirements 双机同步等专项要求（单机为空）
 * @param resolvedSling 方案实际采用的吊索配置（designed 方案可能已改角/换索）
 */
public record PlanOption(
        PlanMode mode,
        String title,
        List<CraneSelection> selections,
        List<Check> checks,
        List<String> measures,
        List<String> syncRequirements,
        SlingSpec resolvedSling,
        boolean designed,
        boolean feasible,
        double score,
        double costWeightT
) {
    public boolean hasFailure() {
        return checks.stream().anyMatch(Check::failed);
    }

    public Check checkByCode(String codePrefix) {
        return checks.stream()
                .filter(c -> c.code().startsWith(codePrefix))
                .findFirst()
                .orElse(null);
    }
}
