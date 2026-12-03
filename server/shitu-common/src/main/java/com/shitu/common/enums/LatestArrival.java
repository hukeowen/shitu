package com.shitu.common.enums;

/** 岗位最晚到岗要求（D-65 结构化标签）。ANYTIME = 急招，要随时能到岗的人。 */
public enum LatestArrival implements LabeledEnum {
    ANYTIME("急招，需随时到岗"),
    WITHIN_WEEK("一周内到岗"),
    WITHIN_MONTH("一个月内到岗"),
    FLEXIBLE("到岗时间可商量");

    private final String label;

    LatestArrival(String label) {
        this.label = label;
    }

    @Override
    public String label() {
        return label;
    }
}
