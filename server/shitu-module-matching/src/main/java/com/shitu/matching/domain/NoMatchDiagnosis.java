package com.shitu.matching.domain;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.shitu.matching.domain.MatchScorer.FilterReason;

import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

/**
 * 没匹配到岗位时的原因诊断（D-79）：是平台没岗位、这个地方没岗位、工资底线太高、他自己卡的条件太多，还是打分规则太严。
 * 落在 {@code match_session.diagnosis}，只给平台看（产品经理据此判断该补岗位还是该调规则）；
 * 求职者只拿到一个「先放宽哪一条最有用」的建议（{@link #relaxField()}），不看原因编码和数字。
 * <p>做法：把他的要求一条一条单独放开再匹配一次，看哪一条放开后能出岗位。纯函数，只在没匹配到时才算。
 *
 * @param cause      原因编码，见下面的常量
 * @param relaxField 单独放宽它就能出岗位的那道题（画像字段名）；哪一条单独放都不行为 null
 * @param candidates 范围内的在招岗位数
 * @param supplyOk   其中平台侧正常的岗位数（去掉招满、公司异常、标签没填全等与求职者无关的）
 * @param passed     通过全部硬过滤、但分数没到展示线的岗位数
 * @param filtered   各硬过滤原因淘汰的岗位数
 * @param relaxed    每一条单独放宽后能展示的岗位数（键为画像字段名；ALL = 能放的都放开）
 */
