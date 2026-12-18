package com.shitu.matching.domain;

import com.shitu.common.enums.DormType;
import com.shitu.common.enums.JobType;
import com.shitu.common.enums.PhysicalLevel;
import com.shitu.matching.domain.MatchProfile.Condition;
import com.shitu.matching.domain.ProfileBuilder.Answer;
import com.shitu.matching.domain.ProfileBuilder.OptionDef;
import com.shitu.matching.domain.ProfileBuilder.QuestionConfig;
import com.shitu.matching.domain.ProfileBuilder.QuestionDef;
import com.shitu.matching.domain.ProfileBuilder.ShowIf;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static com.shitu.matching.domain.V3Fixtures.o;
import static com.shitu.matching.domain.V3Fixtures.sal;
import static org.assertj.core.api.Assertions.assertThat;

/** 题库 v4（D-79，与 V1_8_4__quiz_v4.sql 一致）：工种大类、三档工资、不问住哪儿、身体情况；以及没匹配到时的原因诊断。 */
class QuizV4Test {

    @org.junit.jupiter.api.BeforeAll
    static void loadConfig() throws Exception {
        MatchScorerTest.loadSeedConfig();
    }

    static List<OptionDef> salary(String unknown) {
        return List.of(sal("BELOW_5000", "5000以下", 0, 4999), sal("R5000_7000", "5000—7000", 5000, 7000),
                sal("ABOVE_7000", "7000以上", 7001, 99999), sal("UNKNOWN", unknown, null, null));
    }

    static final List<OptionDef> GROUPS = List.of(o("GRP_LINE", "流水线普工"), o("GRP_SKILLED", "带一点技术的工种"), o("GRP_OTHER", "其他"));

    static List<OptionDef> plus(String code, String label) {
        List<OptionDef> l = new ArrayList<>(GROUPS);
        l.add(o(code, label));
        return l;
    }

    static final List<QuestionDef> QUESTIONS = List.of(
            new QuestionDef(1, 1, "MULTI", "job_history", "SOFT_WEIGHT", plus("NONE_DONE", "都没做过"),
                    QuestionConfig.multi(null, List.of("NONE_DONE"), null, null)),
            new QuestionDef(2, 1, "MULTI", "job_reject", "HARD_FILTER", plus("NONE", "没有"),
                    QuestionConfig.multi(null, List.of("NONE"), null, new ShowIf("job_history", null, List.of("NONE_DONE")))),
            new QuestionDef(3, 2, "CHOICE", "last_salary", "SOFT_WEIGHT", salary("没做过/不确定"), null),
            new QuestionDef(4, 2, "CHOICE", "salary_floor", "SOFT_WEIGHT", salary("不确定"), null),
            new QuestionDef(5, 3, "AREA", "current_area", "SOFT_WEIGHT", List.of(), null),
            new QuestionDef(6, 3, "CHOICE", "commute", "SOFT_WEIGHT",
                    List.of(o("WITHIN_60MIN", "60分钟内"), o("DORM", "能住宿舍"), o("FLEXIBLE", "看情况/不确定")), null),
            new QuestionDef(9, 4, "NUMBER", "age", "HARD_FILTER", List.of(),
                    new QuestionConfig(18, 60, "岁", null, null, null, null, null, null, "BIRTH_YM")),
            new QuestionDef(10, 5, "MATRIX", "work_conditions", "HARD_FILTER",
                    List.of(o("NIGHT", "两班倒"), o("STAND", "站班"), o("OVERTIME", "平时加班或周末加班"), o("PHYSICAL", "体力活或搬重物")),
                    QuestionConfig.matrix("什么情况下可以？", V3Fixtures.FOLLOW_UPS)),
            new QuestionDef(11, 6, "CHOICE", "health", "SOFT_WEIGHT",
                    List.of(o("GOOD", "身体好"), o("MINOR", "小毛病"), o("LIMITED", "有些活干不了"), o("TALK", "想聊")), null),
            new QuestionDef(12, 7, "CHOICE", "available_time", "HARD_FILTER",
                    List.of(o("ANYTIME", "三天内"), o("WITHIN_WEEK", "一周内"), o("WITHIN_MONTH", "一个月内"), o("UNSURE", "还不确定")), null));

