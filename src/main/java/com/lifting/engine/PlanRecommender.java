package com.lifting.engine;

import com.lifting.domain.Check;
import com.lifting.domain.CheckStatus;
import com.lifting.domain.Crane;
import com.lifting.domain.CraneSelection;
import com.lifting.domain.EquipmentCatalog;
import com.lifting.domain.LiftRequest;
import com.lifting.domain.PlanMode;
import com.lifting.domain.PlanOption;
import com.lifting.domain.Policy;
import com.lifting.domain.Recommendation;
import com.lifting.domain.SlingSpec;
import com.lifting.domain.Stand;
import com.lifting.domain.TandemLeg;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * 方案推荐器：枚举 站位 × 吊车 × 臂长工况，串联性能表负荷率、吊索夹角/受力、
 * 支腿地基承载力、场地障碍四类校核；先按口述原始参数出“初核候选”，
 * 再对吊索（夹角/WLL）与垫板做工程化设计出“推荐方案”。
 *
 * <p>排序原则：硬性校核全部通过优先；AUTO 模式下单机可行则优先单机（简单、低成本）；
 * 同档下吊车自重（成本代理）小者优先；再以最大利用率作为安全裕度 tie-break。
 */
public class PlanRecommender {

    private final EquipmentCatalog catalog;

    public PlanRecommender(EquipmentCatalog catalog) {
        this.catalog = catalog;
    }

    /** 计算臂头需要达到的距地面高度（就位标高 + 设备高 + 越过余量 + 吊索竖直段 + 吊钩组）。 */
    public static double requiredTipHeight(LiftRequest req, SlingSpec sling) {
        double slingVertical = SlingCalculator.geometry(sling).verticalHeightM();
        return req.targetElevationM()
                + req.equipment().heightM()
                + Policy.LIFT_CLEARANCE_M
                + slingVertical
                + Policy.HOOK_BLOCK_HEIGHT_M;
    }

    /** 双机载荷分配比例：显式给定优先，否则按重心与两吊点的杠杆关系计算。 */
    public static double[] shares(LiftRequest req, List<TandemLeg> legs) {
        double[] shares = new double[legs.size()];
        boolean allExplicit = legs.stream().allMatch(l -> l.shareFraction() != null);
        if (allExplicit) {
            double sum = 0;
            for (int i = 0; i < legs.size(); i++) {
                shares[i] = legs.get(i).shareFraction();
                sum += shares[i];
            }
            if (sum > 0) {
                for (int i = 0; i < shares.length; i++) {
                    shares[i] /= sum;
                }
            }
            return shares;
        }
        if (legs.size() == 2) {
            double xc = req.equipment().cgOffsetXM();
            double x1 = legs.get(0).liftPoint().x();
            double x2 = legs.get(1).liftPoint().x();
            double span = x2 - x1;
            if (Math.abs(span) < 1e-9) {
                return new double[]{0.5, 0.5};
            }
            shares[0] = (x2 - xc) / span;
            shares[1] = (xc - x1) / span;
            // 归一化，容忍重心略出吊点范围的极端输入
            double sum = shares[0] + shares[1];
            if (Math.abs(sum) > 1e-9) {
                shares[0] /= sum;
                shares[1] /= sum;
            }
            return shares;
        }
        double each = 1.0 / legs.size();
        for (int i = 0; i < shares.length; i++) {
            shares[i] = each;
        }
        return shares;
    }

