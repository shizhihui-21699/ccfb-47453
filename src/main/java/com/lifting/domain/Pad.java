package com.lifting.domain;

/** 标准支腿垫板/路基箱规格。 */
public record Pad(String id, String name, double lengthM, double widthM) {
    public double areaM2() {
        return lengthM * widthM;
    }
}
