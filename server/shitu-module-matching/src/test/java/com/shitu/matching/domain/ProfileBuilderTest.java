package com.shitu.matching.domain;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.shitu.common.enums.JobType;
import com.shitu.common.enums.ShiftType;
import com.shitu.matching.domain.MatchProfile.Accept;
import com.shitu.matching.domain.MatchProfile.AvailableTime;
import com.shitu.matching.domain.MatchProfile.CommuteAccept;
import com.shitu.matching.domain.MatchProfile.CommuteCond;
import com.shitu.matching.domain.MatchProfile.Flags;
import com.shitu.matching.domain.MatchProfile.LivingPlan;
import com.shitu.matching.domain.MatchProfile.RelocateAccept;
import com.shitu.matching.domain.ProfileBuilder.Answer;
import com.shitu.matching.domain.ProfileBuilder.OptionDef;
import com.shitu.matching.domain.ProfileBuilder.QuestionConfig;
import com.shitu.matching.domain.ProfileBuilder.QuestionDef;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static com.shitu.matching.domain.V3Fixtures.QUESTIONS;
import static com.shitu.matching.domain.V3Fixtures.allAccept;
import static com.shitu.matching.domain.V3Fixtures.answers;
import static com.shitu.matching.domain.V3Fixtures.drop;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** 题库 v3（V1_7_8__quiz_v3.sql）答案 → 画像；旧题库 v1 / v2 仍能生成（兼容）画像；旧会话的画像 JSON 仍能读出来。 */
class ProfileBuilderTest {

    static MatchProfile build(List<Answer> answers) {
        return ProfileBuilder.build(QUESTIONS, answers, null, null, null);
    }

    @Nested
    class 题库v3 {

        @Test
        void 默认答案生成完整画像() {
            MatchProfile p = build(answers());
            assertThat(p.profileVersion()).isEqualTo(3);
            assertThat(p.legacy()).isNull();
            assertThat(p.jobHistory()).containsExactly(JobType.ELECTRONICS);
            assertThat(p.jobReject()).isEmpty();
            assertThat(p.jobNewbie()).isFalse();
            assertThat(p.lastSalaryRange()).isEqualTo("R5000_6000");
            assertThat(p.salaryFloorMin()).isEqualTo(5001);
            assertThat(p.salaryFloorMax()).isEqualTo(6000);
            assertThat(p.salaryUnsure()).isFalse();
            assertThat(p.currentArea()).isEqualTo(new MatchProfile.Area("江苏省", "苏州市", "昆山市", null));
            assertThat(p.commuteAccept()).isEqualTo(CommuteAccept.WITHIN_60MIN);
            assertThat(p.commuteCond()).isNull();
            assertThat(p.relocateAccept()).isEqualTo(RelocateAccept.NONE);
            assertThat(p.age()).isEqualTo(30);
            for (MatchProfile.Condition c : MatchProfile.Condition.values()) {
                assertThat(p.accept(c)).isEqualTo(Accept.ACCEPT);
            }
            assertThat(p.conditionNotes()).isNull();
            assertThat(p.livingPlan()).isEqualTo(LivingPlan.DORM);
            assertThat(p.availableTime()).isEqualTo(AvailableTime.ANYTIME);
            assertThat(p.defaultFlags()).isEmpty();
        }

        @Test
        void 多选_做过三个工种_排除两个_动态工种编码不在库里也接受() {
            MatchProfile p = build(answers(Answer.multi(1, "ELECTRONICS", "TEXTILE", "OTHER"), Answer.multi(2, "CONSTRUCTION", "CATERING")));
            assertThat(p.jobHistory()).containsExactly(JobType.ELECTRONICS, JobType.TEXTILE, JobType.OTHER);
            assertThat(p.jobReject()).containsExactly(JobType.CONSTRUCTION, JobType.CATERING);
            // 重复的选项去重后再算个数
            assertThat(build(answers(Answer.multi(1, "QC", "QC", "FOOD", "GENERAL"))).jobHistory()).hasSize(3);
        }