    public Recommendation recommend(LiftRequest req) {
        List<String> diagnostics = new ArrayList<>();
        boolean allowSingle = req.mode() == PlanMode.AUTO || req.mode() == PlanMode.SINGLE;
        boolean allowTandem = req.mode() == PlanMode.AUTO || req.mode() == PlanMode.TANDEM;

        // 吊索工程设计（与吊车无关，按任务载荷一次确定）
        SlingDesign slingDesign = designSling(req);

        List<PlanOption> asIsSingle = new ArrayList<>();
        List<PlanOption> asIsTandem = new ArrayList<>();
        List<PlanOption> designedSingle = new ArrayList<>();
        List<PlanOption> designedTandem = new ArrayList<>();

        if (allowSingle) {
            if (req.stands().isEmpty()) {
                diagnostics.add("未提供单机站位，跳过单机方案评估");
            } else {
                int skipped = 0;
                for (Stand stand : req.stands()) {
                    for (Crane crane : catalog.cranes()) {
                        PlanOption raw = evalSingle(req, stand, crane, req.sling(), false, List.of());
                        if (raw != null) {
                            asIsSingle.add(raw);
                        } else {
                            skipped++;
                        }
                        PlanOption designed = evalSingle(req, stand, crane, slingDesign.spec(), true,
                                slingDesign.measures());
                        if (designed != null) {
                            designedSingle.add(designed);
                        }
                    }
                }
                if (skipped > 0) {
                    diagnostics.add("单机评估中 " + skipped + " 个 站位×吊车 组合因臂高不足或半径超出性能表被排除");
                }
            }
        }

        if (allowTandem) {
            if (!req.hasTandem()) {
                diagnostics.add("未提供两个双机抬吊腿位，跳过双机方案评估");
            } else {
                List<TandemLeg> legs = req.tandemLegs();
                int skipped = 0;
                for (Crane ca : catalog.cranes()) {
                    for (Crane cb : catalog.cranes()) {
                        PlanOption raw = evalTandem(req, legs, ca, cb, req.sling(), false, List.of());
                        if (raw != null) {
                            asIsTandem.add(raw);
                        } else {
                            skipped++;
                        }
                        PlanOption designed = evalTandem(req, legs, ca, cb, slingDesign.spec(), true,
                                slingDesign.measures());
                        if (designed != null) {
                            designedTandem.add(designed);
                        }
                    }
                }
                if (skipped > 0) {
                    diagnostics.add("双机评估中 " + skipped + " 个 吊车对 组合因臂高/半径工况缺失被排除");
                }
            }
        }

        sortOptions(asIsSingle, req.mode());
        sortOptions(asIsTandem, req.mode());
        sortOptions(designedSingle, req.mode());
        sortOptions(designedTandem, req.mode());

        PlanOption asIsRecommended = choose(req.mode(), asIsSingle, asIsTandem);
        PlanOption recommended = choose(req.mode(), designedSingle, designedTandem);
        if (recommended == null) {
            diagnostics.add("所有候选组合均未形成有效工况，请补充更大吨位吊车、调整站位或降低就位高度");
        }

        List<PlanOption> asIsAll = new ArrayList<>();
        asIsAll.addAll(asIsSingle);
        asIsAll.addAll(asIsTandem);
        sortOptions(asIsAll, req.mode());
        List<PlanOption> designedAll = new ArrayList<>();
        designedAll.addAll(designedSingle);
        designedAll.addAll(designedTandem);
        sortOptions(designedAll, req.mode());

        return new Recommendation(req, List.copyOf(asIsAll), List.copyOf(designedAll),
                asIsRecommended, recommended, List.copyOf(diagnostics));
    }

    private PlanOption choose(PlanMode mode, List<PlanOption> single, List<PlanOption> tandem) {
        List<PlanOption> pool = switch (mode) {
            case SINGLE -> single;
            case TANDEM -> tandem;
            case AUTO -> {
                // 优先取可行单机；没有可行单机再取双机；都没有则取排序最前者（带问题暴露）
                PlanOption feasibleSingle = single.stream().filter(PlanOption::feasible).findFirst().orElse(null);
                if (feasibleSingle != null) {
                    yield single;
                }
                if (!tandem.isEmpty()) {
                    yield tandem;
                }
                yield single;
            }
        };
        return pool.isEmpty() ? null : pool.get(0);
    }

    private void sortOptions(List<PlanOption> options, PlanMode mode) {
        options.sort(Comparator
                .comparingInt((PlanOption o) -> o.feasible() ? 0 : 1)
                .thenComparingInt(o -> mode == PlanMode.AUTO && o.mode() != PlanMode.SINGLE ? 1 : 0)
                .thenComparingDouble(PlanOption::costWeightT)
                .thenComparingDouble(PlanOption::score));
    }

    // ---------------- 单机评估 ----------------

