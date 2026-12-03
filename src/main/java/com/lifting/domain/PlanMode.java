package com.lifting.domain;

/** 方案模式偏好：AUTO 由引擎先评估单机、不可行再推荐双机；SINGLE/TANDEM 强制指定。 */
public enum PlanMode {
    AUTO,
    SINGLE,
    TANDEM;

    public static PlanMode fromString(String s) {
        if (s == null) {
            return AUTO;
        }
        return switch (s.trim().toUpperCase()) {
            case "SINGLE", "单机" -> SINGLE;
            case "TANDEM", "双机", "双机抬吊" -> TANDEM;
            default -> AUTO;
        };
    }

    public String label() {
        return switch (this) {
            case SINGLE -> "单机吊装";
            case TANDEM -> "双机抬吊";
            case AUTO -> "自动优选";
        };
    }
}
