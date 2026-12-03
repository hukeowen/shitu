package com.shitu.common.enums;

/** 岗位体力强度（D-65 结构化标签）。HIGH = 重体力 / 要搬重物。 */
public enum PhysicalLevel implements LabeledEnum {
    LOW("体力轻"),
    MEDIUM("体力中等"),
    HIGH("重体力");

    private final String label;

    PhysicalLevel(String label) {
        this.label = label;
    }

    @Override
    public String label() {
        return label;
    }
}
