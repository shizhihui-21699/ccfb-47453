package com.lifting.agent;

import com.lifting.domain.Equipment;
import com.lifting.domain.LiftRequest;
import com.lifting.domain.Obstacle;
import com.lifting.domain.PlanMode;
import com.lifting.domain.SiteInfo;
import com.lifting.domain.SlingSpec;
import com.lifting.domain.Stand;
import com.lifting.domain.LiftPoint;
import com.lifting.domain.TandemLeg;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 本地替身模型的“口述理解”部分：把技术员的中文口述/转写文本确定性地抽取为
 * {@link LiftRequest} 结构化要素（重量、尺寸、标高、坐标、地基承载力、障碍、
 * 站位/半径、吊索角度与 WLL、垫板等）。
 *
 * <p>这是“模型先用一个本地替身”的 NLU 替身：不依赖网络与大模型，行为可测试、
 * 可复现；将来接入远程大模型时，由 {@code RemoteLlmBrain} 产出同样的结构化参数，
 * 下游工具与校核引擎不变。解析采用规则+正则，覆盖现场常见口语化写法。
 */
public class DictationParser {

    private static final Pattern COORD = Pattern.compile(
            "[（(]\\s*(-?\\d+(?:\\.\\d+)?)\\s*[,，]\\s*(-?\\d+(?:\\.\\d+)?)\\s*[)）]");
    private static final Pattern AB_POINT = Pattern.compile(
            "([AB])点\\s*[（(]\\s*(-?\\d+(?:\\.\\d+)?)\\s*[,，]\\s*(-?\\d+(?:\\.\\d+)?)\\s*[)）]");
    private static final Pattern AB_STAND_COORD = Pattern.compile(
            "([AB])站位坐标\\s*[（(]\\s*(-?\\d+(?:\\.\\d+)?)\\s*[,，]\\s*(-?\\d+(?:\\.\\d+)?)\\s*[)）]");
    private static final Pattern AB_RADIUS = Pattern.compile("([AB])车作业半径\\s*([0-9]+(?:\\.[0-9]+)?)\\s*米");
    private static final Pattern PAD_SIZE = Pattern.compile(
            "垫\\s*([0-9]+(?:\\.[0-9]+)?)\\s*米乘\\s*([0-9]+(?:\\.[0-9]+)?)\\s*米");
    private static final Pattern OBSTACLE_NAME = Pattern.compile(
            "(临时配电箱|配电箱|北侧管廊|管廊|障碍物?|[\\u4e00-\\u9fa5A-Za-z0-9]{2,8}?(?:箱|廊|架|塔))");
    private static final Pattern HEIGHT = Pattern.compile("高\\s*([0-9]+(?:\\.[0-9]+)?)\\s*米");
    private static final Pattern RADIUS_M = Pattern.compile("半径(?:约)?\\s*([0-9]+(?:\\.[0-9]+)?)\\s*米");

