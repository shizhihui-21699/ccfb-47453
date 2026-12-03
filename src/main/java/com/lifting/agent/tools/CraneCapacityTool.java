package com.lifting.agent.tools;

import com.lifting.agent.Tool;
import com.lifting.domain.Crane;
import com.lifting.domain.EquipmentCatalog;
import com.lifting.engine.LoadChartService;
import com.lifting.json.Json;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 起重性能工具：按作业半径（可选吊车、可选所需臂头高度）查询各吊车不同臂长下的
 * 额定起重量（性能表插值）与臂架几何。这是题目中“模型调用起重性能工具推荐方案”的核心工具。
 */
public class CraneCapacityTool implements Tool {

    private final EquipmentCatalog catalog;

    public CraneCapacityTool(EquipmentCatalog catalog) {
        this.catalog = catalog;
    }

    @Override
    public String name() {
        return "crane_capacity";
    }

    @Override
    public String description() {
        return "查询起重性能表：给定作业半径R(m)，返回各吊车在不同臂长L(m)下的额定起重量(t，表内线性插值)、"
                + "臂架角度与臂头高度；可选 craneId 限定吊车，可选 requiredTipHeightM 按所需臂头高度过滤可行臂长。"
                + "参数: {\"radiusM\": 10, \"craneId\": \"XCA220\"(可选), \"requiredTipHeightM\": 24(可选)}";
    }

    @Override
    public Map<String, Object> parameterSchema() {
        return Map.of(
                "type", "object",
                "properties", Map.of(
                        "radiusM", Map.of("type", "number", "description", "作业半径 m"),
                        "craneId", Map.of("type", "string", "description", "吊车编号，省略则查全部吊车"),
                        "requiredTipHeightM", Map.of("type", "number", "description", "臂头需达到的距地高度 m，提供后只返回几何可行工况")),
                "required", List.of("radiusM"));
    }

    @Override
    public Object execute(Map<String, Object> args) {
        double radius = Json.dbl(args, "radiusM", Double.NaN);
        if (Double.isNaN(radius) || radius <= 0) {
            throw new IllegalArgumentException("radiusM 必须为正数");
        }
        String craneId = Json.str(args, "craneId");
        Double requiredHeight = args.get("requiredTipHeightM") == null
                ? null : Json.dbl(args, "requiredTipHeightM");

        List<LoadChartService.BoomConfig> configs;
        if (craneId != null && !craneId.isBlank()) {
            Crane crane = catalog.crane(craneId);
            configs = requiredHeight != null
                    ? LoadChartService.feasibleConfigs(crane, radius, requiredHeight)
                    : LoadChartService.allConfigsAtRadius(List.of(crane), radius);
        } else if (requiredHeight != null) {
            configs = new ArrayList<>();
            for (Crane c : catalog.cranes()) {
                configs.addAll(LoadChartService.feasibleConfigs(c, radius, requiredHeight));
            }
            configs.sort(java.util.Comparator.comparing(LoadChartService.BoomConfig::craneId)
                    .thenComparingDouble(LoadChartService.BoomConfig::boomLengthM));
        } else {
            configs = LoadChartService.allConfigsAtRadius(catalog.cranes(), radius);
        }

        List<Map<String, Object>> rows = new ArrayList<>();
        for (LoadChartService.BoomConfig c : configs) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("craneId", c.craneId());
            row.put("craneName", c.craneName());
            row.put("boomLengthM", c.boomLengthM());
            row.put("radiusM", c.radiusM());
            row.put("ratedCapacityT", round(c.ratedCapacityT(), 2));
            row.put("boomAngleDeg", round(c.boomAngleDeg(), 1));
            row.put("tipHeightM", round(c.tipHeightM(), 2));
            rows.add(row);
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("tool", name());
        out.put("radiusM", radius);
        out.put("count", rows.size());
        out.put("configs", rows);
        out.put("note", "额定起重量为示例性能表插值结果；实际作业必须以厂家最新性能表为准");
        return out;
    }

    private static double round(double v, int digits) {
        double f = Math.pow(10, digits);
        return Math.round(v * f) / f;
    }
}
