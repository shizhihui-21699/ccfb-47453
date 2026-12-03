package com.lifting.agent.tools;

import com.lifting.agent.Tool;
import com.lifting.domain.Crane;
import com.lifting.domain.EquipmentCatalog;
import com.lifting.engine.GroundBearingCalculator;
import com.lifting.json.Json;

import java.util.LinkedHashMap;
import java.util.Map;

/** 工具：支腿下地基承载力验算与垫板选型。 */
public class GroundBearingCheckTool implements Tool {

    private final EquipmentCatalog catalog;

    public GroundBearingCheckTool(EquipmentCatalog catalog) {
        this.catalog = catalog;
    }

    @Override
    public String name() {
        return "ground_bearing_check";
    }

    @Override
    public String description() {
        return "按四支腿反力模型计算最不利支腿反力与垫板接地压力，对比地基承载力特征值(kPa)，"
                + "不满足时给出标准垫板/路基箱选型。参数: {\"craneId\":\"XCA220\",\"bearingKpa\":90,"
                + "\"padLengthM\":2,\"padWidthM\":2,\"liftedMassT\":55.6,\"radiusM\":7,\"designPads\":true}";
    }

    @Override
    public Object execute(Map<String, Object> args) {
        String craneId = Json.str(args, "craneId");
        Crane crane = catalog.crane(craneId);
        double bearing = Json.dbl(args, "bearingKpa", 0);
        double padL = Json.dbl(args, "padLengthM", crane.defaultPadLengthM());
        double padW = Json.dbl(args, "padWidthM", crane.defaultPadWidthM());
        double lifted = Json.dbl(args, "liftedMassT", 0);
        double radius = Json.dbl(args, "radiusM", 0);
        boolean designPads = Json.bool(args, "designPads", true);
        String label = Json.str(args, "label") == null ? craneId : Json.str(args, "label");

        GroundBearingCalculator.Result r = GroundBearingCalculator.evaluate(
                label, crane, bearing, padL, padW, lifted, radius, catalog, designPads);

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("status", r.status().name());
        out.put("maxReactionKn", round(r.maxReactionKn(), 1));
        out.put("pressureKpa", round(r.pressureKpa(), 1));
        out.put("bearingKpa", bearing);
        out.put("utilization", round(r.utilization(), 3));
        out.put("requiredPadAreaM2", round(r.requiredPadAreaM2(), 2));
        out.put("suggestedPadId", r.suggestedPadId());
        out.put("suggestedPadName", r.suggestedPadName());
        out.put("designedPressureKpa", r.designedPressureKpa());
        out.put("check", r.toCheck().metrics().isEmpty() ? null : com.lifting.domain.DomainMaps.checkToMap(r.toCheck()));
        return out;
    }

    private static double round(double v, int digits) {
        double f = Math.pow(10, digits);
        return Math.round(v * f) / f;
    }
}