    static List<Answer> answers(String history, String reject, String floor, String health) {
        List<Answer> a = new ArrayList<>();
        a.add(Answer.multi(1, history));
        if (reject != null) {
            a.add(Answer.multi(2, reject));
        }
        a.add(Answer.choice(3, "R5000_7000"));
        a.add(Answer.choice(4, floor));
        a.add(Answer.area(5, "江苏省", "苏州市", "昆山市", null));
        a.add(Answer.choice(6, "WITHIN_60MIN"));
        a.add(Answer.number(9, 30));
        a.add(Answer.matrix(10, Map.of("NIGHT", "REJECT", "STAND", "ACCEPT", "OVERTIME", "ACCEPT", "PHYSICAL", "ACCEPT"), null));
        a.add(Answer.choice(11, health));
        a.add(Answer.choice(12, "ANYTIME"));
        return a;
    }

    static MatchProfile build(List<Answer> a) {
        return ProfileBuilder.build(QUESTIONS, a, null, null, null);
    }

    @Test
    void 工种大类展开成具体工种_不问住哪儿_身体情况进画像() {
        MatchProfile p = build(answers("GRP_LINE", "GRP_OTHER", "R5000_7000", "LIMITED"));
        assertThat(p.jobHistory()).containsExactlyInAnyOrder(JobType.ELECTRONICS, JobType.GENERAL, JobType.FOOD, JobType.TEXTILE);
        assertThat(p.jobReject()).containsExactlyInAnyOrder(JobType.LOGISTICS, JobType.CATERING, JobType.CLEANING_SECURITY, JobType.OTHER);
        assertThat(p.salaryFloorMin()).isEqualTo(5000);
        assertThat(p.livingPlan()).as("v4 不问住哪儿").isNull();
        assertThat(p.defaultFlags()).doesNotContain(MatchProfile.Flags.LIVING);
        assertThat(p.health()).isEqualTo(MatchProfile.Health.LIMITED);
        assertThat(p.asked(Condition.DAY)).isFalse();
        assertThat(p.asked(Condition.NIGHT)).isTrue();
        // 摘要：大类收回成一个名字；没问的白班、坐班不写；不出现年龄和工资底线金额
        List<String> tags = ProfileDigest.tags(p);
        assertThat(tags).contains("做过：流水线普工", "绝对不做：物流、餐饮、保洁等其他工作", "上一份到手：5000—7000",
                "接受：站班、加班、体力活", "不接受：夜班 / 两班倒", "身体情况：有些活干不了，对接时先确认", "到岗：三天内 / 随时");
        assertThat(String.join("|", tags)).doesNotContain("居住").doesNotContain("白班").doesNotContain("坐班").doesNotContain("5000 以上");
        assertThat(ReasonText.defaultNotes(p)).contains("招聘老师对接时会先和你确认身体情况适不适合岗位。");
    }

    @Test
    void 都没做过不出追问_题库校验通过_身体情况只提示不过滤() {
        MatchProfile p = build(answers("NONE_DONE", null, "UNKNOWN", "GOOD"));
        assertThat(p.jobNewbie()).isTrue();
        assertThat(p.jobReject()).isEmpty();
        for (QuestionDef q : QUESTIONS) {
            assertThat(ProfileBuilder.checkQuestion(q.questionType(), q.profileField(), q.options(), q.config())).as(q.profileField()).isNull();
            if (!"MATRIX".equals(q.questionType())) {
                q.options().forEach(x -> assertThat(ProfileBuilder.checkOption(q.profileField(), x)).as(x.code()).isNull());
            }
        }
        MatchProfile limited = build(answers("GRP_LINE", "NONE", "R5000_7000", "LIMITED"));
        JobCandidate heavy = MatchScorerTest.job("J1", "C1", b -> b.physicalLevel = PhysicalLevel.HIGH);
        MatchScorer.Outcome o = MatchScorer.match(limited, List.of(heavy), MatchScorerTest.cfg2, true);
        assertThat(o.displayed()).as("身体情况不参与过滤").hasSize(1);
        assertThat(o.displayed().get(0).risks().get(0)).contains("体力要求较高").contains("招聘老师");
    }

