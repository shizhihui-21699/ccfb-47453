package com.lifting.agent.tools;

import com.lifting.agent.Tool;
import com.lifting.domain.DomainMaps;
import com.lifting.agent.DictationParser;

import java.util.LinkedHashMap;
import java.util.Map;

/** 工具：把技术员口述文本解析为结构化吊装需求（本地替身模型的 NLU 入口）。 */
public class ParseDictationTool implements Tool {

    private final DictationParser parser = new DictationParser();

    @Override
    public String name() {
        return "parse_dictation";
    }

    @Override
    public String description() {
        return "解析技术员的中文口述吊装需求，抽取设备重量/外形尺寸/就位标高/坐标/场地承载力/障碍物/站位半径/吊索角度与额定/垫板等结构化要素。参数: {\"text\": \"口述文本\"}";
    }

    @Override
    public Map<String, Object> parameterSchema() {
        return Map.of(
                "type", "object",
                "properties", Map.of("text", Map.of("type", "string", "description", "技术员口述或录音转写文本")),
                "required", java.util.List.of("text"));
    }

    @Override
    public Object execute(Map<String, Object> args) {
        String text = String.valueOf(args.getOrDefault("text", ""));
        var request = parser.parse(text);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("title", request.title());
        out.put("request", DomainMaps.requestToMap(request));
        out.put("summary", "已解析: " + request.equipment().name()
                + " " + request.equipment().weightT() + "t；就位标高 " + request.targetElevationM()
                + "m；站位 " + request.stands().size() + " 个、双机腿 " + request.tandemLegs().size() + " 条");
        return out;
    }
}
