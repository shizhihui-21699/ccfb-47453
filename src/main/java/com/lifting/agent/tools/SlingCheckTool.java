package com.lifting.agent.tools;

import com.lifting.agent.Tool;
import com.lifting.domain.DomainMaps;
import com.lifting.domain.SlingSpec;
import com.lifting.engine.SlingCalculator;
import com.lifting.json.Json;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 工具：吊索夹角与单肢受力验算（夹角越大单肢受力越大）。 */
public class SlingCheckTool implements Tool {

    @Override
    public String name() {
        return "sling_check";
    }

    @Override
    public String description() {
        return "按吊索配置(肢数/夹角或几何尺寸/单肢额定WLL)和各吊车承担载荷(t)计算单肢拉力与利用率，"
                + "并按夹角建议≤60°、硬限≤90°判定。参数: {\"sling\": {…SlingSpec…}, \"loads\": [{\"label\":\"A侧\",\"massT\":55.6}]}";
    }

    @Override
    public Object execute(Map<String, Object> args) {
        SlingSpec spec = DomainMaps.slingFromMap(Json.asMap(args.get("sling")));
        List<SlingCalculator.Load> loads = new ArrayList<>();
        for (Object o : Json.asList(args.get("loads"))) {
            Map<String, Object> lm = Json.asMap(o);
            loads.add(new SlingCalculator.Load(Json.str(lm, "label"), Json.dbl(lm, "massT")));
        }
        if (loads.isEmpty()) {
            throw new IllegalArgumentException("loads 不能为空");
        }
        SlingCalculator.Evaluation eval = SlingCalculator.evaluate(spec, loads);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("status", eval.status().name());
        out.put("includedAngleDeg", round(eval.includedAngleDeg(), 2));
        out.put("angleFromVerticalDeg", round(eval.angleFromVerticalDeg(), 2));
        out.put("verticalHeightM", round(eval.verticalHeightM(), 2));
        out.put("maxUtilization", round(eval.maxUtilization(), 3));
        out.put("check", DomainMaps.checkToMap(eval.toCheck()));
        return out;
    }

    private static double round(double v, int digits) {
        double f = Math.pow(10, digits);
        return Math.round(v * f) / f;
    }
}