        @Test
        void 都没做过_不追问排除项_标记新手() {
            // 第 2 小题不出现：不答可以，答了也忽略
            MatchProfile p = build(answers(Answer.multi(1, "NONE_DONE"), drop(2)));
            assertThat(p.jobNewbie()).isTrue();
            assertThat(p.jobHistory()).isEmpty();
            assertThat(p.jobReject()).isEmpty();
            assertThat(p.defaultFlags()).containsExactly(Flags.NEWBIE);
            assertThat(build(answers(Answer.multi(1, "NONE_DONE"), Answer.multi(2, "FOOD"))).jobReject()).isEmpty();
        }

        @Test
        void 多选校验_超过三个_互斥项同选_选项不存在() {
            assertThatThrownBy(() -> build(answers(Answer.multi(1, "ELECTRONICS", "QC", "FOOD", "GENERAL"))))
                    .hasMessageContaining("第 1 题最多选 3 个");
            assertThatThrownBy(() -> build(answers(Answer.multi(1, "ELECTRONICS", "NONE_DONE"))))
                    .hasMessageContaining("「都没做过」").hasMessageContaining("不能再选别的");
            assertThatThrownBy(() -> build(answers(Answer.multi(2, "FOOD", "NONE"))))
                    .hasMessageContaining("「没有」");
            assertThatThrownBy(() -> build(answers(Answer.multi(1, "PILOT")))).hasMessageContaining("第 1 题选项不存在");
            // 「没有」只属于第二小题，「都没做过」只属于第一小题
            assertThatThrownBy(() -> build(answers(Answer.multi(1, "NONE")))).hasMessageContaining("选项不存在");
        }

        @Test
        void 漏答_提示还差哪几道大题() {
            assertThatThrownBy(() -> build(answers(drop(4), drop(11))))
                    .isInstanceOf(ProfileBuilder.InvalidAnswerException.class)
                    .hasMessageContaining("还有 2 道题没答完").hasMessageContaining("第 2、6 题");
            // 同一大题缺两个小题只算一道
            assertThatThrownBy(() -> build(answers(drop(5), drop(6)))).hasMessageContaining("还有 1 道题没答完（第 3 题）");
            assertThatThrownBy(() -> build(answers(new Answer(1, null, null, null, null, null, List.of(), null))))
                    .hasMessageContaining("第 1 题");
            assertThatThrownBy(() -> build(answers(Answer.choice(6, "X")))).hasMessageContaining("第 3 题选项不存在");
        }

        @Test
        void 工资_底线不确定取上一份的档_两个都不确定留空() {
            MatchProfile derived = build(answers(Answer.choice(3, "R6000_8000"), Answer.choice(4, "UNKNOWN")));
            assertThat(derived.salaryUnsure()).isTrue();
            assertThat(derived.lastSalaryRange()).isEqualTo("R6000_8000");
            assertThat(derived.salaryFloorMin()).isEqualTo(6001);
            assertThat(derived.salaryFloorMax()).isEqualTo(8000);
            assertThat(derived.defaultFlags()).contains(Flags.SALARY);

            MatchProfile both = build(answers(Answer.choice(3, "UNKNOWN"), Answer.choice(4, "UNKNOWN")));
            assertThat(both.salaryUnsure()).isTrue();
            assertThat(both.lastSalaryRange()).isEqualTo("UNKNOWN");
            assertThat(both.salaryFloorMin()).isNull();
            assertThat(both.salaryFloorMax()).isNull();

            // 上一份不确定、底线明确：正常用底线，不算默认策略
            MatchProfile floorOnly = build(answers(Answer.choice(3, "UNKNOWN"), Answer.choice(4, "BELOW_4000")));
            assertThat(floorOnly.salaryUnsure()).isFalse();
            assertThat(floorOnly.salaryFloorMin()).isZero();
            assertThat(floorOnly.salaryFloorMax()).isEqualTo(3999);
            assertThat(floorOnly.defaultFlags()).doesNotContain(Flags.SALARY);
            assertThat(build(answers(Answer.choice(4, "ABOVE_10000"))).salaryFloorMin()).isEqualTo(10001);
        }

