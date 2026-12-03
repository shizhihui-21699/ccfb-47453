package com.lifting.domain;

/**
 * 方案中一台吊车（双机时为一侧）的选型与工况复核数据。
 * 坐标同时用于场地障碍走廊核查；地基字段为该侧实际采用的垫板/承载力。
 */
public record CraneSelection(
        String legLabel,
        String craneId,
        String craneName,
        double boomLengthM,
        double radiusM,
        double ratedCapacityT,
        double liftedMassT,
        double loadRatio,
        double policyLimit,
        double boomAngleDeg,
        double tipHeightM,
        double shareFraction,
        double standX,
        double standY,
        double hookX,
        double hookY,
        double bearingKpa,
        double padLengthM,
        double padWidthM,
        double outriggerHalfXm,
        double outriggerHalfYm,
        double craneWeightT,
        double pivotHeightM
) {
    public double padAreaM2() {
        return padLengthM * padWidthM;
    }
}
