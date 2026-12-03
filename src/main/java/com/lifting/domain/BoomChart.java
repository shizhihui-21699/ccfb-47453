package com.lifting.domain;

import java.util.ArrayList;
import java.util.List;

/**
 * 某一臂长下的起重性能表（半径-额定起重量行，按半径升序）。
 * 额定起重量为该工况下允许吊起的总质量（含吊钩/索具，具体以厂家表注为准）。
 */
public record BoomChart(double boomLengthM, List<RadiusCapacity> rows) {

    /**
     * 线性插值取额定起重量；半径超出表范围返回 null（该工况不允许）。
     * 查表点精确命中时直接返回表值。
     */
    public Double capacityAt(double radius) {
        if (rows == null || rows.isEmpty()) {
            return null;
        }
        List<RadiusCapacity> r = rows;
        if (radius < r.get(0).radiusM() - 1e-9 || radius > r.get(r.size() - 1).radiusM() + 1e-9) {
            return null;
        }
        for (int i = 0; i < r.size(); i++) {
            RadiusCapacity cur = r.get(i);
            if (Math.abs(cur.radiusM() - radius) < 1e-6) {
                return cur.capacityT();
            }
            if (i + 1 < r.size()) {
                RadiusCapacity next = r.get(i + 1);
                if (radius > cur.radiusM() && radius < next.radiusM()) {
                    double t = (radius - cur.radiusM()) / (next.radiusM() - cur.radiusM());
                    return cur.capacityT() + t * (next.capacityT() - cur.capacityT());
                }
            }
        }
        return r.get(r.size() - 1).capacityT();
    }

    public double minRadius() {
        return rows.get(0).radiusM();
    }

    public double maxRadius() {
        return rows.get(rows.size() - 1).radiusM();
    }

    /** 便于从 JSON 构造的可变构建器。 */
    public static Builder builder(double boomLengthM) {
        return new Builder(boomLengthM);
    }

    public static final class Builder {
        private final double boomLengthM;
        private final List<RadiusCapacity> rows = new ArrayList<>();

        private Builder(double boomLengthM) {
            this.boomLengthM = boomLengthM;
        }

        public Builder row(double radius, double capacity) {
            rows.add(new RadiusCapacity(radius, capacity));
            return this;
        }

        public BoomChart build() {
            return new BoomChart(boomLengthM, List.copyOf(rows));
        }
    }
}
