package com.lifting.domain;

/** 场地障碍物（配电箱、管廊、建筑构件等）。坐标为平面坐标 m，heightM 为顶部高度 m。 */
public record Obstacle(
        String id,
        String name,
        double x,
        double y,
        double heightM,
        double radiusM
) {
}
