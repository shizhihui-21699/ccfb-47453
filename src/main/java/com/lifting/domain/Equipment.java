package com.lifting.domain;

/** 被吊设备（口述要素结构化结果）。重量单位 t，尺寸单位 m。 */
public record Equipment(
        String name,
        double weightT,
        double lengthM,
        double widthM,
        double heightM,
        /** 重心沿吊点连线（X 轴）相对设备中心的偏移，偏向 +X（B 侧/东侧）为正，m。 */
        double cgOffsetXM
) {
    public Equipment(String name, double weightT, double lengthM, double widthM, double heightM) {
        this(name, weightT, lengthM, widthM, heightM, 0.0);
    }
}
