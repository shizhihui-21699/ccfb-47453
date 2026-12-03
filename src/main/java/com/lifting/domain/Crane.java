package com.lifting.domain;

import java.util.List;

/**
 * 吊车及其起重性能表、整机与支腿几何参数（演示数据，来源 data/cranes.json）。
 *
 * @param operatingWeightT 整机自重（含配重，t），用于支腿反力计算
 * @param pivotHeightM     臂架铰点（臂根）距地面高度 m
 * @param outriggerHalfXm  支腿纵向（沿臂架方向）半跨 m
 * @param outriggerHalfYm  支腿横向半跨 m
 */
public record Crane(
        String id,
        String name,
        String type,
        double operatingWeightT,
        double pivotHeightM,
        double outriggerHalfXm,
        double outriggerHalfYm,
        double defaultPadLengthM,
        double defaultPadWidthM,
        List<BoomChart> charts
) {
    public BoomChart chartFor(double boomLengthM) {
        for (BoomChart c : charts) {
            if (Math.abs(c.boomLengthM() - boomLengthM) < 1e-6) {
                return c;
            }
        }
        return null;
    }

    public double maxRatedCapacityT() {
        return charts.stream()
                .flatMap(c -> c.rows().stream())
                .mapToDouble(RadiusCapacity::capacityT)
                .max().orElse(0);
    }
}
