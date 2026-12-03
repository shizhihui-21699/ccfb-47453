package com.lifting.domain;

/**
 * 吊车候选站位（单机工况）。坐标为现场平面坐标 m。
 * 垫板尺寸/支腿半跨/地基承载力为空时回退到吊车默认值或场地值。
 */
public record Stand(
        String id,
        String label,
        double x,
        double y,
        Double bearingKpa,
        Double padLengthM,
        Double padWidthM,
        Double outriggerHalfXm,
        Double outriggerHalfYm
) {
    public double bearingKpaOrDefault(double siteBearing) {
        return bearingKpa != null ? bearingKpa : siteBearing;
    }

    public double padLengthOrDefault(double craneDefault) {
        return padLengthM != null ? padLengthM : craneDefault;
    }

    public double padWidthOrDefault(double craneDefault) {
        return padWidthM != null ? padWidthM : craneDefault;
    }

    public double halfXOrDefault(double craneDefault) {
        return outriggerHalfXm != null ? outriggerHalfXm : craneDefault;
    }

    public double halfYOrDefault(double craneDefault) {
        return outriggerHalfYm != null ? outriggerHalfYm : craneDefault;
    }
}
