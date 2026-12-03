package com.lifting.domain;

/**
 * 吊索配置。角度字段三种给法任选（优先级：angleFromVerticalDeg &gt; includedAngleDeg &gt; 几何尺寸推算）：
 * <ul>
 *   <li>{@code includedAngleDeg}：两支索在吊钩处的夹角 α（吊索夹角），单肢与竖直方向夹角 θ=α/2；</li>
 *   <li>{@code angleFromVerticalDeg}：单肢与竖直方向夹角 θ；</li>
 *   <li>几何推算：2 肢给 {@code spanM}（两吊点间距）+ {@code slingLengthM}（单肢长）；
 *       4 肢给 {@code lugSpanXM}/{@code lugSpanYM}（吊点矩形）+ {@code slingLengthM}。</li>
 * </ul>
 * {@code wllPerLegT} 为单肢吊索额定载荷（WLL，t）。
 */
public record SlingSpec(
        String kind,
        int legCount,
        Double includedAngleDeg,
        Double angleFromVerticalDeg,
        Double slingLengthM,
        Double spanM,
        Double lugSpanXM,
        Double lugSpanYM,
        double wllPerLegT
) {
    public SlingSpec withResolved(double newIncludedAngleDeg, double newWllPerLegT) {
        return new SlingSpec(kind, legCount, newIncludedAngleDeg, null,
                slingLengthM, spanM, lugSpanXM, lugSpanYM, newWllPerLegT);
    }
}
