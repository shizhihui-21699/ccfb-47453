package com.lifting.domain;

import java.util.List;

/** 场地情况：地基承载力特征值 kPa、地面类型、障碍物清单与备注。 */
public record SiteInfo(
        double groundBearingKpa,
        String groundType,
        List<Obstacle> obstacles,
        String note
) {
    public SiteInfo(double groundBearingKpa, String groundType, List<Obstacle> obstacles) {
        this(groundBearingKpa, groundType, obstacles, null);
    }
}
