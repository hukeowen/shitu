package com.shitu.matching.domain;

import com.shitu.common.enums.DormType;
import com.shitu.common.enums.JobType;
import com.shitu.common.enums.LatestArrival;
import com.shitu.common.enums.MealType;
import com.shitu.common.enums.OvertimeReq;
import com.shitu.common.enums.PhysicalLevel;
import com.shitu.common.enums.ShiftType;
import com.shitu.common.enums.StandType;

import java.math.BigDecimal;
import java.util.List;

/**
 * 参与匹配的岗位（已经过「范围」筛选：私域 = 本公司，公域 = 全平台）。字段多，用 {@link Builder} 构造。
 *
 * @param projectId          所属项目（同公司同项目最多展示 2 个）
 * @param province           项目所在省 / 市 / 区县（没有定位时按行政区估通勤）
 * @param jobTags            工种标签（至少 1 个）
 * @param factoryJob         是否进厂岗位（只有旧版画像的「不接受进厂」会用到）
 * @param salaryMin          月综合到手工资区间
 * @param nightAllowance     薪资结构里有夜班相关的计薪项
 * @param tagsComplete       结构化标签是否齐全；不齐不进推荐池
 * @param recruiting         岗位状态是否为招聘中
 * @param companyBlocked     公司不是正常经营状态 / 被取消收费服务权限（D-24）→ 不参与匹配
 * @param jobWeight          岗位权重（每日任务算好）：不再参与排序，≤ 0 时不进推荐
 * @param companyCreditScore 公司诚信分（运营微调 / 低于 30 不进推荐）
 * @param postedDays         挂岗天数（上架 / 恢复招聘至今）
 * @param complaintVerified  核实属实的投诉数（≥ 3 不进推荐）
 */
public record JobCandidate(String jobId, String companyId, String projectId, String title,
                           String province, String city, String district, BigDecimal lng, BigDecimal lat,
                           List<JobType> jobTags, boolean factoryJob, BigDecimal salaryMin, BigDecimal salaryMax,
                           ShiftType shift, StandType standType, PhysicalLevel physicalLevel, OvertimeReq overtimeReq,
                           DormType dormType, MealType mealType, LatestArrival latestArrival,
                           boolean newbieFriendly, boolean trainingProvided, boolean nightAllowance,
                           boolean tagsComplete, int ageMin, int ageMax, int quotaRemaining,
                           boolean recruiting, boolean companyBlocked, BigDecimal jobWeight,
                           int companyCreditScore, int postedDays, int complaintVerified) {

    public JobCandidate {
        jobTags = jobTags == null ? List.of() : List.copyOf(jobTags);
    }

    public boolean hasLocation() {
        return lng != null && lat != null;
    }

    /** 有宿舍（收费或不收费）。 */
    public boolean hasDorm() {
        return dormType == DormType.PROVIDED_FREE || dormType == DormType.PROVIDED_PAID;
    }

    /** 有住宿条件：有宿舍，或不提供宿舍但有租房补助。 */
    public boolean hasLivingSupport() {
        return hasDorm() || dormType == DormType.SUBSIDY;
    }

    /** 夜班或两班倒。 */
    public boolean nightShift() {
        return shift == ShiftType.NIGHT || shift == ShiftType.TWO_SHIFT;
    }

    /** 需要经常加班：长白班，或加班要求为每天 2 小时 / 周末 / 较多。 */
    public boolean needsOvertime() {
        return shift == ShiftType.LONG_DAY || overtimeReq == OvertimeReq.DAILY_2H || overtimeReq == OvertimeReq.WEEKEND
                || overtimeReq == OvertimeReq.HIGH;
    }

    /** 急招：要求随时到岗。 */
    public boolean urgent() {
        return latestArrival == LatestArrival.ANYTIME;
    }

    /** 月综合到手工资的区间中值（与底线比较用）。 */
    public BigDecimal payMid() {
        BigDecimal min = salaryMin == null ? BigDecimal.ZERO : salaryMin;
        BigDecimal max = salaryMax == null ? min : salaryMax;
        return min.add(max).divide(BigDecimal.valueOf(2), 0, java.math.RoundingMode.HALF_UP);
    }

    public static Builder builder(String jobId, String companyId) {
        Builder b = new Builder();
        b.jobId = jobId;
        b.companyId = companyId;
        return b;
    }

    public Builder toBuilder() {
        Builder b = new Builder();
        b.jobId = jobId;
        b.companyId = companyId;
        b.projectId = projectId;
        b.title = title;
        b.province = province;
        b.city = city;
        b.district = district;
        b.lng = lng;
        b.lat = lat;
        b.jobTags = jobTags;
        b.factoryJob = factoryJob;
        b.salaryMin = salaryMin;
        b.salaryMax = salaryMax;
        b.shift = shift;
        b.standType = standType;
        b.physicalLevel = physicalLevel;
        b.overtimeReq = overtimeReq;
        b.dormType = dormType;
        b.mealType = mealType;
        b.latestArrival = latestArrival;
        b.newbieFriendly = newbieFriendly;
        b.trainingProvided = trainingProvided;
        b.nightAllowance = nightAllowance;
        b.tagsComplete = tagsComplete;
        b.ageMin = ageMin;
        b.ageMax = ageMax;
        b.quotaRemaining = quotaRemaining;
        b.recruiting = recruiting;
        b.companyBlocked = companyBlocked;
        b.jobWeight = jobWeight;
        b.companyCreditScore = companyCreditScore;
        b.postedDays = postedDays;
        b.complaintVerified = complaintVerified;
        return b;
    }

    /** 可变构造器；默认值是一个「什么都正常」的招聘中岗位。 */
    public static final class Builder {
        public String jobId;
        public String companyId;
        public String projectId;
        public String title;
        public String province;
        public String city;
        public String district;
        public BigDecimal lng;
        public BigDecimal lat;
        public List<JobType> jobTags = List.of();
        public boolean factoryJob = true;
        public BigDecimal salaryMin;
        public BigDecimal salaryMax;
        public ShiftType shift;
        public StandType standType;
        public PhysicalLevel physicalLevel;
        public OvertimeReq overtimeReq;
        public DormType dormType;
        public MealType mealType;
        public LatestArrival latestArrival;
        public boolean newbieFriendly;
        public boolean trainingProvided;
        public boolean nightAllowance;
        public boolean tagsComplete = true;
        public int ageMin = 18;
        public int ageMax = 60;
        public int quotaRemaining;
        public boolean recruiting = true;
        public boolean companyBlocked;
        public BigDecimal jobWeight = BigDecimal.ONE;
        public int companyCreditScore = 80;
        public int postedDays;
        public int complaintVerified;

        public JobCandidate build() {
            return new JobCandidate(jobId, companyId, projectId, title, province, city, district, lng, lat, jobTags,
                    factoryJob, salaryMin, salaryMax, shift, standType, physicalLevel, overtimeReq, dormType, mealType,
                    latestArrival, newbieFriendly, trainingProvided, nightAllowance, tagsComplete, ageMin, ageMax,
                    quotaRemaining, recruiting, companyBlocked, jobWeight, companyCreditScore, postedDays, complaintVerified);
        }
    }
}