        @Test
        void 区域_省市区必填_镇街选填() {
            MatchProfile p = build(answers(Answer.area(5, " 江苏省 ", "苏州市", "昆山市", " 锦溪镇 ")));
            assertThat(p.currentArea()).isEqualTo(new MatchProfile.Area("江苏省", "苏州市", "昆山市", "锦溪镇"));
            assertThatThrownBy(() -> build(answers(Answer.area(5, "江苏省", "苏州市", " ", null))))
                    .hasMessageContaining("第 3 题请选到省、市、区县");
            assertThatThrownBy(() -> build(answers(Answer.area(5, null, "苏州市", "昆山市", null)))).hasMessageContaining("省、市、区县");
            assertThatThrownBy(() -> build(answers(Answer.area(5, "江苏省", "苏州市", "昆山市", "镇".repeat(31)))))
                    .hasMessageContaining("30 个字");
        }

        @Test
        void 通勤看情况才追问_选可以外派才问范围() {
            // 看情况但没答追问 → 漏答
            assertThatThrownBy(() -> build(answers(Answer.choice(6, "FLEXIBLE")))).hasMessageContaining("第 3 题");
            MatchProfile far = build(answers(Answer.choice(6, "FLEXIBLE"), Answer.choice(7, "FARTHER")));
            assertThat(far.commuteAccept()).isEqualTo(CommuteAccept.FLEXIBLE);
            assertThat(far.commuteCond()).isEqualTo(CommuteCond.FARTHER);
            assertThat(far.relocateAccept()).isEqualTo(RelocateAccept.NONE);
            assertThat(far.defaultFlags()).containsExactly(Flags.COMMUTE);

            assertThatThrownBy(() -> build(answers(Answer.choice(6, "FLEXIBLE"), Answer.choice(7, "RELOCATE"))))
                    .hasMessageContaining("第 3 题");
            MatchProfile prov = build(answers(Answer.choice(6, "FLEXIBLE"), Answer.choice(7, "RELOCATE"), Answer.choice(8, "SAME_PROVINCE")));
            assertThat(prov.relocateAccept()).isEqualTo(RelocateAccept.SAME_PROVINCE);
            assertThat(prov.defaultFlags()).containsExactly(Flags.COMMUTE);
            MatchProfile unsure = build(answers(Answer.choice(6, "FLEXIBLE"), Answer.choice(7, "RELOCATE"), Answer.choice(8, "UNSURE")));
            assertThat(unsure.relocateAccept()).isEqualTo(RelocateAccept.UNSURE);
            assertThat(unsure.defaultFlags()).containsExactly(Flags.COMMUTE, Flags.RELOCATE);

            // 没选看情况：追问不出现，就算带了答案也忽略（外派必须是用户自己选了看情况之后才有）
            MatchProfile ignored = build(answers(Answer.choice(7, "RELOCATE"), Answer.choice(8, "OTHER_PROVINCE")));
            assertThat(ignored.commuteCond()).isNull();
            assertThat(ignored.relocateAccept()).isEqualTo(RelocateAccept.NONE);
        }

        @Test
        void 年龄_18到60_实名年龄优先() {
            assertThatThrownBy(() -> build(answers(Answer.number(9, 17)))).hasMessageContaining("第 4 题请填 18–60 岁之间的数");
            assertThatThrownBy(() -> build(answers(Answer.number(9, 61)))).hasMessageContaining("18–60");
            assertThat(build(answers(Answer.number(9, 18))).age()).isEqualTo(18);
            assertThat(build(answers(Answer.number(9, 60))).age()).isEqualTo(60);
            assertThat(ProfileBuilder.build(QUESTIONS, answers(), 41, null, null).age()).as("实名年龄优先于自报").isEqualTo(41);
        }

