package com.lifting.domain;

import com.lifting.json.Json;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 领域对象与 JSON Map 之间的双向转换：工具参数、HTTP API、方案持久化共用同一套形状。
 * 约定：可空 Double 缺失或为 null 时映射为 null；基础数值始终给出。
 */
public final class DomainMaps {

    private DomainMaps() {
    }

    // ================= LiftRequest =================

    public static Map<String, Object> requestToMap(LiftRequest r) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("title", r.title());
        m.put("utterance", r.utterance());

        Map<String, Object> eq = new LinkedHashMap<>();
        Equipment e = r.equipment();
        eq.put("name", e.name());
        eq.put("weightT", e.weightT());
        eq.put("lengthM", e.lengthM());
        eq.put("widthM", e.widthM());
        eq.put("heightM", e.heightM());
        eq.put("cgOffsetXM", e.cgOffsetXM());
        m.put("equipment", eq);

        Map<String, Object> t = new LinkedHashMap<>();
        t.put("label", r.targetLabel());
        t.put("x", r.targetX());
        t.put("y", r.targetY());
        t.put("elevationM", r.targetElevationM());
        m.put("target", t);

        Map<String, Object> site = new LinkedHashMap<>();
        SiteInfo s = r.site();
        site.put("groundBearingKpa", s.groundBearingKpa());
        site.put("groundType", s.groundType());
        site.put("note", s.note());
        List<Map<String, Object>> obs = new ArrayList<>();
        for (Obstacle o : s.obstacles()) {
            Map<String, Object> om = new LinkedHashMap<>();
            om.put("id", o.id());
            om.put("name", o.name());
            om.put("x", o.x());
            om.put("y", o.y());
            om.put("heightM", o.heightM());
            om.put("radiusM", o.radiusM());
            obs.add(om);
        }
        site.put("obstacles", obs);
        m.put("site", site);

        m.put("mode", r.mode().name());
        m.put("riggingWeightT", r.riggingWeightT());
        m.put("hookWeightT", r.hookWeightT());
        m.put("sling", slingToMap(r.sling()));

        List<Map<String, Object>> stands = new ArrayList<>();
        for (Stand st : r.stands()) {
            stands.add(standToMap(st));
        }
        m.put("stands", stands);

