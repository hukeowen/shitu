package com.shitu.common.enums;

/** 岗位加班要求（D-65 结构化标签）。 */
public enum OvertimeReq implements LabeledEnum {
    NONE("不加班"),
    OCCASIONAL("偶尔加班"),
    DAILY_2H("每天加班约 2 小时"),
    WEEKEND("周末加班"),
    HIGH("加班较多");

    private final String label;

    OvertimeReq(String label) {
        this.label = label;
    }

    @Override
    public String label() {
        return label;
    }
}