    private PlanOption evalSingle(LiftRequest req, Stand stand, Crane crane, SlingSpec sling,
                                  boolean designed, List<String> inheritedMeasures) {
        double radius = Math.hypot(stand.x() - req.targetX(), stand.y() - req.targetY());
        double hReq = requiredTipHeight(req, sling);
        LoadChartService.BoomConfig cfg = LoadChartService.bestConfig(crane, radius, hReq);
        if (cfg == null) {
            return null;
        }
        double lifted = req.equipment().weightT() + req.riggingWeightT() + req.hookWeightT();
        double ratio = lifted / cfg.ratedCapacityT();

        Check capacityCheck = capacityCheck("capacity", "起重性能/负荷率复核(单机) · " + crane.id(),
                crane, cfg, lifted, ratio, Policy.SINGLE_LOAD_RATIO_LIMIT, "单机");

        SlingCalculator.Evaluation slingEval =
                SlingCalculator.evaluate(sling, List.of(new SlingCalculator.Load("整机", lifted)));

        double bearing = stand.bearingKpaOrDefault(req.site().groundBearingKpa());
        double padL = stand.padLengthOrDefault(crane.defaultPadLengthM());
        double padW = stand.padWidthOrDefault(crane.defaultPadWidthM());
        GroundBearingCalculator.Result ground = GroundBearingCalculator.evaluate(
                stand.label(), crane, bearing, padL, padW, lifted, radius, catalog, designed);

        SiteConstraintChecker.Segment segment = new SiteConstraintChecker.Segment(
                stand.label(), stand.x(), stand.y(), req.targetX(), req.targetY(),
                cfg.boomLengthM(), radius, crane.pivotHeightM());
        Check siteCheck = SiteConstraintChecker.check(List.of(segment), req.site().obstacles()).get(0);

        CraneSelection selection = new CraneSelection(
                stand.label(), crane.id(), crane.name(), cfg.boomLengthM(), radius,
                cfg.ratedCapacityT(), lifted, ratio, Policy.SINGLE_LOAD_RATIO_LIMIT,
                cfg.boomAngleDeg(), cfg.tipHeightM(), 1.0,
                stand.x(), stand.y(), req.targetX(), req.targetY(),
                ground.bearingKpa(), ground.padLengthM(), ground.padWidthM(),
                crane.outriggerHalfXm(), crane.outriggerHalfYm(),
                crane.operatingWeightT(), crane.pivotHeightM());

        List<Check> checks = new ArrayList<>();
        checks.add(capacityCheck);
        checks.add(slingEval.toCheck());
        checks.add(ground.toCheck());
        checks.add(siteCheck);

        List<String> measures = new ArrayList<>(inheritedMeasures);
        if (designed && ground.suggestedPadId() != null) {
            measures.add(String.format("支腿地基：%s 原垫板 %.1f×%.1fm（%.2fm²）不满足 %.0fkPa 承载力，改用 %s，设计接地压力 %.0fkPa",
                    stand.label(), padL, padW, padL * padW, bearing,
                    ground.suggestedPadName(), ground.designedPressureKpa()));
        }

        boolean feasible = checks.stream().noneMatch(Check::failed);
        double score = Math.max(ratio, Math.max(slingEval.maxUtilization(), ground.utilization()));
        String title = String.format("单机吊装 · %s · %s · 臂长%.1fm/半径%.0fm",
                crane.id(), stand.label(), cfg.boomLengthM(), radius);
        return new PlanOption(PlanMode.SINGLE, title, List.of(selection), List.copyOf(checks),
                List.copyOf(measures), List.of(), sling, designed, feasible, score, crane.operatingWeightT());
    }

    // ---------------- 双机评估 ----------------

