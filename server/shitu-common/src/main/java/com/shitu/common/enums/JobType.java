package com.shitu.common.enums;

/** 工种（D-65 扩充为 12 个；原有 5 个编码不变）。岗位的工种标签 job_tags、题库 v3 第 1 题的选项都用这套编码。 */
public enum JobType implements LabeledEnum {
    ELECTRONICS("电子厂组装 / 包装"),
    GENERAL("普工 / 流水线"),
    MACHINING("汽配 / 机械操作"),
    QC("质检 / 品管"),
    FOOD("食品厂"),
    LOGISTICS("物流分拣 / 装卸"),
    WAREHOUSE("仓库 / 叉车"),
    CATERING("餐饮后厨 / 服务员"),
    CLEANING_SECURITY("保洁 / 保安"),
    CONSTRUCTION("建筑 / 装修"),
    TEXTILE("纺织服装"),
    OTHER("其他");

    private final String label;

    JobType(String label) {
        this.label = label;
    }

    @Override
    public String label() {
        return label;
    }
}
