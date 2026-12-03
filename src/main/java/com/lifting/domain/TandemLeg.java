package com.lifting.domain;

/**
 * 双机抬吊的一侧腿：站位 + 对应吊点 + 该侧作业半径（可由坐标推算，也可由口述直接给出）
 * + 载荷分配比例（为空时按重心与两吊点杠杆关系计算）。
 */
public record TandemLeg(
        String label,
        Stand stand,
        LiftPoint liftPoint,
        Double radiusM,
        Double shareFraction
) {
    public double radiusOr(double computed) {
        return radiusM != null ? radiusM : computed;
    }
}