        @Test
        void 矩阵_每行都要选_看情况带固定追问() {
            Map<String, String> m = allAccept();
            m.remove("SIT");
            assertThatThrownBy(() -> build(answers(Answer.matrix(10, m, null)))).hasMessageContaining("第 5 题「坐班」还没选");
            Map<String, String> bad = allAccept();
            bad.put("DAY", "MAYBE");
            assertThatThrownBy(() -> build(answers(Answer.matrix(10, bad, null)))).hasMessageContaining("「白班」还没选");

            Map<String, String> mixed = new LinkedHashMap<>(allAccept());
            mixed.put("NIGHT", "DEPENDS");
            mixed.put("OVERTIME", "DEPENDS");
            mixed.put("PHYSICAL", "REJECT");
            MatchProfile p = build(answers(Answer.matrix(10, mixed, Map.of("NIGHT", "COMP_TIME", "PHYSICAL", "OCCASIONALLY_OK"))));
            assertThat(p.shiftAccept()).isEqualTo(Accept.ACCEPT);
            assertThat(p.nightShiftAccept()).isEqualTo(Accept.DEPENDS);
            assertThat(p.standAccept()).isEqualTo(Accept.ACCEPT);
            assertThat(p.sitAccept()).isEqualTo(Accept.ACCEPT);
            assertThat(p.overtimeAccept()).isEqualTo(Accept.DEPENDS);
            assertThat(p.physicalAccept()).isEqualTo(Accept.REJECT);
            // 没给追问答案按「说不清」；不是「看情况」的行带了追问也不记
            assertThat(p.conditionNotes()).containsOnly(Map.entry("NIGHT", "COMP_TIME"), Map.entry("OVERTIME", "UNCLEAR"));
            assertThat(p.defaultFlags()).containsExactly(Flags.CONDITION);

            assertThatThrownBy(() -> build(answers(Answer.matrix(10, mixed, Map.of("NIGHT", "给 500 块")))))
                    .hasMessageContaining("追问选项不存在");
        }

        @Test
        void 居住与到岗的不确定都有默认策略标记() {
            MatchProfile p = build(answers(Answer.choice(11, "UNSURE"), Answer.choice(12, "UNSURE")));
            assertThat(p.livingPlan()).isEqualTo(LivingPlan.UNSURE);
            assertThat(p.availableTime()).isEqualTo(AvailableTime.UNSURE);
            assertThat(p.effectiveAvailable()).as("还不确定按一周内，不按随时").isEqualTo(AvailableTime.WITHIN_WEEK);
            assertThat(p.defaultFlags()).containsExactly(Flags.LIVING, Flags.ARRIVAL);
            assertThat(build(answers(Answer.choice(11, "HOME"), Answer.choice(12, "WITHIN_MONTH"))).defaultFlags()).isEmpty();
        }

        @Test
        void 画像JSON来回不丢字段_字段名按原文驼峰() throws Exception {
            ObjectMapper json = new ObjectMapper();
            Map<String, String> mixed = new LinkedHashMap<>(allAccept());
            mixed.put("NIGHT", "DEPENDS");
            MatchProfile p = ProfileBuilder.build(QUESTIONS, answers(Answer.multi(2, "FOOD"), Answer.choice(6, "FLEXIBLE"),
                    Answer.choice(7, "RELOCATE"), Answer.choice(8, "UNSURE"), Answer.matrix(10, mixed, Map.of("NIGHT", "COMP_TIME"))),
                    null, new BigDecimal("120.95"), new BigDecimal("31.38"));
            String raw = json.writeValueAsString(p);
            assertThat(raw).contains("\"profileVersion\":3", "\"jobHistory\":[\"ELECTRONICS\"]", "\"jobReject\":[\"FOOD\"]",
                    "\"jobNewbie\":false", "\"lastSalaryRange\":\"R5000_6000\"", "\"salaryFloorMin\":5001", "\"salaryFloorMax\":6000",
                    "\"salaryUnsure\":false", "\"currentArea\":{\"province\":\"江苏省\",\"city\":\"苏州市\",\"district\":\"昆山市\"}",
                    "\"commuteAccept\":\"FLEXIBLE\"", "\"relocateAccept\":\"UNSURE\"", "\"age\":30", "\"shiftAccept\":\"ACCEPT\"",
                    "\"nightShiftAccept\":\"DEPENDS\"", "\"standAccept\"", "\"sitAccept\"", "\"overtimeAccept\"", "\"physicalAccept\"",
                    "\"conditionNotes\":{\"NIGHT\":\"COMP_TIME\"}", "\"livingPlan\":\"DORM\"", "\"availableTime\":\"ANYTIME\"",
                    "\"defaultFlags\":[\"COMMUTE_DEFAULT\",\"RELOCATE_DEFAULT\",\"CONDITION_DEFAULT\"]");
            assertThat(raw).doesNotContain("legacy");
            assertThat(MatchProfile.read(json, raw)).isEqualTo(p);
        }

