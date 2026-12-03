package com.shitu.common.enums;

/** 岗位餐饮条件（D-65 结构化标签）：只描述事实，不写金额。 */
public enum MealType implements LabeledEnum {
    NONE("餐饮自理"),
    FREE_MEAL("提供工作餐"),
    MEAL_SUBSIDY("有餐费补助"),
    CANTEEN("有食堂（自费）"),
    UNKNOWN("餐饮待确认");

    private final String label;

    MealType(String label) {
        this.label = label;
    }

    @Override
    public String label() {
        return label;
    }
}
