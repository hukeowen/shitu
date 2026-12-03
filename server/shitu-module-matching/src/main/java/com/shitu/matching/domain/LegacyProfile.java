package com.shitu.matching.domain;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.shitu.common.enums.JobType;
import com.shitu.common.enums.ShiftType;

import java.math.BigDecimal;
import java.util.Map;

/**
 * 旧版求职画像（题库 v1 / v2，D-65 之前的匹配会话里存的就是这个结构）。只读：新匹配不再生成它，
 * 历史回放、经纪人报告读到旧会话时先反序列化成本记录，再用 {@link MatchProfile#fromLegacy} 转成新结构参与打分，
 * 原始内容保留在 {@link MatchProfile#legacy()} 里供画像摘要按旧口径展示。
 *
 * @param factory        Q1 进厂意愿
 * @param lockedCity     Q2 只看某城市时的城市名；null = 不限
 * @param jobType        Q3 期望工种；null = 都可以
 * @param salaryMin      v1 Q4 期望月综合收入下限；v2 不问，为 null
 * @param salaryMax      v1 Q4 期望月综合收入上限
 * @param shift          v1 Q5 可接受班次（单选）；v2 为 null
 * @param dorm           Q6 住宿要求（v2 的「需要 / 不需要」= REQUIRED / NONE）
 * @param workYears      Q7 相关经验档位：0 没做过 / 1 一年内 / 2 一到三年 / 3 三年以上
 * @param age            实名年龄优先；未实名时用 v2 Q4 自报年龄；都没有为 null
 * @param shiftTolerance v2 Q5 每种班次 接受 / 不接受 / 看情况；v1 为 null
 * @param shiftNotes     v2 Q5 选「看情况」时补充的「什么情况下可以」
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record LegacyProfile(FactoryWillingness factory, String lockedCity, JobType jobType,
                            BigDecimal salaryMin, BigDecimal salaryMax, ShiftType shift, DormRequirement dorm,
                            int workYears, Integer age, BigDecimal lng, BigDecimal lat,
                            Map<ShiftType, ShiftTolerance> shiftTolerance, Map<ShiftType, String> shiftNotes) {

    public enum FactoryWillingness { YES, MAYBE, NO }

    public enum DormRequirement { REQUIRED, SMALL_ROOM, AIRCON, NONE }

    public enum ShiftTolerance { ACCEPT, REJECT, DEPENDS }

    @JsonCreator
    public LegacyProfile {
        shiftTolerance = shiftTolerance == null || shiftTolerance.isEmpty() ? null : Map.copyOf(shiftTolerance);
        shiftNotes = shiftNotes == null || shiftNotes.isEmpty() ? null : Map.copyOf(shiftNotes);
    }

    /** 题库 v1 的画像（没有班次三态）。 */
    public LegacyProfile(FactoryWillingness factory, String lockedCity, JobType jobType, BigDecimal salaryMin,
                         BigDecimal salaryMax, ShiftType shift, DormRequirement dorm, int workYears, Integer age,
                         BigDecimal lng, BigDecimal lat) {
        this(factory, lockedCity, jobType, salaryMin, salaryMax, shift, dorm, workYears, age, lng, lat, null, null);
    }

    /** 放宽进厂意愿与地域锁定。 */
    LegacyProfile loosened() {
        return new LegacyProfile(FactoryWillingness.YES, null, jobType, salaryMin, salaryMax, shift, dorm, workYears, age,
                lng, lat, shiftTolerance, shiftNotes);
    }
}
