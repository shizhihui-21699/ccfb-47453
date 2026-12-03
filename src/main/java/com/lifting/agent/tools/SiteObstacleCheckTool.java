package com.lifting.agent.tools;

import com.lifting.agent.Tool;
import com.lifting.domain.Check;
import com.lifting.domain.DomainMaps;
import com.lifting.domain.LiftRequest;
import com.lifting.engine.SiteConstraintChecker;
import com.lifting.json.Json;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 工具：站位/臂架走廊与场地障碍物（配电箱、管廊等）的干涉与净空核查。 */
public class SiteObstacleCheckTool implements Tool {

    @Override
    public String name() {
        return "site_obstacle_check";
    }

    @Override
    public String description() {
        return "依据结构化需求中的障碍物清单和推荐工况的站位/吊点坐标、臂长、半径，"
                + "核查臂架走廊水平侵入与垂直净空。参数: {\"request\": {…LiftRequest…}, \"selections\": [{…CraneSelection…}]}";
    }

    @Override
    public Object execute(Map<String, Object> args) {
        LiftRequest request = DomainMaps.requestFromMap(Json.asMap(args.get("request")));
        List<SiteConstraintChecker.Segment> segments = new ArrayList<>();
        for (Object o : Json.asList(args.get("selections"))) {
            Map<String, Object> s = Json.asMap(o);
            segments.add(new SiteConstraintChecker.Segment(
                    Json.str(s, "legLabel"),
                    Json.dbl(s, "standX"), Json.dbl(s, "standY"),
                    Json.dbl(s, "hookX"), Json.dbl(s, "hookY"),
                    Json.dbl(s, "boomLengthM"), Json.dbl(s, "radiusM"),
                    Json.dbl(s, "pivotHeightM")));
        }
        List<Check> checks = SiteConstraintChecker.check(segments, request.site().obstacles());
        List<Map<String, Object>> checkMaps = new ArrayList<>();
        for (Check c : checks) {
            checkMaps.add(DomainMaps.checkToMap(c));
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("checks", checkMaps);
        out.put("worstStatus", checks.stream()
                .map(c -> c.status().name())
                .reduce((a, b) -> "FAIL".equals(a) || "FAIL".equals(b) ? "FAIL"
                        : "WARN".equals(a) || "WARN".equals(b) ? "WARN" : "PASS")
                .orElse("INFO"));
        return out;
    }
}
