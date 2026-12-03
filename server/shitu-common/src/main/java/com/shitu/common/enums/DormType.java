package com.shitu.common.enums;

/** 岗位住宿条件（D-65 结构化标签）：只描述事实，不写金额。PROVIDED_* 视为「有宿舍」。 */
public enum DormType implements LabeledEnum {
    NONE("不提供宿舍"),
    PROVIDED_FREE("提供宿舍（不收费）"),
    PROVIDED_PAID("提供宿舍（收费）"),
    SUBSIDY("不提供宿舍，有租房补助"),
    UNKNOWN("住宿待确认");

    private final String label;

    DormType(String label) {
        this.label = label;
    }

    @Override
    public String label() {
        return label;
    }
}
