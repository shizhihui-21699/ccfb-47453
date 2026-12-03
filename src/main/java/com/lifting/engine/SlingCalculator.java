package com.lifting.engine;

import com.lifting.domain.Check;
import com.lifting.domain.CheckStatus;
import com.lifting.domain.Policy;
import com.lifting.domain.SlingSpec;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 吊索受力计算。
 *
 * <p>核心关系（对称吊索）：设吊索夹角为 α（两支索在吊钩处夹角），单肢与竖直方向夹角 θ=α/2，
 * 总吊重 W（kN），肢数 n，则单肢拉力
 * <pre>
 *   T = W / (n · cos θ) = W / (n · cos(α/2))
 * </pre>
 * 夹角 α 越大，cos(α/2) 越小，单肢受力越大：α=60° 时相对垂直分肢放大 1/cos30≈1.155；
 * α=90° 放大 1.414；α=120° 放大 2.0。本类同时支持由索长/吊点间距几何反算夹角。
 */
public final class SlingCalculator {

    private SlingCalculator() {
    }

    /** 一个吊装载荷（某台吊车承担的质量，t）。 */
    public record Load(String label, double massT) {
    }

    /** 单肢受力结果。 */
    public record LegResult(
            String label,
            double loadMassT,
            double totalForceKn,
            double perLegForceKn,
            double perLegEquivalentMassT,
            double wllPerLegT,
            double utilization,
            CheckStatus status
    ) {
    }

    /** 吊索验算完整结果。 */
    public record Evaluation(
            SlingSpec spec,
            double angleFromVerticalDeg,
            double includedAngleDeg,
            double verticalHeightM,
            List<LegResult> legs,
            CheckStatus status,
            List<String> messages
    ) {
        public double maxUtilization() {
            return legs.stream().mapToDouble(LegResult::utilization).max().orElse(0);
        }

        public Check toCheck() {
            Map<String, Object> metrics = new LinkedHashMap<>();
            metrics.put("angleFromVerticalDeg", round(angleFromVerticalDeg, 2));
            metrics.put("includedAngleDeg", round(includedAngleDeg, 2));
            metrics.put("angleRecommendedMaxDeg", Policy.SLING_ANGLE_RECOMMENDED_MAX_DEG);
            metrics.put("angleHardMaxDeg", Policy.SLING_ANGLE_HARD_MAX_DEG);
            metrics.put("verticalHeightM", round(verticalHeightM, 2));
            metrics.put("legCount", spec.legCount());
            metrics.put("wllPerLegT", spec.wllPerLegT());
            List<Map<String, Object>> legMaps = new ArrayList<>();
            for (LegResult l : legs) {
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("label", l.label());
                m.put("loadMassT", round(l.loadMassT, 2));
                m.put("perLegForceKn", round(l.perLegForceKn, 1));
                m.put("perLegEquivalentMassT", round(l.perLegEquivalentMassT, 2));
                m.put("utilization", round(l.utilization, 3));
                m.put("status", l.status().name());
                legMaps.add(m);
            }
            metrics.put("legs", legMaps);
            String msg = String.join("；", messages);
            return new Check("sling", "吊索夹角与单肢受力验算", status, msg, metrics);
        }
    }

    /** 由吊索配置推算几何角度与竖直高度。 */
    public static Geometry geometry(SlingSpec spec) {
        double theta;
        Double explicitTheta = spec.angleFromVerticalDeg();
        Double explicitIncluded = spec.includedAngleDeg();
        Double rh = null; // 单肢下端吊点相对吊钩投影的水平距离
        Double length = spec.slingLengthM();

        if (explicitTheta != null) {
            theta = explicitTheta;
        } else if (explicitIncluded != null) {
            theta = explicitIncluded / 2.0;
        } else {
            if (spec.lugSpanXM() != null) {
                double sy = spec.lugSpanYM() != null ? spec.lugSpanYM() : spec.lugSpanXM();
                rh = 0.5 * Math.hypot(spec.lugSpanXM(), sy);
            } else if (spec.spanM() != null) {
                rh = spec.spanM() / 2.0;
            } else {
                rh = 0.0;
            }
            if (length != null && length > 0 && rh >= 0 && rh <= length) {
                theta = Math.toDegrees(Math.asin(rh / length));
            } else {
                theta = 0.0;
            }
        }

        double thetaRad = Math.toRadians(theta);
        double included = 2.0 * theta;
        double verticalH;
        if (length != null && rh != null && rh <= length) {
            verticalH = Math.sqrt(Math.max(0, length * length - rh * rh));
        } else if (spec.spanM() != null && Math.abs(Math.tan(thetaRad)) > 1e-9) {
            verticalH = (spec.spanM() / 2.0) / Math.tan(thetaRad);
        } else if (spec.lugSpanXM() != null && Math.abs(Math.tan(thetaRad)) > 1e-9) {
            double sy = spec.lugSpanYM() != null ? spec.lugSpanYM() : spec.lugSpanXM();
            double rh2 = 0.5 * Math.hypot(spec.lugSpanXM(), sy);
            verticalH = rh2 / Math.tan(thetaRad);
        } else {
            verticalH = 2.0; // 缺几何信息时的保守估算
        }
        return new Geometry(theta, included, verticalH);
    }