        List<Map<String, Object>> legs = new ArrayList<>();
        for (TandemLeg leg : r.tandemLegs()) {
            Map<String, Object> lm = new LinkedHashMap<>();
            lm.put("label", leg.label());
            lm.put("stand", standToMap(leg.stand()));
            Map<String, Object> lp = new LinkedHashMap<>();
            lp.put("id", leg.liftPoint().id());
            lp.put("x", leg.liftPoint().x());
            lp.put("y", leg.liftPoint().y());
            lm.put("liftPoint", lp);
            lm.put("radiusM", leg.radiusM());
            lm.put("shareFraction", leg.shareFraction());
            legs.add(lm);
        }
        m.put("tandemLegs", legs);
        return m;
    }

    @SuppressWarnings("unchecked")
    public static LiftRequest requestFromMap(Map<String, Object> m) {
        Map<String, Object> eq = Json.asMap(m.getOrDefault("equipment", Map.of()));
        Equipment equipment = new Equipment(
                Json.str(eq, "name") == null ? "未命名设备" : Json.str(eq, "name"),
                Json.dbl(eq, "weightT", 0),
                Json.dbl(eq, "lengthM", 0),
                Json.dbl(eq, "widthM", 0),
                Json.dbl(eq, "heightM", 0),
                Json.dbl(eq, "cgOffsetXM", 0));

        Map<String, Object> t = Json.asMap(m.getOrDefault("target", Map.of()));
        Map<String, Object> siteM = Json.asMap(m.getOrDefault("site", Map.of()));
        List<Obstacle> obstacles = new ArrayList<>();
        for (Object o : Json.asList(siteM.get("obstacles"))) {
            Map<String, Object> om = Json.asMap(o);
            obstacles.add(new Obstacle(
                    Json.str(om, "id"), Json.str(om, "name"),
                    Json.dbl(om, "x", 0), Json.dbl(om, "y", 0),
                    Json.dbl(om, "heightM", 0), Json.dbl(om, "radiusM", 0.5)));
        }
        SiteInfo site = new SiteInfo(Json.dbl(siteM, "groundBearingKpa", 0),
                Json.str(siteM, "groundType"), obstacles, Json.str(siteM, "note"));

        SlingSpec sling = slingFromMap(Json.asMap(m.getOrDefault("sling", Map.of())));

        List<Stand> stands = new ArrayList<>();
        for (Object o : Json.asList(m.get("stands"))) {
            stands.add(standFromMap(Json.asMap(o)));
        }

        List<TandemLeg> legs = new ArrayList<>();
        for (Object o : Json.asList(m.get("tandemLegs"))) {
            Map<String, Object> lm = Json.asMap(o);
            Stand stand = standFromMap(Json.asMap(lm.get("stand")));
            Map<String, Object> lp = Json.asMap(lm.getOrDefault("liftPoint", Map.of()));
            LiftPoint point = new LiftPoint(Json.str(lp, "id"), Json.dbl(lp, "x", 0), Json.dbl(lp, "y", 0));
            legs.add(new TandemLeg(Json.str(lm, "label"), stand, point,
                    nullableDouble(lm, "radiusM"), nullableDouble(lm, "shareFraction")));
        }

        return new LiftRequest(
                Json.str(m, "title"),
                Json.str(m, "utterance"),
                equipment,
                Json.str(t, "label"),
                Json.dbl(t, "x", 0), Json.dbl(t, "y", 0), Json.dbl(t, "elevationM", 0),
                site,
                PlanMode.fromString(Json.str(m, "mode")),
                Json.dbl(m, "riggingWeightT", 0),
                Json.dbl(m, "hookWeightT", 0),
                sling,
                List.copyOf(stands),
                List.copyOf(legs));
    }

    // ================= Sling / Stand =================

    public static Map<String, Object> slingToMap(SlingSpec s) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("kind", s.kind());
        m.put("legCount", s.legCount());
        m.put("includedAngleDeg", s.includedAngleDeg());
        m.put("angleFromVerticalDeg", s.angleFromVerticalDeg());
        m.put("slingLengthM", s.slingLengthM());
        m.put("spanM", s.spanM());
        m.put("lugSpanXM", s.lugSpanXM());
        m.put("lugSpanYM", s.lugSpanYM());
        m.put("wllPerLegT", s.wllPerLegT());
        return m;
    }

    public static SlingSpec slingFromMap(Map<String, Object> m) {
        if (m == null || m.isEmpty()) {
            return new SlingSpec("TWO_LEG", 2, null, null, null, null, null, null, 0);
        }
        return new SlingSpec(
                Json.str(m, "kind") == null ? "TWO_LEG" : Json.str(m, "kind"),
                Json.integer(m, "legCount", 2),
                nullableDouble(m, "includedAngleDeg"),
                nullableDouble(m, "angleFromVerticalDeg"),
                nullableDouble(m, "slingLengthM"),
                nullableDouble(m, "spanM"),
                nullableDouble(m, "lugSpanXM"),
                nullableDouble(m, "lugSpanYM"),
                Json.dbl(m, "wllPerLegT", 0));
    }

    public static Map<String, Object> standToMap(Stand s) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", s.id());
        m.put("label", s.label());
        m.put("x", s.x());
        m.put("y", s.y());
        m.put("bearingKpa", s.bearingKpa());
        m.put("padLengthM", s.padLengthM());
        m.put("padWidthM", s.padWidthM());
        m.put("outriggerHalfXm", s.outriggerHalfXm());
        m.put("outriggerHalfYm", s.outriggerHalfYm());
        return m;
    }

    public static Stand standFromMap(Map<String, Object> m) {
        return new Stand(
                Json.str(m, "id"), Json.str(m, "label"),
                Json.dbl(m, "x", 0), Json.dbl(m, "y", 0),
                nullableDouble(m, "bearingKpa"),
                nullableDouble(m, "padLengthM"),
                nullableDouble(m, "padWidthM"),
                nullableDouble(m, "outriggerHalfXm"),
                nullableDouble(m, "outriggerHalfYm"));
    }

    // ================= Check / Selection / Option / Recommendation =================

    public static Map<String, Object> checkToMap(Check c) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("code", c.code());
        m.put("title", c.title());
        m.put("status", c.status().name());
        m.put("statusChinese", c.status().chinese());
        m.put("message", c.message());
        m.put("metrics", c.metrics());
        return m;
    }

    public static Check checkFromMap(Map<String, Object> m) {
        CheckStatus st;
        try {
            st = CheckStatus.valueOf(Json.str(m, "status"));
        } catch (Exception e) {
            st = CheckStatus.INFO;
        }
        Map<String, Object> metrics = m.get("metrics") instanceof Map<?, ?> mm
                ? new LinkedHashMap<>(Json.asMap(mm))
                : new LinkedHashMap<>();
        return new Check(Json.str(m, "code"), Json.str(m, "title"), st, Json.str(m, "message"), metrics);
    }

    public static Map<String, Object> selectionToMap(CraneSelection s) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("legLabel", s.legLabel());
        m.put("craneId", s.craneId());
        m.put("craneName", s.craneName());
        m.put("boomLengthM", s.boomLengthM());
        m.put("radiusM", s.radiusM());
        m.put("ratedCapacityT", s.ratedCapacityT());
        m.put("liftedMassT", s.liftedMassT());
        m.put("loadRatio", s.loadRatio());
        m.put("policyLimit", s.policyLimit());
        m.put("boomAngleDeg", s.boomAngleDeg());
        m.put("tipHeightM", s.tipHeightM());
        m.put("shareFraction", s.shareFraction());
        m.put("standX", s.standX());
        m.put("standY", s.standY());
        m.put("hookX", s.hookX());
        m.put("hookY", s.hookY());
        m.put("bearingKpa", s.bearingKpa());
        m.put("padLengthM", s.padLengthM());
        m.put("padWidthM", s.padWidthM());
        m.put("padAreaM2", s.padAreaM2());
        m.put("outriggerHalfXm", s.outriggerHalfXm());
        m.put("outriggerHalfYm", s.outriggerHalfYm());
        m.put("craneWeightT", s.craneWeightT());
        m.put("pivotHeightM", s.pivotHeightM());
        return m;
    }

    public static CraneSelection selectionFromMap(Map<String, Object> m) {
        return new CraneSelection(
                Json.str(m, "legLabel"), Json.str(m, "craneId"), Json.str(m, "craneName"),
                Json.dbl(m, "boomLengthM"), Json.dbl(m, "radiusM"),
                Json.dbl(m, "ratedCapacityT"), Json.dbl(m, "liftedMassT"),
                Json.dbl(m, "loadRatio"), Json.dbl(m, "policyLimit"),
                Json.dbl(m, "boomAngleDeg"), Json.dbl(m, "tipHeightM"),
                Json.dbl(m, "shareFraction", 1),
                Json.dbl(m, "standX"), Json.dbl(m, "standY"),
                Json.dbl(m, "hookX"), Json.dbl(m, "hookY"),
                Json.dbl(m, "bearingKpa"), Json.dbl(m, "padLengthM"), Json.dbl(m, "padWidthM"),
                Json.dbl(m, "outriggerHalfXm"), Json.dbl(m, "outriggerHalfYm"),
                Json.dbl(m, "craneWeightT"), Json.dbl(m, "pivotHeightM"));
    }

    public static Map<String, Object> optionToMap(PlanOption o) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("mode", o.mode().name());
        m.put("modeChinese", o.mode().label());
        m.put("title", o.title());
        List<Map<String, Object>> sels = new ArrayList<>();
        for (CraneSelection s : o.selections()) {
            sels.add(selectionToMap(s));
        }
        m.put("selections", sels);
        List<Map<String, Object>> checks = new ArrayList<>();
        for (Check c : o.checks()) {
            checks.add(checkToMap(c));
        }
        m.put("checks", checks);
        m.put("measures", o.measures());
        m.put("syncRequirements", o.syncRequirements());
        m.put("resolvedSling", slingToMap(o.resolvedSling()));
        m.put("designed", o.designed());
        m.put("feasible", o.feasible());
        m.put("score", o.score());
        m.put("costWeightT", o.costWeightT());
        return m;
    }

    @SuppressWarnings("unchecked")
    public static PlanOption optionFromMap(Map<String, Object> m) {
        PlanMode mode = PlanMode.fromString(Json.str(m, "mode"));
        List<CraneSelection> sels = new ArrayList<>();
        for (Object o : Json.asList(m.get("selections"))) {
            sels.add(selectionFromMap(Json.asMap(o)));
        }
        List<Check> checks = new ArrayList<>();
        for (Object o : Json.asList(m.get("checks"))) {
            checks.add(checkFromMap(Json.asMap(o)));
        }
        List<String> measures = toStringList(m.get("measures"));
        List<String> sync = toStringList(m.get("syncRequirements"));
        SlingSpec sling = slingFromMap(Json.asMap(m.getOrDefault("resolvedSling", Map.of())));
        return new PlanOption(mode, Json.str(m, "title"), List.copyOf(sels), List.copyOf(checks),
                List.copyOf(measures), List.copyOf(sync), sling,
                Json.bool(m, "designed", false), Json.bool(m, "feasible", false),
                Json.dbl(m, "score", 0), Json.dbl(m, "costWeightT", 0));
    }

    public static Map<String, Object> recommendationToMap(Recommendation r) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("request", requestToMap(r.request()));
        m.put("asIsOptions", optionsToMaps(r.asIsOptions()));
        m.put("designedOptions", optionsToMaps(r.designedOptions()));
        m.put("asIsRecommended", r.asIsRecommended() == null ? null : optionToMap(r.asIsRecommended()));
        m.put("recommended", r.recommended() == null ? null : optionToMap(r.recommended()));
        m.put("diagnostics", r.diagnostics());
        return m;
    }

    public static Recommendation recommendationFromMap(Map<String, Object> m) {
        LiftRequest req = requestFromMap(Json.asMap(m.getOrDefault("request", Map.of())));
        List<PlanOption> asIs = optionsFromMaps(m.get("asIsOptions"));
        List<PlanOption> designed = optionsFromMaps(m.get("designedOptions"));
        PlanOption asIsRec = m.get("asIsRecommended") instanceof Map<?, ?> mm ? optionFromMap(Json.asMap(mm)) : null;
        PlanOption rec = m.get("recommended") instanceof Map<?, ?> rm ? optionFromMap(Json.asMap(rm)) : null;
        return new Recommendation(req, List.copyOf(asIs), List.copyOf(designed), asIsRec, rec,
                toStringList(m.get("diagnostics")));
    }

    private static List<Map<String, Object>> optionsToMaps(List<PlanOption> options) {
        List<Map<String, Object>> out = new ArrayList<>();
        for (PlanOption o : options) {
            out.add(optionToMap(o));
        }
        return out;
    }

    private static List<PlanOption> optionsFromMaps(Object raw) {
        List<PlanOption> out = new ArrayList<>();
        for (Object o : Json.asList(raw)) {
            out.add(optionFromMap(Json.asMap(o)));
        }
        return out;
    }

    private static List<String> toStringList(Object raw) {
        List<String> out = new ArrayList<>();
        for (Object o : Json.asList(raw)) {
            out.add(String.valueOf(o));
        }
        return out;
    }

    private static Double nullableDouble(Map<String, Object> m, String key) {
        if (m == null || !m.containsKey(key) || m.get(key) == null) {
            return null;
        }
        Object v = m.get(key);
        if (v instanceof Number n) {
            return n.doubleValue();
        }
        String s = v.toString().trim();
        if (s.isEmpty() || "null".equals(s)) {
            return null;
        }
        return Double.parseDouble(s);
    }
}