        @Test
        void 答案JSON来回不丢字段() throws Exception {
            ObjectMapper json = new ObjectMapper();
            String raw = json.writeValueAsString(answers());
            assertThat(raw).contains("\"codes\":[\"ELECTRONICS\"]", "\"area\":{\"province\":\"江苏省\"", "\"number\":30", "\"matrix\":{");
            List<Answer> back = json.readValue(raw, json.getTypeFactory().constructCollectionType(List.class, Answer.class));
            assertThat(build(back)).isEqualTo(build(answers()));
        }
    }

    // ------------------------------------------------------------------ 旧题库（归档版本重新发布时仍要能用）

    static OptionDef o(String code, String value) {
        return new OptionDef(code, code, null, value, null, null, null);
    }

    static final List<QuestionDef> V1 = List.of(
            new QuestionDef(1, "accept_factory", "HARD_FILTER", List.of(o("A", "YES"), o("B", "MAYBE"), o("C", "NO"))),
            new QuestionDef(2, "locked_region", "HARD_FILTER", List.of(
                    new OptionDef("A", "是", null, "LOCKED", null, null, true), o("B", "ANY"))),
            new QuestionDef(3, "expect_job_type", "SOFT_WEIGHT", List.of(o("A", "ELECTRONICS"), o("B", "GENERAL"),
                    o("C", "WAREHOUSE"), o("D", "MACHINING"), o("E", "QC"), o("F", "ANY"))),
            new QuestionDef(4, "expect_salary", "SOFT_WEIGHT", List.of(
                    new OptionDef("A", "4500-5500", null, null, BigDecimal.valueOf(4500), BigDecimal.valueOf(5500), null),
                    new OptionDef("B", "5500-6500", null, null, BigDecimal.valueOf(5500), BigDecimal.valueOf(6500), null))),
            new QuestionDef(5, "shift_pref", "SOFT_WEIGHT", List.of(o("A", "DAY"), o("B", "TWO_SHIFT"), o("C", "NIGHT"), o("D", "LONG_DAY"))),
            new QuestionDef(6, "dorm_req", "SOFT_WEIGHT", List.of(o("A", "REQUIRED"), o("B", "SMALL_ROOM"), o("C", "AIRCON"), o("D", "NONE"))),
            new QuestionDef(7, "work_years", "SOFT_WEIGHT", List.of(o("A", "0"), o("B", "1"), o("C", "2"), o("D", "3"))));

    static OptionDef row(String code) {
        return new OptionDef(code, code, null, code, null, null, null);
    }

    static final List<QuestionDef> V2 = List.of(V1.get(0), V1.get(1), V1.get(2),
            new QuestionDef(4, "NUMBER", "age", "SOFT_WEIGHT", List.of(), QuestionConfig.number(16, 65, "岁")),
            new QuestionDef(5, "MATRIX", "shift_matrix", "SOFT_WEIGHT",
                    List.of(row("DAY"), row("TWO_SHIFT"), row("NIGHT"), row("LONG_DAY")), QuestionConfig.matrix("什么情况下可以？")),
            new QuestionDef(6, "dorm_req", "SOFT_WEIGHT", List.of(o("A", "NEEDED"), o("B", "NOT_NEEDED"))),
            V1.get(6));

    @Nested
    class 旧题库兼容 {

        @Test
        void v1题目集仍能生成画像_转成v3结构并保留原始内容() {
            MatchProfile p = ProfileBuilder.build(V1, List.of(new Answer(1, "A", null), new Answer(2, "A", "苏州"),
                    new Answer(3, "A", null), new Answer(4, "B", null), new Answer(5, "D", null), new Answer(6, "B", null),
                    new Answer(7, "C", null)), 25, null, null);
            LegacyProfile l = p.legacy();
            assertThat(l).isNotNull();
            assertThat(l.factory()).isEqualTo(LegacyProfile.FactoryWillingness.YES);
            assertThat(l.lockedCity()).isEqualTo("苏州");
            assertThat(l.jobType()).isEqualTo(JobType.ELECTRONICS);
            assertThat(l.salaryMin()).isEqualByComparingTo("5500");
            assertThat(l.shift()).isEqualTo(ShiftType.LONG_DAY);
            assertThat(l.dorm()).isEqualTo(LegacyProfile.DormRequirement.SMALL_ROOM);
            assertThat(l.workYears()).isEqualTo(2);
            // 转换结果
            assertThat(p.jobHistory()).containsExactly(JobType.ELECTRONICS);
            assertThat(p.salaryFloorMin()).isEqualTo(5500);
            assertThat(p.salaryUnsure()).isFalse();
            assertThat(p.currentArea().city()).isEqualTo("苏州");
            assertThat(p.relocateAccept()).isEqualTo(RelocateAccept.NONE);
            assertThat(p.livingPlan()).isEqualTo(LivingPlan.DORM);
            assertThat(p.age()).isEqualTo(25);
            assertThat(p.defaultFlags()).isEmpty();
        }