    public record Geometry(double angleFromVerticalDeg, double includedAngleDeg, double verticalHeightM) {
    }

    /** 计算一组载荷下的吊索验算结果。 */
    public static Evaluation evaluate(SlingSpec spec, List<Load> loads) {
        Geometry g = geometry(spec);
        double thetaRad = Math.toRadians(g.angleFromVerticalDeg());
        double cosTheta = Math.cos(thetaRad);
        int n = Math.max(1, spec.legCount());
        double wll = spec.wllPerLegT();

        List<LegResult> legs = new ArrayList<>();
        List<String> messages = new ArrayList<>();
        CheckStatus overall = CheckStatus.PASS;

        boolean angleHardFail = g.includedAngleDeg > Policy.SLING_ANGLE_HARD_MAX_DEG + 1e-9;
        boolean angleWarn = g.includedAngleDeg > Policy.SLING_ANGLE_RECOMMENDED_MAX_DEG + 1e-9;
        if (angleHardFail) {
            overall = CheckStatus.FAIL;
            messages.add(String.format("吊索夹角 %.0f° 超过硬性限值 %.0f°，单肢受力随夹角急剧增大，严禁使用",
                    g.includedAngleDeg, Policy.SLING_ANGLE_HARD_MAX_DEG));
        } else if (angleWarn) {
            overall = CheckStatus.WARN;
            messages.add(String.format("吊索夹角 %.1f° 大于建议值 %.0f°，宜加长吊索或增设平衡梁将夹角控制在 %.0f° 以内",
                    g.includedAngleDeg, Policy.SLING_ANGLE_RECOMMENDED_MAX_DEG, Policy.SLING_ANGLE_RECOMMENDED_MAX_DEG));
        } else {
            messages.add(String.format("吊索夹角 %.1f°（单肢与竖直方向 %.1f°），不超过建议上限 %.0f°",
                    g.includedAngleDeg, g.angleFromVerticalDeg(), Policy.SLING_ANGLE_RECOMMENDED_MAX_DEG));
        }

        for (Load load : loads) {
            double totalKn = load.massT() * Policy.G;
            double perLegKn = totalKn / (n * cosTheta);
            double equivT = load.massT() / (n * cosTheta);
            double util = wll > 0 ? equivT / wll : Double.POSITIVE_INFINITY;
            CheckStatus st;
            if (util > 1.0 + 1e-9) {
                st = CheckStatus.FAIL;
                overall = CheckStatus.worst(overall, CheckStatus.FAIL);
                messages.add(String.format("%s：单肢受力 %.1fkN（约 %.1ft）> 单肢额定 %.0ft，利用率 %.0f%%，索具不满足",
                        load.label(), perLegKn, equivT, wll, util * 100));
            } else if (util > Policy.SLING_UTIL_WARN) {
                st = CheckStatus.WARN;
                overall = CheckStatus.worst(overall, CheckStatus.WARN);
                messages.add(String.format("%s：单肢利用率 %.0f%%（%.1ft/%.0ft），裕度偏小",
                        load.label(), util * 100, equivT, wll));
            } else {
                st = CheckStatus.PASS;
                messages.add(String.format("%s：单肢受力 %.1fkN（约 %.2ft），利用率 %.0f%%（%.2ft/%.0ft）满足",
                        load.label(), perLegKn, equivT, util * 100, equivT, wll));
            }
            legs.add(new LegResult(load.label(), load.massT(), totalKn, perLegKn, equivT, wll, util, st));
        }

        return new Evaluation(spec, g.angleFromVerticalDeg(), g.includedAngleDeg(),
                g.verticalHeightM(), List.copyOf(legs), overall, List.copyOf(messages));
    }

    /**
     * 给定夹角与肢数，计算单肢等效质量系数（相对总质量）：1/(n·cos(α/2))。
     * 供敏感性分析/报告使用。
     */
    public static double perLegMassFactor(double includedAngleDeg, int legCount) {
        double theta = Math.toRadians(includedAngleDeg / 2.0);
        return 1.0 / (Math.max(1, legCount) * Math.cos(theta));
    }

    static double round(double v, int digits) {
        double f = Math.pow(10, digits);
        return Math.round(v * f) / f;
    }
}
