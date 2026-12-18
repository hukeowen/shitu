package com.shitu.matching.domain;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.shitu.common.enums.JobType;
import com.shitu.common.enums.ShiftType;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 求职画像 v3（D-65，对应《AI问薪整改意见 1.1》第三部分的 user_match_profile）。由题库 v3 的答案生成，
 * 整体以 JSON 存在 {@code match_session.profile} 里（字段名驼峰，枚举值大写）。
 * <p>旧会话（题库 v1 / v2）存的是 {@link LegacyProfile} 结构、没有 {@code profileVersion} 字段：
 * 一律用 {@link #read} 读取，它会把旧结构转成本记录（原始内容留在 {@link #legacy()}），不会反序列化报错。
 *
 * @param profileVersion  画像结构版本，固定 {@link #VERSION}
 * @param jobHistory      最近做过的工种（最多 3 个；选「都没做过」时为空）
 * @param jobReject       绝对不想做的工种（硬过滤；没有则为空）
 * @param jobNewbie       「都没做过」= true：不扣分，优先新手友好 / 有培训的岗位
 * @param lastSalaryRange 上一份到手档位编码（BELOW_4000 … ABOVE_10000 / UNKNOWN）；企业侧只能看到这个档位
 * @param salaryFloorMin  最低可接受到手下限（元 / 月）。底线选「不确定」时取上一份的档；两题都不确定为 null。<b>不向企业侧展示</b>
 * @param salaryFloorMax  最低可接受到手档位的上限（元 / 月），同上
 * @param salaryUnsure    底线是否选了「不确定」
 * @param currentArea     现居区域
 * @param commuteAccept   通勤接受度
 * @param commuteCond     通勤选「看情况」时的追问答案；否则为 null
 * @param relocateAccept  外派（跨市）接受范围；没选「可以外派」为 NONE
 * @param age             实名年龄优先，否则用自报年龄；仅用于匹配，不向企业侧展示
 * @param shiftAccept     白班接受度
 * @param nightShiftAccept 夜班 / 两班倒接受度
 * @param standAccept     站班接受度
 * @param sitAccept       坐班接受度
 * @param overtimeAccept  加班接受度
 * @param physicalAccept  体力活 / 搬重物接受度
 * @param conditionNotes  选「看情况」的条件 → 追问答案编码（SUBSIDY_BETTER / OCCASIONALLY_OK / COMP_TIME / UNCLEAR），键为 {@link Condition} 名
 * @param livingPlan      上班后居住安排
 * @param availableTime   最快到岗时间
 * @param health          身体情况（题库 v4）；没问过为 null。只给对接的招聘老师参考，不参与过滤和打分
 * @param defaultFlags    本次画像用到的默认策略标记（见 {@link Flags}）
 * @param lng             用户定位（可空）
 * @param lat             用户定位
 * @param legacy          由旧版画像转换而来时保留原始内容；v3 画像为 null
 */
@JsonIgnoreProperties(ignoreUnknown = true)
@JsonInclude(JsonInclude.Include.NON_NULL)
public record MatchProfile(int profileVersion, List<JobType> jobHistory, List<JobType> jobReject, boolean jobNewbie,
                           String lastSalaryRange, Integer salaryFloorMin, Integer salaryFloorMax, boolean salaryUnsure,
                           Area currentArea, CommuteAccept commuteAccept, CommuteCond commuteCond,
                           RelocateAccept relocateAccept, Integer age,
                           Accept shiftAccept, Accept nightShiftAccept, Accept standAccept, Accept sitAccept,
                           Accept overtimeAccept, Accept physicalAccept, Map<String, String> conditionNotes,
                           LivingPlan livingPlan, AvailableTime availableTime, Health health,
                           List<String> defaultFlags, BigDecimal lng, BigDecimal lat, LegacyProfile legacy) {

    public static final int VERSION = 3;
    public static final String SALARY_UNKNOWN = "UNKNOWN";

    /** 现居区域：省 / 市 / 区县必填，镇街选填。 */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Area(String province, String city, String district, String town) {
    }

    /** 通勤接受度：30 分钟内 / 60 分钟内 / 能住宿舍 / 看情况。 */
    public enum CommuteAccept { WITHIN_30MIN, WITHIN_60MIN, DORM, FLEXIBLE }

    /** 通勤「看情况」的追问：通勤再远一点 / 可以住宿舍 / 可以外派 / 说不清。 */
    public enum CommuteCond { FARTHER, DORM, RELOCATE, UNCLEAR }

    /** 外派（跨市）范围：没选外派 / 同市 / 省内 / 外省 / 说不清。 */
    public enum RelocateAccept { NONE, SAME_CITY, SAME_PROVINCE, OTHER_PROVINCE, UNSURE }

    /** 三态接受度：接受 / 不接受 / 看情况。 */
    public enum Accept { ACCEPT, REJECT, DEPENDS }

    /** 居住安排：住家每天通勤 / 住厂里宿舍 / 自己租房 / 还没想好。 */
    public enum LivingPlan { HOME, DORM, RENT, UNSURE }

    /** 最快到岗：随时 / 一周内 / 一个月内 / 还不确定（按一周内处理）。 */
    public enum AvailableTime { ANYTIME, WITHIN_WEEK, WITHIN_MONTH, UNSURE }

    /** 身体情况（D-79）：能正常上班 / 有点小毛病不影响干活 / 有些活干不了 / 想和招聘老师当面说。只问能不能干活，不问病名。 */
    public enum Health { GOOD, MINOR, LIMITED, TALK }

    /** 第 5 题的六项工作条件（矩阵题的行，行编码即枚举名）。 */
    public enum Condition {
        DAY("白班"), NIGHT("夜班 / 两班倒"), STAND("站班"), SIT("坐班"), OVERTIME("加班"), PHYSICAL("体力活");

        private final String label;

        Condition(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }
    }

    /** 默认策略标记（default_flags 的取值）。 */
    public static final class Flags {
        /** 都没做过 → 先按新手友好岗位推荐 */
        public static final String NEWBIE = "NEWBIE_DEFAULT";
        /** 工资底线不确定 → 取上一份的档，或按平台同类岗位默认区间 */
        public static final String SALARY = "SALARY_DEFAULT";
        /** 通勤看情况 → 先按通勤可协商的岗位推荐 */
        public static final String COMMUTE = "COMMUTE_DEFAULT";
        /** 可以外派但范围说不清 → 只推同市和省内 */
        public static final String RELOCATE = "RELOCATE_DEFAULT";
        /** 某项工作条件选了看情况 → 按可协商处理 */
        public static final String CONDITION = "CONDITION_DEFAULT";
        /** 还没想好住哪儿 → 先按有住宿条件的岗位推荐 */
        public static final String LIVING = "LIVING_DEFAULT";
        /** 到岗时间还不确定 → 按一周内可到岗 */
        public static final String ARRIVAL = "ARRIVAL_DEFAULT";

        private Flags() {
        }
    }

    public MatchProfile {
        jobHistory = jobHistory == null ? List.of() : List.copyOf(jobHistory);
        jobReject = jobReject == null ? List.of() : List.copyOf(jobReject);
        conditionNotes = conditionNotes == null || conditionNotes.isEmpty() ? null : Map.copyOf(conditionNotes);
        defaultFlags = defaultFlags == null ? List.of() : List.copyOf(defaultFlags);
        relocateAccept = relocateAccept == null ? RelocateAccept.NONE : relocateAccept;
    }

    public boolean hasLocation() {
        return lng != null && lat != null;
    }

    /** 某项工作条件的接受度；没答（旧画像）按接受处理。 */
    public Accept accept(Condition c) {
        Accept a = switch (c) {
            case DAY -> shiftAccept;
            case NIGHT -> nightShiftAccept;
            case STAND -> standAccept;
            case SIT -> sitAccept;
            case OVERTIME -> overtimeAccept;
            case PHYSICAL -> physicalAccept;
        };
        return a == null ? Accept.ACCEPT : a;
    }

    /** 这项工作条件问过没有（题库 v4 只问四项，白班、坐班没问）。 */
    public boolean asked(Condition c) {
        return switch (c) {
            case DAY -> shiftAccept;
            case NIGHT -> nightShiftAccept;
            case STAND -> standAccept;
            case SIT -> sitAccept;
            case OVERTIME -> overtimeAccept;
            case PHYSICAL -> physicalAccept;
        } != null;
    }

    /** 到岗时间按默认策略折算：还不确定 = 一周内。 */
    public AvailableTime effectiveAvailable() {
        return availableTime == null || availableTime == AvailableTime.UNSURE ? AvailableTime.WITHIN_WEEK : availableTime;
    }

    public boolean hasFlag(String flag) {
        return defaultFlags.contains(flag);
    }

    /**
     * 放宽条件（经纪人报告找备选用，T-202）：去掉工种排除，地点 / 通勤 / 外派不设限，居住安排按「看岗位」，
     * 「不接受」的工作条件按「看情况」。年龄、工资底线、到岗时间不放宽。
     */
    public MatchProfile loosened() {
        Builder b = toBuilder();
        b.jobReject = List.of();
        b.commuteAccept = CommuteAccept.FLEXIBLE;
        b.relocateAccept = RelocateAccept.OTHER_PROVINCE;
        b.livingPlan = LivingPlan.UNSURE;
        b.shiftAccept = soften(shiftAccept);
        b.nightShiftAccept = soften(nightShiftAccept);
        b.standAccept = soften(standAccept);
        b.sitAccept = soften(sitAccept);
        b.overtimeAccept = soften(overtimeAccept);
        b.physicalAccept = soften(physicalAccept);
        b.legacy = legacy == null ? null : legacy.loosened();
        return b.build();
    }

    private static Accept soften(Accept a) {
        return a == Accept.REJECT ? Accept.DEPENDS : a;
    }

    /** 没有任何匹配记录时的空白画像（经纪人报告兜底）：什么都不限。 */
    public static MatchProfile blank() {
        Builder b = new Builder();
        b.salaryUnsure = true;
        b.lastSalaryRange = SALARY_UNKNOWN;
        b.commuteAccept = CommuteAccept.FLEXIBLE;
        b.relocateAccept = RelocateAccept.OTHER_PROVINCE;
        b.livingPlan = LivingPlan.UNSURE;
        b.availableTime = AvailableTime.ANYTIME;
        return b.build();
    }

    // ------------------------------------------------------------------ 旧版画像兼容

    /**
     * 读取 {@code match_session.profile}：带 profileVersion 的是 v3；否则按旧结构解析后转换。
     */
    public static MatchProfile read(ObjectMapper json, String raw) {
        try {
            JsonNode n = json.readTree(raw);
            if (n.hasNonNull("profileVersion")) {
                return json.treeToValue(n, MatchProfile.class);
            }
            return fromLegacy(json.treeToValue(n, LegacyProfile.class));
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("画像解析失败", e);
        }
    }

    /**
     * 旧版画像 → v3（尽量保留原意，拿不准的一律按「不设限 / 不确定」处理，不凭空加限制）：
     * <ul>
     *   <li>期望工种 → 当作做过的工种（只影响加分）；没有绝对不做的工种；经验「没做过」→ 新手；</li>
     *   <li>v1 的期望月薪下限 → 工资底线；v2 没问工资 → 底线不确定；</li>
     *   <li>只看某城市 → 现居城市取该城市、不外派；不限地域 → 外派范围不限；通勤一律按看情况；</li>
     *   <li>班次三态：白班 → 白班接受度，夜班与两班倒取较严的一个 → 夜班接受度，长白班 → 加班接受度；站 / 坐 / 体力按接受；</li>
     *   <li>要住宿 → 住宿舍；不需要 → 自己租房（不触发通勤过滤）；到岗时间按一周内。</li>
     * </ul>
     * 进厂意愿、地域锁定两条旧硬过滤仍由打分器按 {@link #legacy()} 执行。
     */
    public static MatchProfile fromLegacy(LegacyProfile l) {
        Builder b = new Builder();
        b.legacy = l;
        if (l.jobType() != null) {
            b.jobHistory = List.of(l.jobType());
        }
        b.jobNewbie = l.jobType() == null && l.workYears() == 0;
        b.lastSalaryRange = SALARY_UNKNOWN;
        if (l.salaryMin() != null && l.salaryMin().signum() > 0) {
            b.salaryFloorMin = l.salaryMin().intValue();
            b.salaryFloorMax = l.salaryMax() == null ? b.salaryFloorMin : Integer.valueOf(l.salaryMax().intValue());
        } else {
            b.salaryUnsure = true;
        }
        if (l.lockedCity() != null) {
            b.currentArea = new Area(null, l.lockedCity(), null, null);
            b.relocateAccept = RelocateAccept.NONE;
        } else {
            b.relocateAccept = RelocateAccept.OTHER_PROVINCE;
        }
        b.commuteAccept = CommuteAccept.FLEXIBLE;
        b.age = l.age();
        if (l.shiftTolerance() != null) {
            b.shiftAccept = accept(l.shiftTolerance().get(ShiftType.DAY));
            b.nightShiftAccept = stricter(accept(l.shiftTolerance().get(ShiftType.NIGHT)),
                    accept(l.shiftTolerance().get(ShiftType.TWO_SHIFT)));
            b.overtimeAccept = accept(l.shiftTolerance().get(ShiftType.LONG_DAY));
        } else if (l.shift() == ShiftType.DAY || l.shift() == ShiftType.LONG_DAY) {
            // v1 单选了白班 / 长白班：夜班没有明确拒绝，按看情况
            b.nightShiftAccept = Accept.DEPENDS;
        }
        b.livingPlan = l.dorm() == null ? LivingPlan.UNSURE
                : l.dorm() == LegacyProfile.DormRequirement.NONE ? LivingPlan.RENT : LivingPlan.DORM;
        b.availableTime = AvailableTime.WITHIN_WEEK;
        b.lng = l.lng();
        b.lat = l.lat();
        return b.build();
    }

    private static Accept accept(LegacyProfile.ShiftTolerance t) {
        return t == null ? null : Accept.valueOf(t.name());
    }

    private static Accept stricter(Accept a, Accept b) {
        if (a == null) {
            return b;
        }
        if (b == null) {
            return a;
        }
        if (a == Accept.REJECT || b == Accept.REJECT) {
            return Accept.REJECT;
        }
        return a == Accept.DEPENDS || b == Accept.DEPENDS ? Accept.DEPENDS : Accept.ACCEPT;
    }

    // ------------------------------------------------------------------ 构造辅助

    public Builder toBuilder() {
        Builder b = new Builder();
        b.jobHistory = jobHistory;
        b.jobReject = jobReject;
        b.jobNewbie = jobNewbie;
        b.lastSalaryRange = lastSalaryRange;
        b.salaryFloorMin = salaryFloorMin;
        b.salaryFloorMax = salaryFloorMax;
        b.salaryUnsure = salaryUnsure;
        b.currentArea = currentArea;
        b.commuteAccept = commuteAccept;
        b.commuteCond = commuteCond;
        b.relocateAccept = relocateAccept;
        b.age = age;
        b.shiftAccept = shiftAccept;
        b.nightShiftAccept = nightShiftAccept;
        b.standAccept = standAccept;
        b.sitAccept = sitAccept;
        b.overtimeAccept = overtimeAccept;
        b.physicalAccept = physicalAccept;
        b.conditionNotes = conditionNotes == null ? new LinkedHashMap<>() : new LinkedHashMap<>(conditionNotes);
        b.livingPlan = livingPlan;
        b.availableTime = availableTime;
        b.health = health;
        b.defaultFlags = new ArrayList<>(defaultFlags);
        b.lng = lng;
        b.lat = lat;
        b.legacy = legacy;
        return b;
    }

    /** 可变的构造器（字段多，测试与画像生成都用它）。 */
    public static final class Builder {
        public List<JobType> jobHistory = List.of();
        public List<JobType> jobReject = List.of();
        public boolean jobNewbie;
        public String lastSalaryRange;
        public Integer salaryFloorMin;
        public Integer salaryFloorMax;
        public boolean salaryUnsure;
        public Area currentArea;
        public CommuteAccept commuteAccept;
        public CommuteCond commuteCond;
        public RelocateAccept relocateAccept = RelocateAccept.NONE;
        public Integer age;
        public Accept shiftAccept;
        public Accept nightShiftAccept;
        public Accept standAccept;
        public Accept sitAccept;
        public Accept overtimeAccept;
        public Accept physicalAccept;
        public Map<String, String> conditionNotes = new LinkedHashMap<>();
        public LivingPlan livingPlan;
        public AvailableTime availableTime;
        public Health health;
        public List<String> defaultFlags = new ArrayList<>();
        public BigDecimal lng;
        public BigDecimal lat;
        public LegacyProfile legacy;

        public Builder set(Condition c, Accept a) {
            switch (c) {
                case DAY -> shiftAccept = a;
                case NIGHT -> nightShiftAccept = a;
                case STAND -> standAccept = a;
                case SIT -> sitAccept = a;
                case OVERTIME -> overtimeAccept = a;
                case PHYSICAL -> physicalAccept = a;
            }
            return this;
        }

        public MatchProfile build() {
            return new MatchProfile(VERSION, jobHistory, jobReject, jobNewbie, lastSalaryRange, salaryFloorMin,
                    salaryFloorMax, salaryUnsure, currentArea, commuteAccept, commuteCond, relocateAccept, age,
                    shiftAccept, nightShiftAccept, standAccept, sitAccept, overtimeAccept, physicalAccept,
                    conditionNotes, livingPlan, availableTime, health, defaultFlags, lng, lat, legacy);
        }
    }
}
