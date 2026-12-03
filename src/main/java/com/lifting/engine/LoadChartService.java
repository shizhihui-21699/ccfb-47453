package com.lifting.engine;

import com.lifting.domain.BoomChart;
import com.lifting.domain.Crane;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * 起重性能工具的核心服务：按吊车 / 臂长 / 作业半径查询额定起重量（表内线性插值），
 * 并结合臂架几何（臂长、半径、所需臂头高度）筛选可行臂长工况。
 *
 * <p>这是“模型调用起重性能工具”背后的领域服务；agent 层的 {@code crane_capacity} 工具
 * 与方案推荐器都调用本类，保证模型查询与方案核算使用同一份性能数据与同一套算法。
 */
public final class LoadChartService {

    private LoadChartService() {
    }

    /** 一个可行臂长工况。 */
    public record BoomConfig(
            String craneId,
            String craneName,
            double boomLengthM,
            double radiusM,
            double ratedCapacityT,
            double boomAngleDeg,
            double tipHeightM
    ) {
    }

    /** 查询指定臂长/半径的额定起重量；臂长或半径不在表内返回 null。 */
    public static Double ratedCapacity(Crane crane, double boomLengthM, double radiusM) {
        BoomChart chart = crane.chartFor(boomLengthM);
        if (chart == null) {
            return null;
        }
        return chart.capacityAt(radiusM);
    }

    /**
     * 列出某吊车在给定半径下、所有满足臂头高度要求的臂长工况（按臂长升序，短臂优先）。
     *
     * @param requiredTipHeightGround 臂头需达到的距地面高度 m（含设备高、索具、吊钩、余量）
     */
    public static List<BoomConfig> feasibleConfigs(Crane crane, double radius, double requiredTipHeightGround) {
        double needReachAbovePivot = requiredTipHeightGround - crane.pivotHeightM();
        List<BoomConfig> out = new ArrayList<>();
        for (BoomChart chart : crane.charts()) {
            Double rated = chart.capacityAt(radius);
            if (rated == null) {
                continue; // 半径超出该臂长性能表范围
            }
            double boom = chart.boomLengthM();
            double horizontalReach = Math.sqrt(Math.max(0, boom * boom - radius * radius));
            double tipHeight = crane.pivotHeightM() + horizontalReach;
            if (horizontalReach + 1e-6 < needReachAbovePivot) {
                continue; // 臂长不够，臂头高度达不到
            }
            double angle = Math.toDegrees(Math.atan2(horizontalReach, radius));
            out.add(new BoomConfig(crane.id(), crane.name(), boom, radius, rated, angle, tipHeight));
        }
        out.sort(Comparator.comparingDouble(BoomConfig::boomLengthM));
        return out;
    }

    /** 取最短可行臂长工况（几何上最省、通常额定能力也最充裕）；无则 null。 */
    public static BoomConfig bestConfig(Crane crane, double radius, double requiredTipHeightGround) {
        List<BoomConfig> configs = feasibleConfigs(crane, radius, requiredTipHeightGround);
        return configs.isEmpty() ? null : configs.get(0);
    }

    /** 纯性能表查询：某半径下全部吊车全部臂长的额定值（供模型直接调用“起重性能工具”）。 */
    public static List<BoomConfig> allConfigsAtRadius(List<Crane> cranes, double radius) {
        List<BoomConfig> out = new ArrayList<>();
        for (Crane crane : cranes) {
            for (BoomChart chart : crane.charts()) {
                Double rated = chart.capacityAt(radius);
                if (rated == null) {
                    continue;
                }
                double boom = chart.boomLengthM();
                double reach = Math.sqrt(Math.max(0, boom * boom - radius * radius));
                double angle = Math.toDegrees(Math.atan2(reach, radius));
                out.add(new BoomConfig(crane.id(), crane.name(), boom, radius, rated, angle,
                        crane.pivotHeightM() + reach));
            }
        }
        out.sort(Comparator.comparing(BoomConfig::craneId).thenComparingDouble(BoomConfig::boomLengthM));
        return out;
    }
}
