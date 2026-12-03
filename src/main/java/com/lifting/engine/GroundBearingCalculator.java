package com.lifting.engine;

import com.lifting.domain.Check;
import com.lifting.domain.CheckStatus;
import com.lifting.domain.Crane;
import com.lifting.domain.EquipmentCatalog;
import com.lifting.domain.Pad;
import com.lifting.domain.Policy;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

/**
 * 支腿下地基承载力验算。
 *
 * <p>简化的四支腿刚性平台反力模型：支腿矩形半跨 hx（沿吊重方向）、hy（横向），
 * 整机自重 G 作用于支腿中心，吊重 Q 位于作业半径 R 处，对支腿平面产生力矩 M=φ·Q·R
 * （φ 为动力系数）。竖向合力 F=G+φ·Q。按线性反力分布，载荷侧最不利支腿反力
 * <pre>
 *   Rmax = F/4 + M·hx / Σ xi² = F/4 + M/(4·hx)
 * </pre>
 * 支腿垫板下平均接地压力 p = Rmax / (垫长 × 垫宽)（kPa = kN/m²），
 * 要求 p ≤ 地基承载力特征值 fak（kPa）。不满足时按所需面积选取标准垫板/路基箱。
 *
 * <p>该模型用于方案阶段的快速校核与垫板选型；详细设计应按支腿厂家反力表、
 * 地基处理与扩散计算复核。
 */
public final class GroundBearingCalculator {

    private GroundBearingCalculator() {
    }

    /** 地基验算结果。 */
    public record Result(
            String label,
            String craneId,
            double craneWeightT,
            double liftedMassT,
            double radiusM,
            double dynamicFactor,
            double totalForceKn,
            double momentKnM,
            double maxReactionKn,
            double padLengthM,
            double padWidthM,
            double padAreaM2,
            double pressureKpa,
            double bearingKpa,
            double utilization,
            double requiredPadAreaM2,
            String suggestedPadId,
            String suggestedPadName,
            double designedPressureKpa,
            CheckStatus status,
            String message
    ) {
        public Check toCheck() {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("craneId", craneId);
            m.put("craneWeightT", round(craneWeightT, 1));
            m.put("liftedMassT", round(liftedMassT, 1));
            m.put("radiusM", radiusM);
            m.put("maxOutriggerReactionKn", round(maxReactionKn, 1));
            m.put("padLengthM", padLengthM);
            m.put("padWidthM", padWidthM);
            m.put("padAreaM2", round(padAreaM2, 2));
            m.put("pressureKpa", round(pressureKpa, 1));
            m.put("bearingKpa", bearingKpa);
            m.put("utilization", round(utilization, 3));
            m.put("requiredPadAreaM2", round(requiredPadAreaM2, 2));
            if (suggestedPadId != null) {
                m.put("suggestedPadId", suggestedPadId);
                m.put("suggestedPadName", suggestedPadName);
                m.put("designedPressureKpa", round(designedPressureKpa, 1));
            }
            return new Check("ground_" + label, "支腿地基承载力验算 · " + label, status, message, m);
        }
    }

