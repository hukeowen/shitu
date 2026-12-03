package com.shitu.matching.domain;

import com.fasterxml.jackson.annotation.JsonAlias;

import java.math.BigDecimal;
import java.util.List;
import java.util.Objects;

/**
 * 匹配引擎参数（{@code engine_config.config} JSON，平台中台 P-13 可调，版本化），由 Jackson 直接反序列化。
 * <p>D-65 打分规则 v2 用到的是：{@link #factorWeights}（六项软打分满分）、{@link #adjust}（运营微调）、
 * {@link #displayThreshold}、{@link #levelHigh} / {@link #levelMedium}（三档匹配度分界）、{@link #resultCount}、
 * {@link #maxPerProject}、{@link #maxPerCompanyPublic}。
 * <p>{@link #decay} / {@link #lowConversion} / {@link #credit} / {@link #penalty} / {@link #quota} / {@link #newJobBoost}
 * 只给岗位权重任务（JobWeightTask）用：权重不再参与排序，但权重为 0（处罚停推等）的岗位仍不进推荐。
 * {@link #distanceScore} 已不再使用，保留字段只为兼容旧版本配置。
 *
 * @param maxPerProject 同一公司同一项目最多出现几个岗位（旧配置没有时按 2）
 * @param levelHigh     匹配度「较高」的最低分（旧配置没有时按 85）
 * @param levelMedium   匹配度「中等」的最低分（旧配置没有时按 70）
 * @param adjust        运营微调（旧配置没有时用默认值）
 */
public record EngineConfig(FactorWeights factorWeights,
                           List<DistanceTier> distanceScore,
                           List<DecayTier> decay,
                           LowConversion lowConversion,
                           String combineDecayAndConversion,
                           boolean resetDecayOnHire,
                           List<CreditTier> credit,
                           Penalty penalty,
                           Quota quota,
                           NewJobBoost newJobBoost,
                           int displayThreshold,
                           int resultCount,
                           int maxPerCompanyPublic,
                           Integer maxPerProject,
                           Integer levelHigh,
                           Integer levelMedium,
                           Adjust adjust) {

    public EngineConfig {
        Objects.requireNonNull(factorWeights, "factorWeights");
        distanceScore = distanceScore == null ? List.of() : List.copyOf(distanceScore);
        decay = List.copyOf(decay);
        credit = List.copyOf(credit);
        if (resultCount <= 0) {
            throw new IllegalArgumentException("resultCount must be positive");
        }
        maxPerProject = maxPerProject == null ? 2 : maxPerProject;
        levelHigh = levelHigh == null ? 85 : levelHigh;
        levelMedium = levelMedium == null ? 70 : levelMedium;
        adjust = adjust == null ? Adjust.DEFAULT : adjust;
    }

    /**
     * 软打分六项的满分（合计 100）：工资 30 / 工种 20 / 通勤 15 / 班次体力 15 / 住宿 10 / 到岗 10。
     * 旧版本配置里的 distance / shift / dorm / experience 分别读成 commute / conditions / living / arrival，只为能解析。
     */
    public record FactorWeights(int salary, int jobType, @JsonAlias("distance") int commute,
                                @JsonAlias("shift") int conditions, @JsonAlias("dorm") int living,
                                @JsonAlias("experience") int arrival) {
        public int total() {
            return salary + jobType + commute + conditions + living + arrival;
        }
    }

    /**
     * 运营微调分（原文第二部分第 4 节）：各项加减分之和夹在 ±maxTotal 之内，不得压过用户偏好分。
     *
     * @param maxTotal         微调总分的上下限（绝对值），默认 5
     * @param lowQuotaMax      剩余名额 1..lowQuotaMax → 加 lowQuotaBonus（急招优先）
     * @param longPostDays     挂岗天数 &gt; longPostDays → 加 longPostBonus（长挂岗位适度曝光）
     * @param highCreditMin    公司诚信分 ≥ highCreditMin → 加 highCreditBonus
     * @param lowCreditBelow   公司诚信分 &lt; lowCreditBelow → 减 lowCreditPenalty
     * @param creditBlockBelow 公司诚信分 &lt; creditBlockBelow → 不进推荐池
     * @param noComplaintBonus 核实投诉数为 0 → 加分
     * @param complaintPenalty 核实投诉数 ≥ 1 且 &lt; complaintBlockAt → 减分
     * @param complaintBlockAt 核实投诉数 ≥ complaintBlockAt → 不进推荐池
     */
    public record Adjust(int maxTotal, int lowQuotaMax, int lowQuotaBonus, int longPostDays, int longPostBonus,
                         int highCreditMin, int highCreditBonus, int lowCreditBelow, int lowCreditPenalty,
                         int creditBlockBelow, int noComplaintBonus, int complaintPenalty, int complaintBlockAt) {
        public static final Adjust DEFAULT = new Adjust(5, 3, 2, 30, 1, 90, 1, 60, 2, 30, 1, 1, 3);
    }

    /** maxKm 为 null 表示「以上」。（已不再使用） */
    public record DistanceTier(Integer maxKm, int score) {
    }

    /** 挂岗天数衰减：maxDays 为 null 表示「以上」。 */
    public record DecayTier(Integer maxDays, BigDecimal factor) {
    }

    /** 挂岗满 minPostedDays 天且转化率 ≤ maxConversionRate → 乘 factor。 */
    public record LowConversion(int minPostedDays, BigDecimal maxConversionRate, BigDecimal factor) {
    }

    /** 诚信分 ≥ minScore → factor（从高到低匹配第一个）。 */
    public record CreditTier(int minScore, BigDecimal factor) {
    }

    public record Penalty(BigDecimal level2, BigDecimal level3) {
    }

    /** 剩余名额 ≤ lowRemaining → 乘 factor（名额快满的岗位降低曝光，减少「满了还在招」投诉）。 */
    public record Quota(int lowRemaining, BigDecimal factor) {
    }

    /** 新岗位（上架 ≤ maxDays 天）加权，帮助冷启动。 */
    public record NewJobBoost(int maxDays, BigDecimal factor) {
    }
}
