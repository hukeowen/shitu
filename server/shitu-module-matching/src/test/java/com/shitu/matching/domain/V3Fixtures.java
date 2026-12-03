package com.shitu.matching.domain;

import com.shitu.matching.domain.ProfileBuilder.Answer;
import com.shitu.matching.domain.ProfileBuilder.FollowUpOption;
import com.shitu.matching.domain.ProfileBuilder.OptionDef;
import com.shitu.matching.domain.ProfileBuilder.QuestionConfig;
import com.shitu.matching.domain.ProfileBuilder.QuestionDef;
import com.shitu.matching.domain.ProfileBuilder.ShowIf;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 题库 v3 的题目结构（与 V1_7_8__quiz_v3.sql 一致）和一份默认答案，画像 / 题库校验测试共用。 */
public final class V3Fixtures {

    private V3Fixtures() {
    }

    public static OptionDef o(String code) {
        return OptionDef.of(code, code);
    }

    public static OptionDef o(String code, String label) {
        return OptionDef.of(code, label);
    }

    public static OptionDef sal(String code, String label, Integer min, Integer max) {
        return new OptionDef(code, label, null, code, min == null ? null : BigDecimal.valueOf(min),
                max == null ? null : BigDecimal.valueOf(max), null);
    }

    public static List<OptionDef> salaryOptions(String unknownLabel) {
        return List.of(sal("BELOW_4000", "4000以下", 0, 3999), sal("R4000_5000", "4000—5000", 4000, 5000),
                sal("R5000_6000", "5000—6000", 5001, 6000), sal("R6000_8000", "6000—8000", 6001, 8000),
                sal("R8000_10000", "8000—10000", 8001, 10000), sal("ABOVE_10000", "10000以上", 10001, 99999),
                sal("UNKNOWN", unknownLabel, null, null));
    }

    public static final List<FollowUpOption> FOLLOW_UPS = List.of(new FollowUpOption("SUBSIDY_BETTER", "补贴高一点"),
            new FollowUpOption("OCCASIONALLY_OK", "偶尔可以"), new FollowUpOption("COMP_TIME", "有调休"),
            new FollowUpOption("UNCLEAR", "说不清"));

    public static final List<QuestionDef> QUESTIONS = List.of(
            new QuestionDef(1, 1, "MULTI", "job_history", "SOFT_WEIGHT", List.of(o("OTHER", "其他"), o("NONE_DONE", "都没做过")),
                    QuestionConfig.multi(3, List.of("NONE_DONE"), "JOB_TAGS", null)),
            new QuestionDef(2, 1, "MULTI", "job_reject", "HARD_FILTER", List.of(o("OTHER", "其他"), o("NONE", "没有")),
                    QuestionConfig.multi(null, List.of("NONE"), "JOB_TAGS", new ShowIf("job_history", null, List.of("NONE_DONE")))),
            new QuestionDef(3, 2, "CHOICE", "last_salary", "SOFT_WEIGHT", salaryOptions("没做过/不确定"), null),
            new QuestionDef(4, 2, "CHOICE", "salary_floor", "SOFT_WEIGHT", salaryOptions("不确定"), null),
            new QuestionDef(5, 3, "AREA", "current_area", "SOFT_WEIGHT", List.of(), null),
            new QuestionDef(6, 3, "CHOICE", "commute", "SOFT_WEIGHT",
                    List.of(o("WITHIN_30MIN", "30分钟内"), o("WITHIN_60MIN", "60分钟内"), o("DORM", "能住宿舍"), o("FLEXIBLE", "看情况/不确定")), null),
            new QuestionDef(7, 3, "CHOICE", "commute_cond", "SOFT_WEIGHT",
                    List.of(o("FARTHER", "通勤再远一点"), o("DORM", "可以住宿舍"), o("RELOCATE", "可以外派"), o("UNCLEAR", "说不清")),
                    QuestionConfig.showIf("commute", List.of("FLEXIBLE"))),
            new QuestionDef(8, 3, "CHOICE", "relocate", "HARD_FILTER",
                    List.of(o("SAME_CITY", "同市"), o("SAME_PROVINCE", "省内"), o("OTHER_PROVINCE", "外省"), o("UNSURE", "说不清")),
                    QuestionConfig.showIf("commute_cond", List.of("RELOCATE"))),
            new QuestionDef(9, 4, "NUMBER", "age", "HARD_FILTER", List.of(), QuestionConfig.number(18, 60, "岁")),
            new QuestionDef(10, 5, "MATRIX", "work_conditions", "HARD_FILTER",
                    List.of(o("DAY", "白班"), o("NIGHT", "夜班/两班倒"), o("STAND", "站班"), o("SIT", "坐班"),
                            o("OVERTIME", "每天加班2小时/周末加班"), o("PHYSICAL", "体力活/搬重物")),
                    QuestionConfig.matrix("什么情况下可以？", FOLLOW_UPS)),
            new QuestionDef(11, 6, "CHOICE", "living_plan", "SOFT_WEIGHT",
                    List.of(o("HOME", "住家里/亲戚家，每天通勤"), o("DORM", "住厂里宿舍"), o("RENT", "自己租房"), o("UNSURE", "还没想好/看岗位")), null),
            new QuestionDef(12, 7, "CHOICE", "available_time", "HARD_FILTER",
                    List.of(o("ANYTIME", "随时可以"), o("WITHIN_WEEK", "一周内"), o("WITHIN_MONTH", "一个月内"), o("UNSURE", "还不确定")), null));

    public static Map<String, String> allAccept() {
        Map<String, String> m = new LinkedHashMap<>();
        for (String r : List.of("DAY", "NIGHT", "STAND", "SIT", "OVERTIME", "PHYSICAL")) {
            m.put(r, "ACCEPT");
        }
        return m;
    }

    /** 默认答案：做过电子厂、没有不想做的、上一份和底线都是 5000—6000、住苏州昆山、60 分钟内、30 岁、六项都接受、住宿舍、随时到岗。 */
    public static List<Answer> answers() {
        List<Answer> a = new ArrayList<>();
        a.add(Answer.multi(1, "ELECTRONICS"));
        a.add(Answer.multi(2, "NONE"));
        a.add(Answer.choice(3, "R5000_6000"));
        a.add(Answer.choice(4, "R5000_6000"));
        a.add(Answer.area(5, "江苏省", "苏州市", "昆山市", null));
        a.add(Answer.choice(6, "WITHIN_60MIN"));
        a.add(Answer.number(9, 30));
        a.add(Answer.matrix(10, allAccept(), null));
        a.add(Answer.choice(11, "DORM"));
        a.add(Answer.choice(12, "ANYTIME"));
        return a;
    }

    /** 在默认答案上替换 / 追加若干题的答案；传 seq 为负数表示删掉那一题（如 -2）。 */
    public static List<Answer> answers(Answer... changes) {
        List<Answer> a = answers();
        for (Answer c : changes) {
            a.removeIf(x -> x.seq() == Math.abs(c.seq()));
            if (c.seq() > 0) {
                a.add(c);
            }
        }
        return a;
    }

    public static Answer drop(int seq) {
        return new Answer(-seq, null, null);
    }
}