    /**
     * 按给定垫板尺寸验算。
     *
     * @param designPads true 时若原垫板不满足，自动选取目录中最小合格垫板并给出设计后压力
     */
    public static Result evaluate(String label, Crane crane, double bearingKpa,
                                  double padLengthM, double padWidthM,
                                  double liftedMassT, double radiusM,
                                  EquipmentCatalog catalog, boolean designPads) {
        double gKn = crane.operatingWeightT() * Policy.G;
        double qKn = liftedMassT * Policy.G;
        double qDyn = Policy.DYNAMIC_FACTOR * qKn;
        double force = gKn + qDyn;
        double moment = qDyn * radiusM;
        double hx = crane.outriggerHalfXm();

        double rMax = force / 4.0 + moment / (4.0 * hx);
        double area = padLengthM * padWidthM;
        double pressure = rMax / area;
        double util = pressure / bearingKpa;
        double requiredArea = rMax / bearingKpa;

        CheckStatus status;
        String message;
        String suggestedId = null;
        String suggestedName = null;
        double designedPressure = pressure;

        if (util > 1.0 + 1e-9) {
            status = CheckStatus.FAIL;
            message = String.format(
                    "%s：最不利支腿反力 %.0fkN，垫板面积 %.2fm²，接地压力 %.0fkPa > 地基承载力 %.0fkPa（利用率 %.0f%%），不满足",
                    label, rMax, area, pressure, bearingKpa, util * 100);
            if (catalog != null) {
                Optional<Pad> pad = catalog.smallestPad(requiredArea);
                if (pad.isPresent()) {
                    Pad p = pad.get();
                    suggestedId = p.id();
                    suggestedName = p.name();
                    designedPressure = rMax / p.areaM2();
                    message += String.format("；建议改用 %s（面积 %.2fm²），复核压力 %.0fkPa（利用率 %.0f%%）",
                            p.name(), p.areaM2(), designedPressure, designedPressure / bearingKpa * 100);
                    if (designPads) {
                        // 设计采用建议垫板：以设计后参数作为该侧最终验算结果
                        double dUtil = designedPressure / bearingKpa;
                        CheckStatus dStatus = dUtil > 1.0 + 1e-9 ? CheckStatus.FAIL
                                : dUtil > Policy.GROUND_UTIL_WARN ? CheckStatus.WARN : CheckStatus.PASS;
                        String designedMessage = String.format(
                                "%s：原垫板 %.1f×%.1fm（%.2fm²）接地压力 %.0fkPa > 承载力 %.0fkPa 不满足；"
                                        + "改用 %s（面积 %.2fm²）后，最不利支腿反力 %.0fkN、接地压力 %.0fkPa ≤ %.0fkPa（利用率 %.0f%%），%s",
                                label, padLengthM, padWidthM, area, pressure, bearingKpa,
                                p.name(), p.areaM2(), rMax, designedPressure, bearingKpa, dUtil * 100,
                                dStatus == CheckStatus.PASS ? "验算满足"
                                        : dStatus == CheckStatus.WARN ? "验算满足但裕度偏小，宜加强观测" : "仍不满足");
                        return new Result(label, crane.id(), crane.operatingWeightT(), liftedMassT, radiusM,
                                Policy.DYNAMIC_FACTOR, force, moment, rMax, p.lengthM(), p.widthM(),
                                p.areaM2(), designedPressure, bearingKpa, dUtil, requiredArea,
                                suggestedId, suggestedName, designedPressure, dStatus, designedMessage);
                    }
                } else {
                    message += "；标准垫板目录中无足够面积规格，需采用路基箱/地基处理";
                }
            }
        } else if (util > Policy.GROUND_UTIL_WARN) {
            status = CheckStatus.WARN;
            message = String.format(
                    "%s：接地压力 %.0fkPa ≤ 承载力 %.0fkPa，但利用率 %.0f%% 接近限值，建议增大垫板或铺设路基箱并加强沉降观测",
                    label, pressure, bearingKpa, util * 100);
        } else {
            status = CheckStatus.PASS;
            message = String.format(
                    "%s：最不利支腿反力 %.0fkN，垫板 %.1f×%.1fm（%.2fm²），接地压力 %.0fkPa ≤ 承载力 %.0fkPa（利用率 %.0f%%）满足",
                    label, rMax, padLengthM, padWidthM, area, pressure, bearingKpa, util * 100);
        }

        return new Result(label, crane.id(), crane.operatingWeightT(), liftedMassT, radiusM,
                Policy.DYNAMIC_FACTOR, force, moment, rMax, padLengthM, padWidthM, area,
                pressure, bearingKpa, util, requiredArea, suggestedId, suggestedName,
                designedPressure, status, message);
    }

    static double round(double v, int digits) {
        double f = Math.pow(10, digits);
        return Math.round(v * f) / f;
    }
}
