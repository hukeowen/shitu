package com.shitu.matching.domain;

import com.shitu.common.enums.JobType;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * 工种大类（D-79，题库 v4 第 1 题）：求职者只在三个互不交叉的大类里选，不再面对十几个工种。
 * 画像里仍然存展开后的 {@link JobType}（打分器按岗位的工种标签比较，规则不变）；
 * 给人看的摘要再把「整类都选了」的收回成大类名。
 */
public enum JobGroup {
    LINE("GRP_LINE", "流水线普工", Set.of(JobType.ELECTRONICS, JobType.GENERAL, JobType.FOOD, JobType.TEXTILE)),
    SKILLED("GRP_SKILLED", "带技术的工种", Set.of(JobType.MACHINING, JobType.QC, JobType.WAREHOUSE, JobType.CONSTRUCTION)),
    SERVICE("GRP_OTHER", "物流、餐饮、保洁等其他工作",
            Set.of(JobType.LOGISTICS, JobType.CATERING, JobType.CLEANING_SECURITY, JobType.OTHER));

    private final String code;
    private final String label;
    private final Set<JobType> members;

    JobGroup(String code, String label, Set<JobType> members) {
        this.code = code;
        this.label = label;
        this.members = members;
    }

    public String code() {
        return code;
    }

    public String label() {
        return label;
    }

    public Set<JobType> members() {
        return members;
    }

    /** 选项编码对应的大类；不是大类编码返回 null。 */
    public static JobGroup ofCode(String code) {
        for (JobGroup g : values()) {
            if (g.code.equals(code)) {
                return g;
            }
        }
        return null;
    }

    /** 给人看的工种名：整类都在里面的收成大类名，剩下的照旧写工种名。 */
    public static List<String> labels(List<JobType> types) {
        List<JobType> rest = new ArrayList<>(types);
        List<String> out = new ArrayList<>();
        for (JobGroup g : values()) {
            if (rest.containsAll(g.members)) {
                out.add(g.label);
                rest.removeAll(g.members);
            }
        }
        rest.forEach(t -> out.add(t.label()));
        return out;
    }
}
