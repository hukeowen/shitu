package com.shitu.common.enums;

/** 发薪方式（D-65 结构化标签）。 */
public enum PayFrequency implements LabeledEnum {
    DAILY("日结"),
    WEEKLY("周结"),
    MONTHLY("月结"),
    MIXED("多种方式");

    private final String label;

    PayFrequency(String label) {
        this.label = label;
    }

    @Override
    public String label() {
        return label;
    }
}
