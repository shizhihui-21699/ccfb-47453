package com.lifting.engine;

import com.lifting.domain.Check;
import com.lifting.domain.CheckStatus;
import com.lifting.domain.Obstacle;
import com.lifting.domain.Policy;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 站位与障碍核查：把每台吊车的臂架投影简化为“站位 -> 吊钩”的水平线段，
 * 臂架中心线高度沿臂架直线变化；检查障碍物是否侵入臂架走廊并校核垂直净空。
 * 同时检查站位点本身与障碍的水平距离。
 */
public final class SiteConstraintChecker {

    private SiteConstraintChecker() {
    }

    /** 一条臂架水平投影段。 */
    public record Segment(
            String label,
            double fromX, double fromY,
            double toX, double toY,
            double boomLengthM,
            double radiusM,
            double pivotHeightM
    ) {
        public double length() {
            return Math.hypot(toX - fromX, toY - fromY);
        }

        /** 臂头（臂尖）距地面高度。 */
        public double tipHeightM() {
            double reach = Math.sqrt(Math.max(0, boomLengthM * boomLengthM - radiusM * radiusM));
            return pivotHeightM + reach;
        }
    }

    /** 单个障碍对某段的核查明细。 */
    public record Clearance(
            String segmentLabel, String obstacleName,
            double horizontalOffsetM, double alongStationM,
            double boomHeightAtObstacleM, double obstacleHeightM,
            double verticalClearanceM, CheckStatus status, String message
    ) {
        public Map<String, Object> toMap() {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("segment", segmentLabel);
            m.put("obstacle", obstacleName);
            m.put("horizontalOffsetM", round(horizontalOffsetM, 2));
            m.put("alongStationM", round(alongStationM, 2));
            m.put("boomHeightM", round(boomHeightAtObstacleM, 2));
            m.put("obstacleHeightM", obstacleHeightM);
            m.put("verticalClearanceM", round(verticalClearanceM, 2));
            m.put("status", status.name());
            m.put("message", message);
            return m;
        }
    }

    public static List<Check> check(List<Segment> segments, List<Obstacle> obstacles) {
        List<Clearance> clearances = new ArrayList<>();
        CheckStatus worst = CheckStatus.PASS;
        List<String> messages = new ArrayList<>();

        if (obstacles == null || obstacles.isEmpty()) {
            return List.of(new Check("site", "站位与场地障碍核查", CheckStatus.INFO,
                    "未提供障碍物清单，按场地勘察无明显障碍处理；作业前仍需现场复核回转半径内管线与建构筑物"));
        }

        for (Segment seg : segments) {
            double segLen = seg.length();
            for (Obstacle ob : obstacles) {
                double[] proj = project(ob.x(), ob.y(), seg.fromX(), seg.fromY(), seg.toX(), seg.toY());
                double offset = proj[0];      // 点到线段所在直线的垂直距离
                double along = proj[1];       // 投影点距起点（站位）的参数长度
                double corridor = Policy.BOOM_CORRIDOR_HALF_WIDTH_M + ob.radiusM();

                // 站位点与障碍距离（支腿/车身区域）
                double standDist = Math.hypot(ob.x() - seg.fromX(), ob.y() - seg.fromY());
                if (standDist < ob.radiusM() + 2.0) {
                    worst = CheckStatus.FAIL;
                    String msg = String.format("%s：障碍 %s 距站位仅 %.1fm，侵入吊车支腿/车身布置区，必须调整站位或清除障碍",
                            seg.label(), ob.name(), standDist);
                    messages.add(msg);
                    clearances.add(new Clearance(seg.label(), ob.name(), standDist, 0,
                            seg.pivotHeightM(), ob.heightM(), -1, CheckStatus.FAIL, msg));
                    continue;
                }

                if (offset > corridor) {
                    // 在走廊外，仅记录最小水平距离信息
                    double boomH = boomHeightAt(seg, Math.min(along, segLen));
                    double vc = boomH - ob.heightM();
                    String msg = String.format("%s：%s 距臂架中心线水平 %.1fm（走廊半宽 %.1fm），不侵入；该处臂架高约 %.1fm，障碍高 %.1fm",
                            seg.label(), ob.name(), offset, corridor, boomH, ob.heightM());
                    messages.add(msg);
                    clearances.add(new Clearance(seg.label(), ob.name(), offset, along,
                            boomH, ob.heightM(), vc, CheckStatus.PASS, msg));
                    continue;
                }

                double station = Math.max(0, Math.min(along, seg.radiusM()));
                double boomH = boomHeightAt(seg, station);
                double vc = boomH - ob.heightM();
                CheckStatus st;
                String msg;
                if (vc < 0) {
                    st = CheckStatus.FAIL;
                    worst = CheckStatus.FAIL;
                    msg = String.format("%s：%s（高%.1fm）侵入臂架走廊且臂架在该位置高度仅%.1fm，垂直净空 %.1fm，会碰撞，必须改站位/改工况或迁改障碍",
                            seg.label(), ob.name(), ob.heightM(), boomH, vc);
                } else if (vc < Policy.BOOM_VERTICAL_CLEARANCE_M) {
                    st = CheckStatus.WARN;
                    worst = CheckStatus.worst(worst, CheckStatus.WARN);
                    msg = String.format("%s：%s 位于臂架走廊内，垂直净空仅 %.2fm（要求≥%.1fm），需调整臂长/幅度或采取防护",
                            seg.label(), ob.name(), vc, Policy.BOOM_VERTICAL_CLEARANCE_M);
                } else {
                    st = CheckStatus.PASS;
                    msg = String.format("%s：%s 位于臂架走廊边缘，垂直净空 %.1fm ≥ %.1fm，满足安全距离",
                            seg.label(), ob.name(), vc, Policy.BOOM_VERTICAL_CLEARANCE_M);
                }
                messages.add(msg);
                clearances.add(new Clearance(seg.label(), ob.name(), offset, along, boomH, ob.heightM(), vc, st, msg));
            }
        }

        Map<String, Object> metrics = new LinkedHashMap<>();
        metrics.put("clearances", clearances.stream().map(Clearance::toMap).toList());
        Check check = new Check("site", "站位与场地障碍核查", worst,
                String.join("；", messages), metrics);
        return List.of(check);
    }

    /** 障碍点到线段投影：返回 [垂直距离, 投影点距起点长度]。 */
    private static double[] project(double px, double py, double x1, double y1, double x2, double y2) {
        double dx = x2 - x1;
        double dy = y2 - y1;
        double len2 = dx * dx + dy * dy;
        double t = len2 == 0 ? 0 : ((px - x1) * dx + (py - y1) * dy) / len2;
        double tc = Math.max(0, Math.min(1, t));
        double qx = x1 + tc * dx;
        double qy = y1 + tc * dy;
        double offset = Math.hypot(px - qx, py - qy);
        double along = tc * Math.sqrt(len2);
        return new double[]{offset, along};
    }

    /** 臂架直线模型在距铰点水平 station 处的高度。 */
    private static double boomHeightAt(Segment seg, double station) {
        double reach = Math.sqrt(Math.max(0, seg.boomLengthM() * seg.boomLengthM() - seg.radiusM() * seg.radiusM()));
        double tipH = seg.pivotHeightM() + reach;
        double ratio = seg.radiusM() > 1e-9 ? Math.max(0, Math.min(1, station / seg.radiusM())) : 1;
        return seg.pivotHeightM() + (tipH - seg.pivotHeightM()) * ratio;
    }

    private static double round(double v, int digits) {
        double f = Math.pow(10, digits);
        return Math.round(v * f) / f;
    }
}