@JsonIgnoreProperties(ignoreUnknown = true)
@JsonInclude(JsonInclude.Include.NON_NULL)
public record NoMatchDiagnosis(String cause, String relaxField, int candidates, int supplyOk, int passed,
                               Map<String, Integer> filtered, Map<String, Integer> relaxed) {

    /** 岗位池供给不足：范围内没有在招岗位，或者在招的都是平台侧不能推的。 */
    public static final String SUPPLY_SHORT = "SUPPLY_SHORT";
    /** 区域无岗位：把通勤 / 外派放开就有。 */
    public static final String NO_JOB_IN_AREA = "NO_JOB_IN_AREA";
    /** 工资底线过高：把底线放开就有。 */
    public static final String SALARY_FLOOR_HIGH = "SALARY_FLOOR_HIGH";
    /** 硬过滤过多：工作条件、不想做的工种、年龄、到岗时间等把岗位卡没了。 */
    public static final String HARD_FILTER = "HARD_FILTER";
    /** 匹配规则过严：有岗位通过了全部硬条件，只是分数都没到展示线。 */
    public static final String RULE_STRICT = "RULE_STRICT";
    public static final List<String> CAUSES = List.of(SUPPLY_SHORT, NO_JOB_IN_AREA, SALARY_FLOOR_HIGH, HARD_FILTER, RULE_STRICT);

    /** 与求职者无关的淘汰原因（平台 / 企业侧的状态）。 */
    static final Set<FilterReason> SUPPLY_SIDE = EnumSet.of(FilterReason.NOT_RECRUITING, FilterReason.QUOTA_FULL,
            FilterReason.COMPANY_BLOCKED, FilterReason.LOW_CREDIT, FilterReason.ZERO_WEIGHT, FilterReason.COMPLAINT,
            FilterReason.TAGS_INCOMPLETE);

    /** 放宽的顺序也是并列时的优先顺序：先动路程和工作条件，最后才建议降工资（不主动劝人降工资）。 */
    private static final List<String> ORDER = List.of(ProfileBuilder.F_COMMUTE, ProfileBuilder.F_WORK_CONDITIONS,
            ProfileBuilder.F_JOB_REJECT, ProfileBuilder.F_SALARY_FLOOR);
    static final String ALL = "ALL";

    /** @param outcome 按他原来的要求匹配的结果（没有可展示的岗位才需要诊断） */
    public static NoMatchDiagnosis of(MatchProfile p, List<JobCandidate> jobs, EngineConfig cfg, boolean publicScope,
                                      MatchScorer.Feedback fb, MatchScorer.Outcome outcome) {
        Map<String, Integer> filtered = new LinkedHashMap<>();
        int supplyGone = 0;
        int gone = 0;
        for (Map.Entry<FilterReason, Integer> e : outcome.filtered().entrySet()) {
            filtered.put(e.getKey().name(), e.getValue());
            gone += e.getValue();
            if (SUPPLY_SIDE.contains(e.getKey())) {
                supplyGone += e.getValue();
            }
        }
        int supplyOk = outcome.candidates() - supplyGone;
        int passed = Math.max(0, outcome.candidates() - gone);
        if (supplyOk <= 0) {
            return new NoMatchDiagnosis(SUPPLY_SHORT, null, outcome.candidates(), 0, passed, filtered, Map.of());
        }
        Map<String, Integer> relaxed = new LinkedHashMap<>();
        String best = null;
        int bestCount = 0;
        for (String field : ORDER) {
            int n = MatchScorer.match(relax(p, field), jobs, cfg, publicScope, fb).displayed().size();
            relaxed.put(field, n);
            if (n > bestCount) {
                best = field;
                bestCount = n;
            }
        }
        int all = MatchScorer.match(relax(p, ALL), jobs, cfg, publicScope, fb).displayed().size();
        relaxed.put(ALL, all);
        String cause;
        if (ProfileBuilder.F_COMMUTE.equals(best)) {
            cause = NO_JOB_IN_AREA;
        } else if (ProfileBuilder.F_SALARY_FLOOR.equals(best)) {
            cause = SALARY_FLOOR_HIGH;
        } else if (best != null || all > 0) {
            cause = HARD_FILTER;
        } else if (passed > 0) {
            cause = RULE_STRICT;
        } else {
            // 全放开也没有：剩下的是年龄、到岗时间这类放不了的硬条件
            cause = HARD_FILTER;
        }
        return new NoMatchDiagnosis(cause, best, outcome.candidates(), supplyOk, passed, filtered, relaxed);
    }

    /** 只放宽一条要求（其余照旧）。年龄、到岗时间不放。 */
    static MatchProfile relax(MatchProfile p, String field) {
        MatchProfile.Builder b = p.toBuilder();
        Consumer<MatchProfile.Builder> commute = x -> {
            x.commuteAccept = MatchProfile.CommuteAccept.FLEXIBLE;
            x.relocateAccept = MatchProfile.RelocateAccept.OTHER_PROVINCE;
            if (x.livingPlan != null) {
                x.livingPlan = MatchProfile.LivingPlan.UNSURE;
            }
        };
        Consumer<MatchProfile.Builder> conditions = x -> {
            x.shiftAccept = soften(x.shiftAccept);
            x.nightShiftAccept = soften(x.nightShiftAccept);
            x.standAccept = soften(x.standAccept);
            x.sitAccept = soften(x.sitAccept);
            x.overtimeAccept = soften(x.overtimeAccept);
            x.physicalAccept = soften(x.physicalAccept);
        };
        Consumer<MatchProfile.Builder> reject = x -> x.jobReject = List.of();
        Consumer<MatchProfile.Builder> salary = x -> {
            x.salaryFloorMin = null;
            x.salaryFloorMax = null;
            x.salaryUnsure = true;
        };
        switch (field) {
            case ProfileBuilder.F_COMMUTE -> commute.accept(b);
            case ProfileBuilder.F_WORK_CONDITIONS -> conditions.accept(b);
            case ProfileBuilder.F_JOB_REJECT -> reject.accept(b);
            case ProfileBuilder.F_SALARY_FLOOR -> salary.accept(b);
            default -> {
                commute.accept(b);
                conditions.accept(b);
                reject.accept(b);
                salary.accept(b);
            }
        }
        return b.build();
    }

    private static MatchProfile.Accept soften(MatchProfile.Accept a) {
        return a == MatchProfile.Accept.REJECT ? MatchProfile.Accept.DEPENDS : a;
    }
}