        @Test
        void v2题目集_班次三态转成新的接受度() {
            MatchProfile p = ProfileBuilder.build(V2, List.of(new Answer(1, "A", null), new Answer(2, "B", null),
                    new Answer(3, "F", null), Answer.number(4, 30),
                    Answer.matrix(5, Map.of("DAY", "ACCEPT", "TWO_SHIFT", "DEPENDS", "NIGHT", "REJECT", "LONG_DAY", "DEPENDS"),
                            Map.of("TWO_SHIFT", "要有调休")),
                    new Answer(6, "B", null), new Answer(7, "A", null)), null, null, null);
            assertThat(p.legacy().shiftTolerance()).containsEntry(ShiftType.NIGHT, LegacyProfile.ShiftTolerance.REJECT);
            assertThat(p.legacy().shiftNotes()).containsEntry(ShiftType.TWO_SHIFT, "要有调休");
            assertThat(p.shiftAccept()).isEqualTo(Accept.ACCEPT);
            assertThat(p.nightShiftAccept()).as("夜班与两班倒取较严的").isEqualTo(Accept.REJECT);
            assertThat(p.overtimeAccept()).as("长白班 → 加班").isEqualTo(Accept.DEPENDS);
            assertThat(p.salaryUnsure()).isTrue();
            assertThat(p.salaryFloorMin()).isNull();
            assertThat(p.jobNewbie()).as("工种都可以 + 没做过").isTrue();
            assertThat(p.relocateAccept()).as("不限地域").isEqualTo(RelocateAccept.OTHER_PROVINCE);
            assertThat(p.livingPlan()).as("不需要住宿 → 自己租房，不触发通勤过滤").isEqualTo(LivingPlan.RENT);
            assertThat(p.age()).isEqualTo(30);
        }

        @Test
        void 旧规则的校验保持不变() {
            assertThatThrownBy(() -> ProfileBuilder.build(V1, List.of(new Answer(1, "A", null)), null, null, null))
                    .hasMessageContaining("6 道题没有回答");
            assertThatThrownBy(() -> ProfileBuilder.build(V1, List.of(new Answer(1, "Z", null)), null, null, null))
                    .hasMessageContaining("选项不存在");
            assertThatThrownBy(() -> ProfileBuilder.build(V1, List.of(new Answer(1, "A", null), new Answer(2, "A", " ")),
                    null, null, null)).hasMessageContaining("城市");
        }

