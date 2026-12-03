package com.shitu.matching.quiz;

import com.shitu.common.exception.BizException;
import com.shitu.matching.domain.ProfileBuilder.OptionDef;
import com.shitu.matching.domain.ProfileBuilder.QuestionConfig;
import com.shitu.matching.domain.ProfileBuilder.QuestionDef;
import com.shitu.matching.domain.ProfileBuilder.ShowIf;
import com.shitu.matching.domain.V3Fixtures;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.function.UnaryOperator;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 题库保存 / 发布校验：题库 v3（V1_7_8__quiz_v3.sql）的结构能通过，题型、追问依赖、大题数、禁用词等错误会被拦下；
 * 旧结构（题库 v2）仍按旧规则校验，归档版本还能复制编辑。
 */
class QuizServiceValidateTest {

    static OptionDef o(String code, String label, String value) {
        return new OptionDef(code, label, null, value, null, null, null);
    }

    static QuizService.QuestionView view(QuestionDef d, String stem) {
        return new QuizService.QuestionView(d.seq(), d.groupNo(), d.questionType(), stem, null, d.profileField(), d.matchRole(),
                d.options(), d.config());
    }

    static List<QuizService.QuestionView> v3() {
        List<QuizService.QuestionView> qs = new ArrayList<>();
        for (QuestionDef d : V3Fixtures.QUESTIONS) {
            qs.add(view(d, "第 " + d.seq() + " 行的题干"));
        }
        return qs;
    }

    /** 把第 seq 行换掉。 */
    static List<QuizService.QuestionView> v3(int seq, UnaryOperator<QuizService.QuestionView> f) {
        List<QuizService.QuestionView> qs = v3();
        qs.set(seq - 1, f.apply(qs.get(seq - 1)));
        return qs;
    }

    static QuizService.QuestionView copy(QuizService.QuestionView q, String type, String stem, List<OptionDef> options,
                                         QuestionConfig config) {
        return new QuizService.QuestionView(q.seq(), q.groupNo(), type, stem, q.hint(), q.profileField(), q.matchRole(), options, config);
    }

    @Test
    void 题库v3结构通过校验() {
        assertThatCode(() -> QuizService.validate(v3())).doesNotThrowAnyException();
    }

    @Test
    void v3_题型与画像字段对不上被拦下() {
        assertThatThrownBy(() -> QuizService.validate(v3(1, q -> copy(q, "CHOICE", q.stem(), q.options(), q.config()))))
                .isInstanceOf(BizException.class).hasMessageContaining("第 1 题").hasMessageContaining("多选题");
        assertThatThrownBy(() -> QuizService.validate(v3(5, q -> copy(q, "CHOICE", q.stem(), List.of(o("A", "甲", "A"), o("B", "乙", "B")), null))))
                .hasMessageContaining("区域选择题");
        assertThatThrownBy(() -> QuizService.validate(v3(9, q -> copy(q, "CHOICE", q.stem(), List.of(o("A", "甲", "A"), o("B", "乙", "B")), null))))
                .hasMessageContaining("数字题");
        assertThatThrownBy(() -> QuizService.validate(v3(10, q -> copy(q, "CHOICE", q.stem(), q.options(), null))))
                .hasMessageContaining("矩阵题");
        assertThatThrownBy(() -> QuizService.validate(v3(6, q -> copy(q, "MULTI", q.stem(), q.options(), null))))
                .hasMessageContaining("第 3 题").hasMessageContaining("单选题");
    }

    @Test
    void v3_年龄只收18到60_多选个数与追问依赖() {
        assertThatThrownBy(() -> QuizService.validate(v3(9, q -> copy(q, "NUMBER", q.stem(), List.of(), QuestionConfig.number(16, 65, "岁")))))
                .hasMessageContaining("第 4 题").hasMessageContaining("18–60");
        assertThatThrownBy(() -> QuizService.validate(v3(1, q -> copy(q, "MULTI", q.stem(), q.options(),
                QuestionConfig.multi(0, List.of("NONE_DONE"), "JOB_TAGS", null))))).hasMessageContaining("1–10");
        // 追问依赖的题目必须排在它前面
        assertThatThrownBy(() -> QuizService.validate(v3(7, q -> copy(q, "CHOICE", q.stem(), q.options(),
                QuestionConfig.showIf("living_plan", List.of("DORM")))))).hasMessageContaining("第 3 题").hasMessageContaining("排在它前面");
        assertThatThrownBy(() -> QuizService.validate(v3(2, q -> copy(q, "MULTI", q.stem(), q.options(),
                QuestionConfig.multi(null, List.of("NONE"), "JOB_TAGS", new ShowIf("job_reject", null, List.of("NONE")))))))
                .hasMessageContaining("排在它前面");
    }

