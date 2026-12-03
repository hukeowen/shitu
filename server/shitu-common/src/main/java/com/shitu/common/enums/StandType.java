package com.shitu.common.enums;

/** 岗位站坐类型（D-65 结构化标签）。 */
public enum StandType implements LabeledEnum {
    STAND("站班"),
    SIT("坐班"),
    MIXED("站坐结合");

    private final String label;

    StandType(String label) {
        this.label = label;
    }

    @Override
    public String label() {
        return label;
    }
}
