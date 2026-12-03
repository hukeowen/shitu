package com.shitu.common.enums;

/** 薪资结构组成项（D-65 结构化标签，可多选；只用于展示，不构成承诺）。 */
public enum SalaryPart implements LabeledEnum {
    BASE("底薪"),
    PIECE("计件"),
    OVERTIME("加班费"),
    NIGHT_ALLOWANCE("夜班补贴"),
    PERFORMANCE("绩效"),
    ATTENDANCE("全勤");

    private final String label;

    SalaryPart(String label) {
        this.label = label;
    }

    @Override
    public String label() {
        return label;
    }
}