    @Test
    void v3_大题不超过7道_大题号递增_必须的题不能缺() {
        // 把通勤追问起的每一行大题号都加 1：一共 8 道大题
        List<QuizService.QuestionView> eight = v3();
        for (int i = 6; i < eight.size(); i++) {
            QuizService.QuestionView q = eight.get(i);
            eight.set(i, new QuizService.QuestionView(q.seq(), q.groupNo() + 1, q.questionType(), q.stem(), null, q.profileField(),
                    q.matchRole(), q.options(), q.config()));
        }
        assertThatThrownBy(() -> QuizService.validate(eight)).isInstanceOf(BizException.class).hasMessageContaining("7");

        List<QuizService.QuestionView> disorder = v3();
        QuizService.QuestionView q6 = disorder.get(5);
        disorder.set(5, new QuizService.QuestionView(6, 2, q6.questionType(), q6.stem(), null, q6.profileField(), q6.matchRole(),
                q6.options(), q6.config()));
        assertThatThrownBy(() -> QuizService.validate(disorder)).hasMessageContaining("大题号从小到大");

        List<QuizService.QuestionView> missing = v3();
        missing.remove(11);
        assertThatThrownBy(() -> QuizService.validate(missing)).hasMessageContaining("缺少必须的题目：available_time");
        // 追问（通勤追问 / 外派范围）可以不要
        List<QuizService.QuestionView> noFollowUps = v3();
        noFollowUps.remove(7);
        noFollowUps.remove(6);
        assertThatCode(() -> QuizService.validate(noFollowUps)).doesNotThrowAnyException();
    }

    @Test
    void v3_题干和选项里不能出现禁用词() {
        assertThatThrownBy(() -> QuizService.validate(v3(4, q -> copy(q, q.questionType(), "你的期望薪资是多少？", q.options(), q.config()))))
                .isInstanceOf(BizException.class).hasMessageContaining("第 2 题").hasMessageContaining("期望薪资");
        assertThatThrownBy(() -> QuizService.validate(v3(11, q -> copy(q, q.questionType(), q.stem(),
                List.of(o("HOME", "住家里", "HOME"), o("DORM", "包住", "DORM"), o("RENT", "自己租房", "RENT"), o("UNSURE", "还没想好", "UNSURE")),
                null)))).hasMessageContaining("第 6 题").hasMessageContaining("包住");
        assertThatThrownBy(() -> QuizService.validate(v3(12, q -> copy(q, q.questionType(), "今天就能到吗？", q.options(), q.config()))))
                .hasMessageContaining("今天就能到");
    }

    // ------------------------------------------------------------------ 旧结构（题库 v2）

    static List<QuizService.QuestionView> v2() {
        List<QuizService.QuestionView> qs = new ArrayList<>();
        qs.add(new QuizService.QuestionView(1, "JUDGE", "你能接受进工厂上班吗？", null, "accept_factory", "HARD_FILTER",
                List.of(o("A", "能", "YES"), o("B", "试试", "MAYBE"), o("C", "不能", "NO"))));
        qs.add(new QuizService.QuestionView(2, "JUDGE", "是否只考虑某个城市？", null, "locked_region", "HARD_FILTER",
                List.of(new OptionDef("A", "是", null, "LOCKED", null, null, true), o("B", "不限", "ANY"))));
        qs.add(new QuizService.QuestionView(3, "CHOICE", "你想做哪一类工种？", null, "expect_job_type", "SOFT_WEIGHT",
                List.of(o("A", "电子", "ELECTRONICS"), o("F", "都可以", "ANY"))));
        qs.add(new QuizService.QuestionView(4, "NUMBER", "你今年多大？", null, "age", "SOFT_WEIGHT", List.of(),
                QuestionConfig.number(16, 65, "岁")));
        qs.add(new QuizService.QuestionView(5, "MATRIX", "这几种班你能不能上？", null, "shift_matrix", "SOFT_WEIGHT",
                List.of(o("DAY", "白班", "DAY"), o("TWO_SHIFT", "两班倒", "TWO_SHIFT"), o("NIGHT", "夜班", "NIGHT"),
                        o("LONG_DAY", "长白班", "LONG_DAY")), QuestionConfig.matrix("什么情况下可以？")));
        qs.add(new QuizService.QuestionView(6, "CHOICE", "要不要厂里安排住？", null, "dorm_req", "SOFT_WEIGHT",
                List.of(o("A", "需要", "NEEDED"), o("B", "不需要", "NOT_NEEDED"))));
        qs.add(new QuizService.QuestionView(7, "CHOICE", "相关工作做过多久？", null, "work_years", "SOFT_WEIGHT",
                List.of(o("A", "没做过", "0"), o("B", "1 年以内", "1"))));
        return qs;
    }

    @Test
    void 题库v2结构仍能通过校验() {
        assertThatCode(() -> QuizService.validate(v2())).doesNotThrowAnyException();
    }

    @Test
    void v2_数字题矩阵题参数错误被拦下() {
        List<QuizService.QuestionView> badAge = v2();
        badAge.set(3, new QuizService.QuestionView(4, "NUMBER", "你今年多大？", null, "age", "SOFT_WEIGHT", List.of(),
                QuestionConfig.number(10, 70, "岁")));
        assertThatThrownBy(() -> QuizService.validate(badAge)).isInstanceOf(BizException.class).hasMessageContaining("16–65");

        List<QuizService.QuestionView> badShift = v2();
        badShift.set(4, new QuizService.QuestionView(5, "MATRIX", "班次？", null, "shift_matrix", "SOFT_WEIGHT",
                List.of(o("DAY", "白班", "DAY"), o("X", "周末班", "WEEKEND")), null));
        assertThatThrownBy(() -> QuizService.validate(badShift)).isInstanceOf(BizException.class).hasMessageContaining("不合法");

        List<QuizService.QuestionView> wrongType = v2();
        wrongType.set(3, new QuizService.QuestionView(4, "CHOICE", "你今年多大？", null, "age", "SOFT_WEIGHT",
                List.of(o("A", "18-25", "1"), o("B", "26-35", "2"))));
        assertThatThrownBy(() -> QuizService.validate(wrongType)).isInstanceOf(BizException.class).hasMessageContaining("数字题");
    }
}