    @Test
    void 没匹配到时诊断出原因_并给出先放宽哪一条() {
        EngineConfig cfg = MatchScorerTest.cfg2;
        MatchProfile p = build(answers("GRP_LINE", "NONE", "ABOVE_7000", "GOOD"));
        // 工资底线 7001，岗位到手中值 6150 之下再低一些 → 只有放开工资才有
        JobCandidate low = MatchScorerTest.job("J1", "C1", b -> {
            b.salaryMin = BigDecimal.valueOf(4500);
            b.salaryMax = BigDecimal.valueOf(5200);
        });
        MatchScorer.Outcome o1 = MatchScorer.match(p, List.of(low), cfg, true);
        assertThat(o1.anyDisplayed()).isFalse();
        NoMatchDiagnosis d1 = NoMatchDiagnosis.of(p, List.of(low), cfg, true, MatchScorer.Feedback.NONE, o1);
        assertThat(d1.cause()).isEqualTo(NoMatchDiagnosis.SALARY_FLOOR_HIGH);
        assertThat(d1.relaxField()).isEqualTo("salary_floor");
        assertThat(d1.filtered()).containsEntry("SALARY", 1);

        // 岗位在外市、他没选去外地 → 区域没岗位，建议先放宽路程
        MatchProfile ok = build(answers("GRP_LINE", "NONE", "R5000_7000", "GOOD"));
        JobCandidate far = MatchScorerTest.job("J2", "C1", b -> {
            b.city = "无锡";
            b.district = "新吴";
        });
        MatchScorer.Outcome o2 = MatchScorer.match(ok, List.of(far), cfg, true);
        NoMatchDiagnosis d2 = NoMatchDiagnosis.of(ok, List.of(far), cfg, true, MatchScorer.Feedback.NONE, o2);
        assertThat(d2.cause()).isEqualTo(NoMatchDiagnosis.NO_JOB_IN_AREA);
        assertThat(d2.relaxField()).isEqualTo("commute");

        // 只有夜班岗位、他不接受两班倒 → 硬条件，建议放宽工作条件
        JobCandidate night = MatchScorerTest.job("J3", "C1", b -> b.shift = com.shitu.common.enums.ShiftType.NIGHT);
        MatchScorer.Outcome o3 = MatchScorer.match(ok, List.of(night), cfg, true);
        NoMatchDiagnosis d3 = NoMatchDiagnosis.of(ok, List.of(night), cfg, true, MatchScorer.Feedback.NONE, o3);
        assertThat(d3.cause()).isEqualTo(NoMatchDiagnosis.HARD_FILTER);
        assertThat(d3.relaxField()).isEqualTo("work_conditions");

        // 没有岗位，或在招的都招满了 → 供给不足，没有可放宽的
        MatchScorer.Outcome o4 = MatchScorer.match(ok, List.of(), cfg, true);
        assertThat(NoMatchDiagnosis.of(ok, List.of(), cfg, true, MatchScorer.Feedback.NONE, o4).cause()).isEqualTo(NoMatchDiagnosis.SUPPLY_SHORT);
        JobCandidate full = MatchScorerTest.job("J5", "C1", b -> b.quotaRemaining = 0);
        MatchScorer.Outcome o5 = MatchScorer.match(ok, List.of(full), cfg, true);
        NoMatchDiagnosis d5 = NoMatchDiagnosis.of(ok, List.of(full), cfg, true, MatchScorer.Feedback.NONE, o5);
        assertThat(d5.cause()).isEqualTo(NoMatchDiagnosis.SUPPLY_SHORT);
        assertThat(d5.relaxField()).isNull();

        // 年龄不符：哪条都放不了 → 硬条件，没有建议
        JobCandidate young = MatchScorerTest.job("J6", "C1", b -> b.ageMax = 25);
        MatchScorer.Outcome o6 = MatchScorer.match(ok, List.of(young), cfg, true);
        NoMatchDiagnosis d6 = NoMatchDiagnosis.of(ok, List.of(young), cfg, true, MatchScorer.Feedback.NONE, o6);
        assertThat(d6.cause()).isEqualTo(NoMatchDiagnosis.HARD_FILTER);
        assertThat(d6.relaxField()).isNull();
        assertThat(DormType.NONE).isNotNull();
    }
}
