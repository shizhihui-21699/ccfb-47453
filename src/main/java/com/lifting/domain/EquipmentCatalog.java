package com.lifting.domain;

import java.util.List;
import java.util.Optional;

/** 设备目录：吊车性能表 + 索具目录 + 垫板目录。 */
public record EquipmentCatalog(List<Crane> cranes, List<Sling> slings, List<Pad> pads) {

    public Crane crane(String id) {
        return cranes.stream()
                .filter(c -> c.id().equalsIgnoreCase(id))
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException("未知吊车: " + id));
    }

    public Optional<Crane> findCrane(String id) {
        return cranes.stream().filter(c -> c.id().equalsIgnoreCase(id)).findFirst();
    }

    /** 选择满足单肢承载力要求的最轻（WLL 最小）目录索具。 */
    public Optional<Sling> smallestSling(double requiredWllT) {
        return slings.stream()
                .filter(s -> s.wllPerLegT() + 1e-9 >= requiredWllT)
                .min(java.util.Comparator.comparingDouble(Sling::wllPerLegT));
    }

    /** 选择面积满足要求的最小标准垫板。 */
    public Optional<Pad> smallestPad(double requiredAreaM2) {
        return pads.stream()
                .filter(p -> p.areaM2() + 1e-9 >= requiredAreaM2)
                .min(java.util.Comparator.comparingDouble(Pad::areaM2));
    }
}
