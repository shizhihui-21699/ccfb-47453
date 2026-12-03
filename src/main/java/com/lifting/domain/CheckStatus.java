package com.lifting.domain;

/** 校核结论等级。 */
public enum CheckStatus {
    PASS("合格"),
    WARN("预警"),
    FAIL("不合格"),
    INFO("说明");

    private final String chinese;

    CheckStatus(String chinese) {
        this.chinese = chinese;
    }

    public String chinese() {
        return chinese;
    }

    /** 汇总多条结论时取最严重等级。 */
    public static CheckStatus worst(CheckStatus a, CheckStatus b) {
        return severity(a) >= severity(b) ? a : b;
    }

    private static int severity(CheckStatus s) {
        return switch (s) {
            case FAIL -> 3;
            case WARN -> 2;
            case INFO -> 1;
            case PASS -> 0;
        };
    }
}