    public LiftRequest parse(String text) {
        if (text == null || text.isBlank()) {
            throw new IllegalArgumentException("口述内容为空");
        }
        String t = text.replace('　', ' ');

        // ---------- 设备 ----------
        double weight = firstDouble(t, "(?<!自)重\\s*([0-9]+(?:\\.[0-9]+)?)\\s*吨", 0);
        double len = firstDouble(t, "长\\s*([0-9]+(?:\\.[0-9]+)?)\\s*米", 0);
        double wid = firstDouble(t, "宽\\s*([0-9]+(?:\\.[0-9]+)?)\\s*米", 0);
        double hei = firstDouble(t, "高\\s*([0-9]+(?:\\.[0-9]+)?)\\s*米", 0);
        double cgOffset = parseCgOffset(t);
        String eqName = parseEquipmentName(t);
        Equipment equipment = new Equipment(eqName, weight, len, wid, hei, cgOffset);

        // ---------- 就位 / 场地 ----------
        double elevation = firstDouble(t, "就位标高\\s*([0-9]+(?:\\.[0-9]+)?)\\s*米",
                firstDouble(t, "标高\\s*([0-9]+(?:\\.[0-9]+)?)\\s*米", 0));
        String targetLabel = firstGroup(t, "就位(?:在|于)\\s*([^，。；,;]+)", "设备就位位置");
        double bearing = firstDouble(t, "地基承载力\\s*([0-9]+(?:\\.[0-9]+)?)\\s*千帕",
                firstDouble(t, "承载力\\s*([0-9]+(?:\\.[0-9]+)?)\\s*(?:千帕|kPa|kpa)", 0));
        String groundType = parseGroundType(t);

        // ---------- 坐标分类 ----------
        Map<String, double[]> abPoints = new LinkedHashMap<>();
        Matcher abp = AB_POINT.matcher(t);
        List<int[]> abSpans = new ArrayList<>();
        while (abp.find()) {
            abPoints.put(abp.group(1), new double[]{Double.parseDouble(abp.group(2)), Double.parseDouble(abp.group(3))});
            abSpans.add(new int[]{abp.start(), abp.end()});
        }
        Map<String, double[]> abStands = new LinkedHashMap<>();
        Matcher abs = AB_STAND_COORD.matcher(t);
        while (abs.find()) {
            abStands.put(abs.group(1), new double[]{Double.parseDouble(abs.group(2)), Double.parseDouble(abs.group(3))});
            abSpans.add(new int[]{abs.start(), abs.end()});
        }
        Map<String, Double> abRadius = new LinkedHashMap<>();
        Matcher abr = AB_RADIUS.matcher(t);
        while (abr.find()) {
            abRadius.put(abr.group(1), Double.parseDouble(abr.group(2)));
        }

        double[] targetCoord = null;
        double[] singleStandCoord = null;
        List<Obstacle> obstacles = new ArrayList<>();
        int obSeq = 1;

        Matcher cm = COORD.matcher(t);
        while (cm.find()) {
            int start = cm.start();
            int end = cm.end();
            double x = Double.parseDouble(cm.group(1));
            double y = Double.parseDouble(cm.group(2));

            // A点(-6,0) / A站位坐标(-13,0) 等专用模式已处理，跳过与其区间重叠的通用匹配
            if (overlaps(start, end, abSpans)) {
                continue;
            }

            // 只看坐标前 40 字窗口，按“离括号最近的关键词”分类，避免跨句误判
            int winStart = Math.max(0, start - 40);
            String prefix = t.substring(winStart, start);
            String suffix = t.substring(end, Math.min(t.length(), end + 40));

            Classification cat = classifyCoordinate(prefix, suffix);
            switch (cat.kind()) {
                case "TARGET" -> targetCoord = new double[]{x, y};
                case "STAND" -> singleStandCoord = new double[]{x, y};
                case "OBSTACLE" -> {
                    double oh = firstDouble(suffix, HEIGHT.pattern(),
                            firstDouble(prefix + suffix, "高\\s*([0-9]+(?:\\.[0-9]+)?)\\s*米", 0));
                    double orad = firstDouble(suffix, RADIUS_M.pattern(), 0.8);
                    obstacles.add(new Obstacle("O" + obSeq++, cat.name(), x, y, oh, orad));
                }
                default -> { /* 无法分类的坐标忽略 */ }
            }
        }

        // 兜底：“就位中心坐标(0,0)”等写法若未被窗口分类命中
        if (targetCoord == null) {
            Matcher tm = Pattern.compile("就位中心坐标\\s*" + COORD.pattern()).matcher(t);
            if (tm.find()) {
                targetCoord = new double[]{Double.parseDouble(tm.group(1)), Double.parseDouble(tm.group(2))};
            }
        }
        double targetX = targetCoord != null ? targetCoord[0] : 0;
        double targetY = targetCoord != null ? targetCoord[1] : 0;

        SiteInfo site = new SiteInfo(bearing, groundType, List.copyOf(obstacles), null);

        // ---------- 吊索 ----------
        int legs = (int) firstDouble(t, "(\\d+)\\s*肢", 2);
        Double includedAngle = nullableFirst(t, "吊索夹角(?:约|大概|大约)?\\s*([0-9]+(?:\\.[0-9]+)?)\\s*度");
        Double slingLength = nullableFirst(t, "单肢长\\s*([0-9]+(?:\\.[0-9]+)?)\\s*米");
        Double wll = nullableFirst(t, "单肢额定载荷\\s*([0-9]+(?:\\.[0-9]+)?)\\s*吨");
        Double span = nullableFirst(t, "吊点横向间距\\s*([0-9]+(?:\\.[0-9]+)?)\\s*米");
        Double lugX = nullableFirst(t, "吊点围成\\s*([0-9]+(?:\\.[0-9]+)?)\\s*米乘");
        Double lugY = nullableFirst(t, "吊点围成\\s*[0-9]+(?:\\.[0-9]+)?\\s*米乘\\s*([0-9]+(?:\\.[0-9]+)?)\\s*米");
        String slingKind = legs >= 4 ? "MULTI_LEG" : "TWO_LEG";
        SlingSpec sling = new SlingSpec(slingKind, legs, includedAngle, null,
                slingLength, span, lugX, lugY, wll != null ? wll : 0);

        double riggingW = firstDouble(t, "索具自重\\s*([0-9]+(?:\\.[0-9]+)?)\\s*吨", 0);
        double hookW = firstDouble(t, "吊钩自重\\s*([0-9]+(?:\\.[0-9]+)?)\\s*吨", 0);

        // ---------- 站位 / 双机腿 ----------
        List<Stand> stands = new ArrayList<>();
        List<TandemLeg> tandemLegs = new ArrayList<>();

        if (!abStands.isEmpty()) {
            for (String label : List.of("A", "B")) {
                double[] sc = abStands.get(label);
                if (sc == null) {
                    continue;
                }
                String sentence = sentenceAround(t, AB_STAND_COORD, label);
                Matcher pm = PAD_SIZE.matcher(sentence);
                Double padL = null, padW = null;
                if (pm.find()) {
                    padL = Double.parseDouble(pm.group(1));
                    padW = Double.parseDouble(pm.group(2));
                }
                double[] lp = abPoints.getOrDefault(label, new double[]{targetX, targetY});
                LiftPoint point = new LiftPoint("L" + label, lp[0], lp[1]);
                Stand stand = new Stand(
                        "P" + label, label + "侧站位", sc[0], sc[1],
                        bearing > 0 ? bearing : null, padL, padW, null, null);
                Double radius = abRadius.get(label);
                tandemLegs.add(new TandemLeg(
                        "A".equals(label) ? "A侧(西侧)" : "B侧(东侧)",
                        stand, point, radius, null));
            }
        } else if (singleStandCoord != null) {
            stands.add(new Stand("S1", "口述站位", singleStandCoord[0], singleStandCoord[1],
                    bearing > 0 ? bearing : null, null, null, null, null));
        }

        String title = eqName + "吊装方案";
        return new LiftRequest(title, t, equipment, targetLabel,
                targetX, targetY, elevation, site, PlanMode.AUTO,
                riggingW, hookW, sling, List.copyOf(stands), List.copyOf(tandemLegs));
    }

