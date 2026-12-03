package com.shitu.job;

import com.shitu.common.enums.DormType;
import com.shitu.common.enums.JobStatus;
import com.shitu.common.enums.JobType;
import com.shitu.common.enums.LatestArrival;
import com.shitu.common.enums.MealType;
import com.shitu.common.enums.OvertimeReq;
import com.shitu.common.enums.PayFrequency;
import com.shitu.common.enums.PhysicalLevel;
import com.shitu.common.enums.SalaryPart;
import com.shitu.common.enums.ShiftType;
import com.shitu.common.enums.StandType;
import com.shitu.common.exception.BizException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class JobRulesTest {

    /** 可变的岗位表单，改一两个字段再 {@link #cmd()}。 */
    static class Form {
        String projectId = "P1";
        String title = "SMT 操作工";
        List<JobType> jobTags = List.of(JobType.ELECTRONICS);
        BigDecimal salaryMin = new BigDecimal("5500");
        BigDecimal salaryMax = new BigDecimal("6800");
        PayFrequency payFrequency = PayFrequency.MONTHLY;
        List<SalaryPart> salaryStructure = List.of(SalaryPart.BASE, SalaryPart.OVERTIME);
        ShiftType shiftType = ShiftType.LONG_DAY;
        StandType standType = StandType.MIXED;
        PhysicalLevel physicalLevel = PhysicalLevel.MEDIUM;
        OvertimeReq overtimeReq = OvertimeReq.DAILY_2H;
        DormType dormType = DormType.PROVIDED_FREE;
        MealType mealType = MealType.FREE_MEAL;
        Integer ageMin = 18;
        Integer ageMax = 45;
        LatestArrival latestArrival = LatestArrival.WITHIN_WEEK;
        Boolean newbieFriendly = true;
        Boolean trainingProvided = true;
        String duties = "贴片机上下料";
        String interviewAddress = "昆山东门";
        Integer quotaTotal = 30;

        JobService.JobCommand cmd() {
            return new JobService.JobCommand(projectId, title, jobTags, true, salaryMin, salaryMax, payFrequency, salaryStructure,
                    shiftType, standType, physicalLevel, overtimeReq, dormType, 6, true, false, mealType, 0, ageMin, ageMax,
                    latestArrival, newbieFriendly, trainingProvided, duties, null, List.of("身份证"), null, interviewAddress,
                    "工作日 09:00", quotaTotal);
        }
    }

    static JobService.JobCommand with(java.util.function.Consumer<Form> f) {
        Form form = new Form();
        f.accept(form);
        return form.cmd();
    }

    @Test
    void 合法岗位通过校验() {
        assertThatCode(() -> JobService.validate(new Form().cmd())).doesNotThrowAnyException();
        assertThat(JobService.missingTags(new Form().cmd())).isEmpty();
    }

    @Test
    void 薪资下限不能高于上限() {
        assertThatThrownBy(() -> JobService.validate(with(f -> f.salaryMin = new BigDecimal("7000"))))
                .isInstanceOf(BizException.class).hasMessageContaining("薪资的下限不能高于上限");
        assertThatCode(() -> JobService.validate(with(f -> f.salaryMin = new BigDecimal("6800")))).doesNotThrowAnyException();
    }

    @Test
    void 年龄_下限不能大于上限_只能在18到60之间_不填用默认() {
        assertThatThrownBy(() -> JobService.validate(with(f -> {
            f.ageMin = 46;
            f.ageMax = 45;
        }))).isInstanceOf(BizException.class).hasMessageContaining("年龄下限不能大于年龄上限");
        assertThatThrownBy(() -> JobService.validate(with(f -> f.ageMin = 17))).hasMessageContaining("18–60");
        assertThatThrownBy(() -> JobService.validate(with(f -> f.ageMax = 61))).hasMessageContaining("18–60");
        assertThatCode(() -> JobService.validate(with(f -> {
            f.ageMin = 18;
            f.ageMax = 60;
        }))).doesNotThrowAnyException();
        assertThatCode(() -> JobService.validate(with(f -> {
            f.ageMin = null;
            f.ageMax = null;
        }))).doesNotThrowAnyException();
    }

    @Test
    void 名额范围() {
        assertThatThrownBy(() -> JobService.validate(with(f -> f.quotaTotal = 0))).hasMessageContaining("名额");
    }

    @Test
    void 缺少面试地址或职责() {
        assertThatThrownBy(() -> JobService.validate(with(f -> f.interviewAddress = " "))).hasMessageContaining("面试地址");
        assertThatThrownBy(() -> JobService.validate(with(f -> f.duties = null))).hasMessageContaining("职责");
    }

    @Test
    void 标签缺失拒绝提交_并指出缺哪几项() {
        assertThatThrownBy(() -> JobService.validate(with(f -> {
            f.standType = null;
            f.latestArrival = null;
        }))).isInstanceOf(BizException.class).hasMessageContaining("岗位标签还没填完整")
                .hasMessageContaining("缺：站坐类型、最晚到岗要求").hasMessageContaining("补齐后才能提交审核");
        assertThat(JobService.missingTags(with(f -> {
            f.jobTags = List.of();
            f.payFrequency = null;
            f.salaryStructure = null;
            f.shiftType = null;
            f.standType = null;
            f.physicalLevel = null;
            f.overtimeReq = null;
            f.dormType = null;
            f.mealType = null;
            f.latestArrival = null;
            f.newbieFriendly = null;
            f.trainingProvided = null;
        }))).containsExactly("工种标签", "发薪方式", "薪资结构", "班次", "站坐类型", "体力强度", "加班要求", "住宿条件", "餐饮条件",
                "最晚到岗要求", "是否新手友好", "是否提供培训");
        // 「待确认」是合法取值，不算缺
        assertThatCode(() -> JobService.validate(with(f -> {
            f.dormType = DormType.UNKNOWN;
            f.mealType = MealType.UNKNOWN;
        }))).doesNotThrowAnyException();
        assertThatThrownBy(() -> JobService.validate(with(f -> f.jobTags = List.of(JobType.ELECTRONICS, JobType.GENERAL, JobType.QC,
                JobType.FOOD, JobType.LOGISTICS, JobType.WAREHOUSE)))).hasMessageContaining("工种标签最多选 5 个");
    }

    @Test
    void 有无宿舍由住宿条件推出() {
        assertThat(JobService.hasDorm(DormType.PROVIDED_FREE)).isTrue();
        assertThat(JobService.hasDorm(DormType.PROVIDED_PAID)).isTrue();
        assertThat(JobService.hasDorm(DormType.SUBSIDY)).isFalse();
        assertThat(JobService.hasDorm(DormType.NONE)).isFalse();
        assertThat(JobService.hasDorm(DormType.UNKNOWN)).isFalse();
        assertThat(JobService.hasDorm(null)).isFalse();
    }

    @ParameterizedTest
    @EnumSource(JobStatus.class)
    void 每个状态都有明确的可用操作(JobStatus s) {
        assertThat(JobService.tenantActions(s)).isNotNull();
        assertThat(JobService.opsActions(s)).isNotNull();
    }

    @Test
    void 只有招聘中可暂停_只有暂停可恢复_下架后只能编辑重新提交() {
        assertThat(JobService.tenantActions(JobStatus.RECRUITING)).contains("PAUSE").doesNotContain("RESUME");
        assertThat(JobService.tenantActions(JobStatus.PAUSED)).contains("RESUME").doesNotContain("PAUSE");
        assertThat(JobService.tenantActions(JobStatus.OFFLINE)).containsExactly("EDIT");
        assertThat(JobService.tenantActions(JobStatus.FORCE_OFFLINE)).containsExactly("EDIT");
        assertThat(JobService.opsActions(JobStatus.PENDING_AUDIT)).contains("APPROVE", "REJECT");
    }
}
