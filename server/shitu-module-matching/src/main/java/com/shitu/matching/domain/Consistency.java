package com.shitu.matching.domain;

import com.shitu.matching.domain.MatchProfile.CommuteAccept;
import com.shitu.matching.domain.MatchProfile.LivingPlan;

import java.util.ArrayList;
import java.util.List;

/**
 * 一致性校验（D-74，整改意见「一致性校验规则」）：答案之间对不上的地方。只提示、不拦，本人确认后照常匹配。
 * 求职者端答题页用同样的规则先问一遍；这里按画像再算一次并落库，统计触发率用，结果页的说明也从这里出。
 */
public final class Consistency {

    /** 工资底线比上一份到手高出两档及以上。 */
    public static final String SALARY_GAP_LARGE = "SALARY_GAP_LARGE";
    /** 通勤选了 30 分钟内，又打算住厂里宿舍。 */
    public static final String COMMUTE_LIVING_CONFLICT = "COMMUTE_LIVING_CONFLICT";

    /** 工资档位从低到高，以及每档的下限（与题库 v3 的选项一致）。 */
    private static final List<String> BRACKETS = List.of("BELOW_4000", "R4000_5000", "R5000_6000", "R6000_8000", "R8000_10000", "ABOVE_10000");
    private static final int[] BRACKET_MIN = {0, 4000, 5001, 6001, 8001, 10001};
    /** 题库 v4（D-79）压成三档。 */
    private static final List<String> BRACKETS_V4 = List.of("BELOW_5000", "R5000_7000", "ABOVE_7000");
    private static final int[] BRACKET_MIN_V4 = {0, 5000, 7001};
    static final int SALARY_GAP_BRACKETS = 2;

    private Consistency() {
    }

    public static List<String> checks(MatchProfile p) {
        List<String> out = new ArrayList<>();
        if (!p.salaryUnsure() && p.salaryFloorMin() != null && p.lastSalaryRange() != null) {
            int last = BRACKETS.indexOf(p.lastSalaryRange());
            int lastV4 = BRACKETS_V4.indexOf(p.lastSalaryRange());
            if ((last >= 0 && bracketOf(p.salaryFloorMin(), BRACKET_MIN) - last >= SALARY_GAP_BRACKETS)
                    || (lastV4 >= 0 && bracketOf(p.salaryFloorMin(), BRACKET_MIN_V4) - lastV4 >= SALARY_GAP_BRACKETS)) {
                out.add(SALARY_GAP_LARGE);
            }
        }
        if (p.commuteAccept() == CommuteAccept.WITHIN_30MIN && p.livingPlan() == LivingPlan.DORM) {
            out.add(COMMUTE_LIVING_CONFLICT);
        }
        return out;
    }

    /** 结果页上的说明（整改意见：确认后正常匹配，但要说明是按什么匹配的）。 */
    public static List<String> notes(MatchProfile p) {
        List<String> n = new ArrayList<>();
        for (String c : checks(p)) {
            if (SALARY_GAP_LARGE.equals(c)) {
                n.add("按你填写的最低要求匹配，实际岗位工资以岗位详情为准。");
            } else if (COMMUTE_LIVING_CONFLICT.equals(c)) {
                n.add("你选了 30 分钟内通勤，也选了住厂里宿舍：已按住宿舍给你找，路程不作为硬条件。");
            }
        }
        return n;
    }

    static int bracketOf(int amount) {
        return bracketOf(amount, BRACKET_MIN);
    }

    static int bracketOf(int amount, int[] mins) {
        int i = 0;
        for (int k = 0; k < mins.length; k++) {
            if (amount >= mins[k]) {
                i = k;
            }
        }
        return i;
    }
}