    private PlanOption evalTandem(LiftRequest req, List<TandemLeg> legs, Crane ca, Crane cb,
                                  SlingSpec sling, boolean designed, List<String> inheritedMeasures) {
        double[] shares = shares(req, legs);
        Crane[] cranes = {ca, cb};

        List<CraneSelection> selections = new ArrayList<>();
        List<Check> checks = new ArrayList<>();
        List<SlingCalculator.Load> slingLoads = new ArrayList<>();
        List<SiteConstraintChecker.Segment> segments = new ArrayList<>();
        List<String> measures = new ArrayList<>(inheritedMeasures);
        double maxRatio = 0;
        double maxGroundUtil = 0;

        for (int i = 0; i < legs.size(); i++) {
            TandemLeg leg = legs.get(i);
            Crane crane = cranes[i];
            Stand stand = leg.stand();
            var lp = leg.liftPoint();

            double computedRadius = Math.hypot(stand.x() - lp.x(), stand.y() - lp.y());
            double radius = leg.radiusOr(computedRadius);
            double hReq = requiredTipHeight(req, sling);
            LoadChartService.BoomConfig cfg = LoadChartService.bestConfig(crane, radius, hReq);
            if (cfg == null) {
                return null;
            }

            double lifted = shares[i] * req.equipment().weightT() + req.riggingWeightT() + req.hookWeightT();
            double ratio = lifted / cfg.ratedCapacityT();
            maxRatio = Math.max(maxRatio, ratio);

            String legName = leg.label() + "(" + crane.id() + ")";
            checks.add(capacityCheck("capacity_" + i, "起重性能/负荷率复核(双机) · " + legName,
                    crane, cfg, lifted, ratio, Policy.TANDEM_LOAD_RATIO_LIMIT, "双机抬吊"));

            double bearing = stand.bearingKpaOrDefault(req.site().groundBearingKpa());
            double padL = stand.padLengthOrDefault(crane.defaultPadLengthM());
            double padW = stand.padWidthOrDefault(crane.defaultPadWidthM());
            GroundBearingCalculator.Result ground = GroundBearingCalculator.evaluate(
                    leg.label(), crane, bearing, padL, padW, lifted, radius, catalog, designed);
            checks.add(ground.toCheck());
            maxGroundUtil = Math.max(maxGroundUtil, ground.utilization());
            if (designed && ground.suggestedPadId() != null) {
                measures.add(String.format("支腿地基：%s %s 原垫板 %.1f×%.1fm（%.2fm²）不满足 %.0fkPa，改用 %s，设计接地压力 %.0fkPa",
                        leg.label(), crane.id(), padL, padW, padL * padW, bearing,
                        ground.suggestedPadName(), ground.designedPressureKpa()));
            }

            segments.add(new SiteConstraintChecker.Segment(
                    leg.label(), stand.x(), stand.y(), lp.x(), lp.y(),
                    cfg.boomLengthM(), radius, crane.pivotHeightM()));

            slingLoads.add(new SlingCalculator.Load(leg.label(), lifted));

            selections.add(new CraneSelection(
                    leg.label(), crane.id(), crane.name(), cfg.boomLengthM(), radius,
                    cfg.ratedCapacityT(), lifted, ratio, Policy.TANDEM_LOAD_RATIO_LIMIT,
                    cfg.boomAngleDeg(), cfg.tipHeightM(), shares[i],
                    stand.x(), stand.y(), lp.x(), lp.y(),
                    ground.bearingKpa(), ground.padLengthM(), ground.padWidthM(),
                    crane.outriggerHalfXm(), crane.outriggerHalfYm(),
                    crane.operatingWeightT(), crane.pivotHeightM()));
        }

        SlingCalculator.Evaluation slingEval = SlingCalculator.evaluate(sling, slingLoads);
        checks.add(slingEval.toCheck());
        checks.addAll(SiteConstraintChecker.check(segments, req.site().obstacles()));

        boolean feasible = checks.stream().noneMatch(Check::failed);
        double score = Math.max(maxRatio, Math.max(slingEval.maxUtilization(), maxGroundUtil));
        String title = String.format("双机抬吊 · %s + %s", ca.id(), cb.id());
        return new PlanOption(PlanMode.TANDEM, title, List.copyOf(selections), List.copyOf(checks),
                List.copyOf(measures), Policy.TANDEM_SYNC_REQUIREMENTS, sling, designed,
                feasible, score, ca.operatingWeightT() + cb.operatingWeightT());
    }

    // ---------------- 吊索工程设计 ----------------

    /** 吊索设计结果：采用的规格 + 相对口述条件的措施说明。 */
    public record SlingDesign(SlingSpec spec, List<String> measures) {
    }