    // ---------------- 小工具 ----------------

    private static double parseCgOffset(String t) {
        Matcher m = Pattern.compile("重心(?:偏向|偏)\\s*([AB])侧[（(]([东西])侧[)）]\\s*([0-9]+(?:\\.[0-9]+)?)\\s*米").matcher(t);
        if (m.find()) {
            double v = Double.parseDouble(m.group(3));
            return "东".equals(m.group(2)) || "B".equals(m.group(1)) ? v : -v;
        }
        Matcher m2 = Pattern.compile("重心(?:偏向|偏)\\s*([东西南北])侧?\\s*([0-9]+(?:\\.[0-9]+)?)\\s*米").matcher(t);
        if (m2.find()) {
            double v = Double.parseDouble(m2.group(2));
            String d = m2.group(1);
            return ("东".equals(d) || "南".equals(d)) ? v : -v;
        }
        return 0;
    }

    private static String parseEquipmentName(String t) {
        Matcher m = Pattern.compile("设备是一台\\s*([^，。；,;]+)").matcher(t);
        if (m.find()) {
            return m.group(1).trim();
        }
        m = Pattern.compile("今天(?:安排|是)\\s*([^，。；,;]+?)\\s*吊装").matcher(t);
        if (m.find()) {
            return m.group(1).trim();
        }
        m = Pattern.compile("([\\u4e00-\\u9fa5]{2,10}?)重\\s*[0-9]+(?:\\.[0-9]+)?\\s*吨").matcher(t);
        if (m.find()) {
            return m.group(1).replace("一台", "").trim();
        }
        return "设备";
    }

    private static String parseGroundType(String t) {
        Matcher m = Pattern.compile("(C\\s*[0-9]{2}[^，。；,;]*?地面|碾压过的回填土|回填土[^，。；,;]*|C30混凝土地面|混凝土地面|硬化(?:路面|地面|通道)?)").matcher(t);
        if (m.find()) {
            return m.group(1).replace(" ", "");
        }
        return "未说明";
    }

    private static String parseObstacleName(String region) {
        Matcher m = OBSTACLE_NAME.matcher(region);
        if (m.find()) {
            return m.group(1);
        }
        return "障碍物";
    }

    private static final Pattern OBSTACLE_EXPLICIT =
            Pattern.compile("(临时配电箱|配电箱|北侧管廊|管廊|障碍物|障碍)");