        /** match_session.profile 里真实存过的两种旧结构（没有 profileVersion）：必须能读，不能反序列化报错。 */
        @Test
        void 旧会话的画像JSON仍可读() {
            ObjectMapper json = new ObjectMapper();
            String v1 = "{\"factory\":\"YES\",\"lockedCity\":\"苏州市\",\"jobType\":\"ELECTRONICS\",\"salaryMin\":5500,\"salaryMax\":6500,"
                    + "\"shift\":\"LONG_DAY\",\"dorm\":\"REQUIRED\",\"workYears\":2,\"age\":30,\"lng\":null,\"lat\":null,"
                    + "\"shiftTolerance\":null,\"shiftNotes\":null}";
            MatchProfile a = MatchProfile.read(json, v1);
            assertThat(a.legacy().lockedCity()).isEqualTo("苏州市");
            assertThat(a.legacy().salaryMin()).isEqualByComparingTo("5500");
            assertThat(a.salaryFloorMin()).isEqualTo(5500);

            String v2 = "{\"factory\":\"NO\",\"lockedCity\":null,\"jobType\":null,\"salaryMin\":null,\"salaryMax\":null,\"shift\":null,"
                    + "\"dorm\":\"NONE\",\"workYears\":0,\"age\":41,\"lng\":120.95,\"lat\":31.38,"
                    + "\"shiftTolerance\":{\"DAY\":\"ACCEPT\",\"NIGHT\":\"REJECT\",\"TWO_SHIFT\":\"DEPENDS\",\"LONG_DAY\":\"ACCEPT\"},"
                    + "\"shiftNotes\":{\"TWO_SHIFT\":\"要包住\"}}";
            MatchProfile b = MatchProfile.read(json, v2);
            assertThat(b.legacy().factory()).isEqualTo(LegacyProfile.FactoryWillingness.NO);
            assertThat(b.nightShiftAccept()).isEqualTo(Accept.REJECT);
            assertThat(b.age()).isEqualTo(41);
            assertThat(b.hasLocation()).isTrue();
            // 画像摘要按旧口径输出，不报错
            assertThat(ProfileDigest.tags(a)).contains("接受进厂", "只看苏州市", "想做电子厂组装 / 包装", "需要住宿", "经验 1–3 年");
            assertThat(ProfileDigest.tags(b)).contains("不接受进厂", "地域不限", "夜班不接受", "两班倒（要包住）看情况");
            // 旧答案（只有 seq / code / region / number / matrix / notes）也能读
            assertThatCode(() -> json.readValue("[{\"seq\":1,\"code\":\"A\"},{\"seq\":2,\"code\":\"A\",\"region\":\"苏州\"},"
                    + "{\"seq\":4,\"number\":30},{\"seq\":5,\"matrix\":{\"DAY\":\"ACCEPT\"},\"notes\":{\"DAY\":\"x\"}}]",
                    json.getTypeFactory().constructCollectionType(List.class, Answer.class))).doesNotThrowAnyException();
        }
    }

    @Nested
    class 企业侧画像摘要 {

        @Test
        void 只给档位和是否不确定_不给底线金额和年龄() {
            Map<String, String> mixed = new LinkedHashMap<>(allAccept());
            mixed.put("NIGHT", "DEPENDS");
            mixed.put("PHYSICAL", "REJECT");
            MatchProfile p = build(answers(Answer.multi(1, "ELECTRONICS", "QC"), Answer.multi(2, "CONSTRUCTION"),
                    Answer.choice(3, "R6000_8000"), Answer.choice(4, "R8000_10000"), Answer.area(5, "江苏省", "苏州市", "昆山市", "锦溪镇"),
                    Answer.choice(6, "FLEXIBLE"), Answer.choice(7, "RELOCATE"), Answer.choice(8, "SAME_PROVINCE"),
                    Answer.matrix(10, mixed, Map.of("NIGHT", "OCCASIONALLY_OK")), Answer.choice(11, "RENT"),
                    Answer.choice(12, "WITHIN_WEEK")));
            List<String> tags = ProfileDigest.tags(p);
            assertThat(tags).containsExactly(
                    "做过：电子厂组装 / 包装、质检 / 品管",
                    "绝对不做：建筑 / 装修",
                    "上一份到手：6000—8000",
                    "最低工资要求：已填（金额不展示）",
                    "现住：江苏省苏州市昆山市锦溪镇",
                    "通勤：看情况（可以外派：省内）",
                    "接受：白班、站班、坐班、加班",
                    "看情况：夜班 / 两班倒（偶尔可以）",
                    "不接受：体力活",
                    "居住：自己租房",
                    "到岗：一周内");
            String all = String.join("|", tags);
            assertThat(all).doesNotContain("8001").doesNotContain("10000").doesNotContain("30 岁").doesNotContain("岁");

            List<String> unsure = ProfileDigest.tags(build(answers(Answer.multi(1, "NONE_DONE"), drop(2), Answer.choice(3, "UNKNOWN"),
                    Answer.choice(4, "UNKNOWN"))));
            assertThat(unsure).contains("没做过这类工作（新手）", "上一份到手：没做过 / 不确定", "最低工资要求：不确定", "通勤：60 分钟内",
                    "接受：白班、夜班 / 两班倒、站班、坐班、加班、体力活", "居住：住厂里宿舍", "到岗：三天内 / 随时");
        }
    }
}