    private SlingDesign designSling(LiftRequest req) {
        // 构造与评估一致的设计载荷
        List<SlingCalculator.Load> loads = new ArrayList<>();
        if (req.hasTandem()) {
            double[] shares = shares(req, req.tandemLegs());
            for (int i = 0; i < req.tandemLegs().size(); i++) {
                double mass = shares[i] * req.equipment().weightT() + req.riggingWeightT() + req.hookWeightT();
                loads.add(new SlingCalculator.Load(req.tandemLegs().get(i).label(), mass));
            }
        } else {
            double mass = req.equipment().weightT() + req.riggingWeightT() + req.hookWeightT();
            loads.add(new SlingCalculator.Load("整机", mass));
        }

        SlingCalculator.Evaluation raw = SlingCalculator.evaluate(req.sling(), loads);
        if (raw.status() != CheckStatus.FAIL) {
            return new SlingDesign(req.sling(), List.of());
        }

        List<String> measures = new ArrayList<>();
        double currentIncluded = raw.includedAngleDeg();
        double targetIncluded = Math.min(currentIncluded, Policy.SLING_ANGLE_RECOMMENDED_MAX_DEG);
        if (targetIncluded < currentIncluded - 0.5) {
            measures.add(String.format(
                    "吊索夹角控制：原估算夹角约 %.0f° 超过 %.0f° 建议上限（且超过 %.0f° 硬限），应加长吊索或增设平衡梁/分配梁，将夹角降至 %.0f° 以内，单肢受力可降低约 %.0f%%",
                    currentIncluded, Policy.SLING_ANGLE_RECOMMENDED_MAX_DEG,
                    Policy.SLING_ANGLE_HARD_MAX_DEG, Policy.SLING_ANGLE_RECOMMENDED_MAX_DEG,
                    (1 - SlingCalculator.perLegMassFactor(targetIncluded, req.sling().legCount())
                            / SlingCalculator.perLegMassFactor(currentIncluded, req.sling().legCount())) * 100));
        }

        double theta = Math.toRadians(targetIncluded / 2.0);
        int n = Math.max(1, req.sling().legCount());
        double requiredWll = 0;
        for (SlingCalculator.Load l : loads) {
            requiredWll = Math.max(requiredWll, l.massT() / (n * Math.cos(theta)));
        }
        SlingSpec resolved = req.sling().withResolved(targetIncluded, req.sling().wllPerLegT());
        var chosen = catalog.smallestSling(requiredWll);
        if (chosen.isPresent() && chosen.get().wllPerLegT() > req.sling().wllPerLegT() + 1e-9) {
            resolved = resolved.withResolved(targetIncluded, chosen.get().wllPerLegT());
            measures.add(String.format("吊索选型：按夹角 %.0f° 计算最大单肢等效载荷 %.1ft，改用 %s（单肢额定 %.0ft，原拟用 %.0ft）",
                    targetIncluded, requiredWll, chosen.get().name(), chosen.get().wllPerLegT(),
                    req.sling().wllPerLegT()));
        } else if (chosen.isEmpty()) {
            measures.add(String.format("吊索选型：计算所需单肢额定载荷约 %.1ft，目录内索具均不满足，需配备更大额定吊索或采用平衡梁分摊",
                    requiredWll));
        }

        return new SlingDesign(resolved, List.copyOf(measures));
    }

    // ---------------- 校核结论构造 ----------------

    private Check capacityCheck(String code, String title, Crane crane, LoadChartService.BoomConfig cfg,
                                double liftedMassT, double ratio, double limit, String kind) {
        boolean pass = ratio <= limit + 1e-9;
        CheckStatus status = pass ? CheckStatus.PASS : CheckStatus.FAIL;
        String verdict = pass ? "满足" : "不满足";
        String message = String.format(
                "%s：%s 臂长%.1fm、作业半径%.0fm 时额定起重量 %.1ft（性能表插值）；计算载荷 %.2ft（含设备/索具/吊钩），负荷率 %.1f%%，%s控制上限 %.0f%% -> %s",
                kind, crane.id(), cfg.boomLengthM(), cfg.radiusM(), cfg.ratedCapacityT(),
                liftedMassT, ratio * 100, kind.equals("双机抬吊") ? "双机抬吊" : "单机",
                limit * 100, verdict);
        return new Check(code, title, status, message)
                .with("craneId", crane.id())
                .with("boomLengthM", cfg.boomLengthM())
                .with("radiusM", cfg.radiusM())
                .with("ratedCapacityT", round(cfg.ratedCapacityT(), 2))
                .with("liftedMassT", round(liftedMassT, 2))
                .with("loadRatio", round(ratio, 4))
                .with("policyLimit", limit)
                .with("boomAngleDeg", round(cfg.boomAngleDeg(), 1))
                .with("tipHeightM", round(cfg.tipHeightM(), 1));
    }

    private static double round(double v, int digits) {
        double f = Math.pow(10, digits);
        return Math.round(v * f) / f;
    }
}