    /** 取窗口内最后一个明确障碍关键词（最靠近坐标）。 */
    private static String lastExplicitObstacle(String prefix) {
        Matcher m = OBSTACLE_EXPLICIT.matcher(prefix);
        String name = null;
        while (m.find()) {
            name = m.group(1);
        }
        return name;
    }

    /** 坐标分类结果。 */
    private record Classification(String kind, String name) {
        static final Classification NONE = new Classification("NONE", null);
        static Classification target() {
            return new Classification("TARGET", null);
        }
        static Classification stand() {
            return new Classification("STAND", null);
        }
        static Classification obstacle(String name) {
            return new Classification("OBSTACLE", name);
        }
    }

    private static boolean overlaps(int start, int end, List<int[]> spans) {
        for (int[] s : spans) {
            if (start < s[1] && end > s[0]) {
                return true;
            }
        }
        return false;
    }

    /**
     * 依据坐标前窗口中离括号最近的关键词判定坐标类别。
     * 距离 = 关键词结束位置到坐标左括号的字符数，越小越可信，避免跨句关键词干扰。
     */
    private static Classification classifyCoordinate(String prefix, String suffix) {
        Classification best = Classification.NONE;
        int bestDist = Integer.MAX_VALUE;

        String[] targetKws = {"就位点坐标", "就位中心坐标", "就位点", "就位"};
        for (String kw : targetKws) {
            int idx = prefix.lastIndexOf(kw);
            if (idx >= 0) {
                int dist = prefix.length() - (idx + kw.length());
                if (dist < bestDist) {
                    bestDist = dist;
                    best = Classification.target();
                }
            }
        }
        String[] standKws = {"站位坐标", "站位"};
        for (String kw : standKws) {
            int idx = prefix.lastIndexOf(kw);
            if (idx >= 0) {
                int dist = prefix.length() - (idx + kw.length());
                if (dist < bestDist) {
                    bestDist = dist;
                    best = Classification.stand();
                }
            }
        }
        // 障碍名：优先取明确的障碍关键词（窗口内最后一个最靠近坐标），否则用通用名词模式
        String obsName = lastExplicitObstacle(prefix);
        int obsEnd = obsName != null ? prefix.lastIndexOf(obsName) + obsName.length() : -1;
        if (obsName == null) {
            Matcher om = OBSTACLE_NAME.matcher(prefix);
            while (om.find()) {
                obsName = om.group(1);
                obsEnd = om.end();
            }
        }
        if (obsEnd >= 0) {
            int dist = prefix.length() - obsEnd;
            if (dist < bestDist) {
                bestDist = dist;
                best = Classification.obstacle(obsName);
            }
        }
        // 坐标后紧跟“高X米/半径”也是障碍强信号（前缀没有名字时兜底命名）
        if (best.kind().equals("NONE")
                && (HEIGHT.matcher(suffix).find() || RADIUS_M.matcher(suffix).find())) {
            return Classification.obstacle("障碍物");
        }
        return best;
    }

    /** 找到某标签站位坐标所在的整句（按中文句读切分），用于提取同句垫板/半径。 */
    private static String sentenceAround(String t, Pattern coordPattern, String label) {
        Matcher m = coordPattern.matcher(t);
        while (m.find()) {
            if (!label.equals(m.group(1))) {
                continue;
            }
            int s = m.start();
            int e = m.end();
            int ls = s;
            while (ls > 0 && "。；;\n".indexOf(t.charAt(ls - 1)) < 0) {
                ls--;
            }
            int le = e;
            while (le < t.length() && "。；;\n".indexOf(t.charAt(le)) < 0) {
                le++;
            }
            return t.substring(ls, le);
        }
        return "";
    }

    private static double firstDouble(String text, String regex, double def) {
        if (text == null) {
            return def;
        }
        Matcher m = Pattern.compile(regex).matcher(text);
        return m.find() ? Double.parseDouble(m.group(1)) : def;
    }

    private static Double nullableFirst(String text, String regex) {
        if (text == null) {
            return null;
        }
        Matcher m = Pattern.compile(regex).matcher(text);
        return m.find() ? Double.parseDouble(m.group(1)) : null;
    }

    private static String firstGroup(String text, String regex, String def) {
        Matcher m = Pattern.compile(regex).matcher(text);
        return m.find() ? m.group(1).trim() : def;
    }

    /** 供调试/工具输出：解析结果的 Map 视图。 */
    public Map<String, Object> parseToMap(String text) {
        return com.lifting.domain.DomainMaps.requestToMap(parse(text));
    }
}
