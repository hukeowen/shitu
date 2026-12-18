package com.shitu.matching.domain;

import com.shitu.common.enums.DormType;
import com.shitu.common.enums.JobType;
import com.shitu.common.enums.LatestArrival;
import com.shitu.common.enums.PhysicalLevel;
import com.shitu.common.enums.ShiftType;
import com.shitu.common.enums.StandType;
import com.shitu.matching.domain.MatchProfile.Accept;
import com.shitu.matching.domain.MatchProfile.AvailableTime;
import com.shitu.matching.domain.MatchProfile.CommuteAccept;
import com.shitu.matching.domain.MatchProfile.Condition;
import com.shitu.matching.domain.MatchProfile.LivingPlan;
import com.shitu.matching.domain.MatchProfile.RelocateAccept;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * 匹配打分器 v2（D-65，《AI问薪整改意见 1.1》第二部分）：纯函数、无状态，可以离线用历史答题回放调参。
 * <pre>
 * 1. 硬过滤：不满足硬条件的岗位不进推荐池（见 {@link FilterReason}）
 * 2. 软打分：工资 30 / 工种 20 / 通勤 15 / 班次体力 15 / 住宿 10 / 到岗 10，合计 100（满分可在引擎参数里调，各项按比例缩放）
 * 3. 运营微调：名额、挂岗天数、公司诚信分、投诉数的加减分，总和夹在 ±5 之内
 * 4. 排序：最终分从高到低；同分先剩余名额少的，再公司诚信分高的，最后按岗位编号（保证结果确定可复现）
 * 5. 取前 N 个：同一公司同一项目最多 maxPerProject 个；公域同一公司最多 maxPerCompanyPublic 个
 * 6. 最终分 ≥ 展示线的才展示给求职者；三档匹配度：较高（≥ levelHigh）/ 中等（≥ levelMedium）/ 一般
 * </pre>
 * 没有地图服务，通勤这样估（D-65）：双方都有定位时按直线距离（≤ 10 公里算 30 分钟内，≤ 25 公里算 60 分钟内）；
 * 否则同区县算 30 分钟内，同市算 60 分钟内，跨市算超出。「外派」= 跨市岗位。
 * <p>岗位权重（JobWeightTask 算的乘数）不再参与排序，只保留「权重 ≤ 0 不进推荐」。
 */
public final class MatchScorer {

    /**
     * 被硬过滤掉的原因（漏斗统计用）。原文 9 条规则的对应关系：
     * ① AGE ② JOB_REJECT ③ ARRIVAL ④ CONDITION ⑤ DORM / COMMUTE ⑥ NOT_RECRUITING / QUOTA_FULL ⑦ SALARY
     * ⑧ COMPANY_BLOCKED / LOW_CREDIT ⑨ COMPLAINT / ZERO_WEIGHT；
     * 另有 TAGS_INCOMPLETE（标签缺失的岗位不进池）、RELOCATE（没选外派不推跨市，D-65）、
     * FACTORY / REGION（只对旧版画像生效的两条旧规则）。
     */
    public enum FilterReason {
        NOT_RECRUITING, QUOTA_FULL, COMPANY_BLOCKED, LOW_CREDIT, ZERO_WEIGHT, COMPLAINT, TAGS_INCOMPLETE,
        AGE, JOB_REJECT, ARRIVAL, CONDITION, DORM, COMMUTE, RELOCATE, SALARY, FACTORY, REGION
    }

    /** 求职者看到的三档匹配度（不显示数字）。 */
    public enum Level { HIGH, MEDIUM, LOW }

    /** 各项得分（已按引擎参数里的满分缩放）；adjust 为夹取后的运营微调分。落在 match_result.factor_scores 里用于解释与回放。 */
    public record FactorScores(int salary, int jobType, int commute, int conditions, int living, int arrival, int adjust) {
        public int base() {
            return salary + jobType + commute + conditions + living + arrival;
        }
    }

    /**
     * @param matchScore   最终匹配分（0–100，= 六项之和 + 运营微调）；只给后台 / 企业侧看
     * @param sortScore    排序分（= matchScore；保留字段是为了快照表结构不变）
     * @param level        三档匹配度
     * @param reason       推荐理由（一句话）
     * @param risks        风险提示（至少一句）
     * @param defaultNotes 这条结果涉及的默认策略说明
     */
    public record Scored(JobCandidate job, BigDecimal matchScore, FactorScores factors, BigDecimal sortScore,
                         boolean displayed, Level level, String reason, List<String> risks, List<String> defaultNotes) {
    }

    /**
     * @param results      排序后的前 N 个（含未达展示线的，用于快照与经纪人参考）
     * @param filtered     各硬过滤原因淘汰的岗位数
     * @param defaultNotes 本次匹配用到的默认策略说明（整次匹配级别，结果为空时也有）
     */
    public record Outcome(List<Scored> results, int candidates, Map<FilterReason, Integer> filtered,
                          List<String> defaultNotes) {
        public boolean anyDisplayed() {
            return results.stream().anyMatch(Scored::displayed);
        }

        public List<Scored> displayed() {
            return results.stream().filter(Scored::displayed).toList();
        }
    }

    /** 估出来的通勤档位。 */
    enum Tier { T30, T60, FAR, UNKNOWN }

    /**
     * @param crossCity     跨市（= 外派）
     * @param crossProvince 跨省；任一方省份不明时按跨省处理（宁可少推，不主动推外省）
     * @param km            直线距离；没有定位为 null
     */
    record Commute(Tier tier, boolean crossCity, boolean crossProvince, Double km) {
    }

    /** 工资一项的判定结果。 */
    enum SalaryCase {
        /** 到手工资不低于明确填写的底线 */
        MEETS,
        /** 低于明确填写的底线，但在 20% 以内 */
        BELOW,
        /** 底线不确定、取了上一份的档：不低于该档 */
        MEETS_LAST,
        /** 底线不确定、取了上一份的档：低于该档 */
        BELOW_LAST,
        /** 两题都不确定：按平台同类岗位默认区间，给中间分 */
        DEFAULT
    }

    /** 单个岗位的打分明细（生成推荐理由 / 风险提示用）。 */
    record Eval(Commute commute, SalaryCase salary, boolean historyHit, boolean newbieFit, boolean hotTag,
                List<Condition> depends, List<Condition> rejected, boolean commuteInRange, boolean nearAgeLimit) {
    }

    /** 软打分各项的名义满分（引擎参数里的满分不同于此时按比例缩放）。 */
    static final int N_SALARY = 30;
    static final int N_JOB_TYPE = 20;
    static final int N_COMMUTE = 15;
    static final int N_CONDITIONS = 15;
    static final int N_LIVING = 10;
    static final int N_ARRIVAL = 10;

    /** 工资低于底线超过这个比例 → 硬过滤；以内按差距线性递减。 */
    static final BigDecimal SALARY_GAP_LIMIT = new BigDecimal("0.20");
    /** 直线距离估通勤：≤ 10 公里算 30 分钟内，≤ 25 公里算 60 分钟内。 */
    static final double KM_30MIN = 10;
    static final double KM_60MIN = 25;
    /** 年龄在岗位上限前 2 岁以内 → 提示「年龄要求较紧」。 */
    static final int AGE_NEAR_LIMIT = 2;
    /** 「热招工种」：本次候选岗位里岗位数排前几名的工种。 */
    static final int HOT_TAG_TOP = 3;

    private MatchScorer() {
    }

    /**
     * 求职者以前在结果页点「不合适」留下的反馈（D-73，整改意见「反选回写」）。只影响排序，不改他自己填的答案。
     *
     * @param typeDislikes 说过「不想干这个活」的工种 → 次数
     * @param tooFar       说过「太远」
     * @param salaryLow    说过「工资低」
     */
    public record Feedback(Map<JobType, Integer> typeDislikes, boolean tooFar, boolean salaryLow) {
        public static final Feedback NONE = new Feedback(Map.of(), false, false);

        public Feedback {
            typeDislikes = typeDislikes == null ? Map.of() : Map.copyOf(typeDislikes);
        }

        /** 这个岗位的工种被说过几次「不想干」（多个工种取最多的那个）。 */
        int dislikes(JobCandidate j) {
            return j.jobTags().stream().mapToInt(t -> typeDislikes.getOrDefault(t, 0)).max().orElse(0);
        }
    }

    /** 同一工种被说「不想干」到这个次数：不再进推荐（整改意见：累计 3 次强降权，不进前 3）。 */
    static final int DISLIKE_BLOCK_AT = 3;
    /** 「太远」「工资低」反馈各自的减分；「不想干」1 次减 2 分、2 次减 5 分。都算在运营微调里，合计仍不超过 ±maxTotal。 */
    static final int FEEDBACK_MINOR = 2;
    static final int DISLIKE_ONCE = 2;
    static final int DISLIKE_TWICE = 5;
    /** 「工资低」：按底线上调一档（1000 元）来看，但不超过他选的底线档位上限。 */
    static final int SALARY_STEP = 1000;

    public static Outcome match(MatchProfile p, List<JobCandidate> jobs, EngineConfig cfg, boolean publicScope) {
        return match(p, jobs, cfg, publicScope, Feedback.NONE);
    }

    public static Outcome match(MatchProfile p, List<JobCandidate> jobs, EngineConfig cfg, boolean publicScope, Feedback fb) {
        Map<FilterReason, Integer> filtered = new LinkedHashMap<>();
        List<JobCandidate> passed = new ArrayList<>();
        for (JobCandidate j : jobs) {
            Optional<FilterReason> r = hardFilter(p, j, cfg);
            if (r.isPresent()) {
                filtered.merge(r.get(), 1, Integer::sum);
                continue;
            }
            // 不算硬过滤（不进「被过滤原因」统计）：这是他本人反复说不想干的工种
            if (fb.dislikes(j) >= DISLIKE_BLOCK_AT) {
                continue;
            }
            passed.add(j);
        }
        Set<JobType> hot = hotTags(jobs);
        List<Scored> scored = new ArrayList<>();
        for (JobCandidate j : passed) {
            scored.add(score(p, j, cfg, hot, fb));
        }
        scored.sort(Comparator.comparing(Scored::matchScore).reversed()
                .thenComparing(s -> s.job().quotaRemaining())
                .thenComparing(s -> -s.job().companyCreditScore())
                .thenComparing(s -> s.job().jobId()));
        List<Scored> top = new ArrayList<>();
        Map<String, Integer> perCompany = new HashMap<>();
        Map<String, Integer> perProject = new HashMap<>();
        for (Scored s : scored) {
            if (top.size() >= cfg.resultCount()) {
                break;
            }
            String projectKey = s.job().companyId() + "/" + s.job().projectId();
            int inProject = perProject.getOrDefault(projectKey, 0);
            int inCompany = perCompany.getOrDefault(s.job().companyId(), 0);
            if (inProject >= cfg.maxPerProject() || (publicScope && inCompany >= cfg.maxPerCompanyPublic())) {
                continue;
            }
            perProject.put(projectKey, inProject + 1);
            perCompany.put(s.job().companyId(), inCompany + 1);
            top.add(s);
        }
        List<String> notes = new ArrayList<>(ReasonText.defaultNotes(p));
        boolean newbieJobShown = top.stream().filter(Scored::displayed)
                .anyMatch(s -> s.job().newbieFriendly() || s.job().trainingProvided());
        if (p.jobNewbie() && !newbieJobShown) {
            notes.add(ReasonText.NO_NEWBIE_JOB);
        }
        return new Outcome(List.copyOf(top), jobs.size(), Map.copyOf(filtered), List.copyOf(notes));
    }

    // ------------------------------------------------------------------ 硬过滤

    static Optional<FilterReason> hardFilter(MatchProfile p, JobCandidate j, EngineConfig cfg) {
        EngineConfig.Adjust adj = cfg.adjust();
        // ⑥ 名额 / 状态
        if (!j.recruiting()) {
            return Optional.of(FilterReason.NOT_RECRUITING);
        }
        if (j.quotaRemaining() <= 0) {
            return Optional.of(FilterReason.QUOTA_FULL);
        }
        // ⑧ 公司状态（诚信分过低同样不进池）
        if (j.companyBlocked()) {
            return Optional.of(FilterReason.COMPANY_BLOCKED);
        }
        if (j.companyCreditScore() < adj.creditBlockBelow()) {
            return Optional.of(FilterReason.LOW_CREDIT);
        }
        // ⑨ 合规：处罚停推（权重 0）、核实投诉达到上限
        if (j.jobWeight() == null || j.jobWeight().signum() <= 0) {
            return Optional.of(FilterReason.ZERO_WEIGHT);
        }
        if (j.complaintVerified() >= adj.complaintBlockAt()) {
            return Optional.of(FilterReason.COMPLAINT);
        }
        // 结构化标签缺失的岗位不进池
        if (!j.tagsComplete() || j.jobTags().isEmpty() || j.shift() == null || j.standType() == null
                || j.physicalLevel() == null || j.overtimeReq() == null || j.dormType() == null || j.latestArrival() == null) {
            return Optional.of(FilterReason.TAGS_INCOMPLETE);
        }
        // 旧版画像的两条旧规则：不接受进厂、只看某城市
        LegacyProfile legacy = p.legacy();
        if (legacy != null) {
            if (legacy.factory() == LegacyProfile.FactoryWillingness.NO && j.factoryJob()) {
                return Optional.of(FilterReason.FACTORY);
            }
            if (legacy.lockedCity() != null && !sameName(legacy.lockedCity(), j.city())) {
                return Optional.of(FilterReason.REGION);
            }
        }
        // ① 年龄
        if (p.age() != null && (p.age() < j.ageMin() || p.age() > j.ageMax())) {
            return Optional.of(FilterReason.AGE);
        }
        // ② 工种排除
        if (j.jobTags().stream().anyMatch(p.jobReject()::contains)) {
            return Optional.of(FilterReason.JOB_REJECT);
        }
        // ③ 到岗时间：用户可到岗时间晚于岗位最晚到岗要求（还不确定按一周内）；旧版画像没问过到岗时间，不过滤
        if (p.legacy() == null && arrivalRank(p.effectiveAvailable()) > latestRank(j.latestArrival())) {
            return Optional.of(FilterReason.ARRIVAL);
        }
        // ④ 班次 / 站班 / 体力：岗位强制要求与「不接受」冲突
        if ((j.nightShift() && p.accept(Condition.NIGHT) == Accept.REJECT)
                || (j.standType() == StandType.STAND && p.accept(Condition.STAND) == Accept.REJECT)
                || (j.physicalLevel() == PhysicalLevel.HIGH && p.accept(Condition.PHYSICAL) == Accept.REJECT)) {
            return Optional.of(FilterReason.CONDITION);
        }
        // ⑤ 住宿：打算住宿舍但岗位明确没有宿舍
        if (p.livingPlan() == LivingPlan.DORM && j.dormType() == DormType.NONE) {
            return Optional.of(FilterReason.DORM);
        }
        Commute c = commute(p, j);
        // 外派：没选外派不推跨市；范围说不清 / 省内的不推外省
        if (c.crossCity()) {
            RelocateAccept r = p.relocateAccept();
            if (r == RelocateAccept.NONE || r == RelocateAccept.SAME_CITY
                    || ((r == RelocateAccept.SAME_PROVINCE || r == RelocateAccept.UNSURE) && c.crossProvince())) {
                return Optional.of(FilterReason.RELOCATE);
            }
        }
        // ⑤ 通勤：住家每天通勤、只接受 30 分钟内，岗位明显超出（估计在 60 分钟以外）
        if (p.livingPlan() == LivingPlan.HOME && p.commuteAccept() == CommuteAccept.WITHIN_30MIN && c.tier() == Tier.FAR) {
            return Optional.of(FilterReason.COMMUTE);
        }
        // ⑦ 工资：低于明确填写的底线超过 20%（底线不确定时不做硬过滤）
        if (!p.salaryUnsure() && p.salaryFloorMin() != null && p.salaryFloorMin() > 0
                && salaryGap(p.salaryFloorMin(), j).compareTo(SALARY_GAP_LIMIT) > 0) {
            return Optional.of(FilterReason.SALARY);
        }
        return Optional.empty();
    }

    /** 到岗时间先后：随时 0 &lt; 一周内 1 &lt; 一个月内 2。 */
    static int arrivalRank(AvailableTime t) {
        return switch (t) {
            case ANYTIME -> 0;
            case WITHIN_WEEK, UNSURE -> 1;
            case WITHIN_MONTH -> 2;
        };
    }

    /** 岗位最晚到岗要求：急招 0 / 一周内 1 / 一个月内 2 / 可商量 3。 */
    static int latestRank(LatestArrival t) {
        return switch (t) {
            case ANYTIME -> 0;
            case WITHIN_WEEK -> 1;
            case WITHIN_MONTH -> 2;
            case FLEXIBLE -> 3;
        };
    }

    /** 岗位到手工资（区间中值）比底线低的比例；不低于底线为 0。 */
    static BigDecimal salaryGap(int floor, JobCandidate j) {
        BigDecimal f = BigDecimal.valueOf(floor);
        BigDecimal pay = j.payMid();
        if (pay.compareTo(f) >= 0) {
            return BigDecimal.ZERO;
        }
        return f.subtract(pay).divide(f, 4, RoundingMode.HALF_UP);
    }

    // ------------------------------------------------------------------ 通勤估算

    static Commute commute(MatchProfile p, JobCandidate j) {
        MatchProfile.Area a = p.currentArea();
        Double km = p.hasLocation() && j.hasLocation()
                ? Geo.km(p.lat().doubleValue(), p.lng().doubleValue(), j.lat().doubleValue(), j.lng().doubleValue()) : null;
        boolean cityKnown = a != null && a.city() != null && j.city() != null;
        // 县级市有的被填成「市」、有的被填成「区县」，两种写法都算同市
        boolean sameCity = cityKnown && (sameName(a.city(), j.city()) || sameName(a.district(), j.city())
                || sameName(a.city(), j.district()));
        boolean sameDistrict = cityKnown && ((sameCity && sameName(a.district(), j.district())) || sameName(a.district(), j.city()));
        Tier tier;
        if (km != null) {
            tier = km <= KM_30MIN ? Tier.T30 : km <= KM_60MIN ? Tier.T60 : Tier.FAR;
        } else if (!cityKnown) {
            tier = Tier.UNKNOWN;
        } else {
            tier = sameDistrict ? Tier.T30 : sameCity ? Tier.T60 : Tier.FAR;
        }
        boolean crossCity = cityKnown && !sameCity && tier == Tier.FAR;
        boolean crossProvince = crossCity && !sameName(a.province(), j.province());
        return new Commute(tier, crossCity, crossProvince, km);
    }

    /** 行政区名称比较：忽略首尾空格和结尾的「省 / 市 / 区 / 县」；任一为空算不同。 */
    static boolean sameName(String a, String b) {
        if (a == null || b == null || a.isBlank() || b.isBlank()) {
            return false;
        }
        return strip(a).equals(strip(b));
    }

    private static String strip(String c) {
        String s = c.trim();
        if (s.length() > 2 && (s.endsWith("省") || s.endsWith("市") || s.endsWith("区") || s.endsWith("县"))) {
            return s.substring(0, s.length() - 1);
        }
        return s;
    }

    private static boolean inRange(CommuteAccept accept, Tier tier) {
        if (tier == Tier.T30) {
            return true;
        }
        return tier == Tier.T60 && accept != CommuteAccept.WITHIN_30MIN;
    }

    // ------------------------------------------------------------------ 软打分

    /** 「热招工种」：候选岗位（招聘中、有名额、公司正常）里岗位数排前 {@link #HOT_TAG_TOP} 名的工种（并列都算）。 */
    static Set<JobType> hotTags(List<JobCandidate> jobs) {
        Map<JobType, Integer> count = new EnumMap<>(JobType.class);
        for (JobCandidate j : jobs) {
            if (j.recruiting() && j.quotaRemaining() > 0 && !j.companyBlocked()) {
                j.jobTags().forEach(t -> count.merge(t, 1, Integer::sum));
            }
        }
        if (count.isEmpty()) {
            return Set.of();
        }
        List<Integer> sorted = count.values().stream().sorted(Comparator.reverseOrder()).toList();
        int threshold = sorted.get(Math.min(HOT_TAG_TOP, sorted.size()) - 1);
        Set<JobType> hot = EnumSet.noneOf(JobType.class);
        count.forEach((t, n) -> {
            if (n >= threshold) {
                hot.add(t);
            }
        });
        return hot;
    }

    /** 只有这一个岗位时的打分（它的工种自然算热招）。 */
    static Scored score(MatchProfile p, JobCandidate j, EngineConfig cfg) {
        return score(p, j, cfg, hotTags(List.of(j)));
    }

    static Scored score(MatchProfile p, JobCandidate j, EngineConfig cfg, Set<JobType> hot) {
        return score(p, j, cfg, hot, Feedback.NONE);
    }

    static Scored score(MatchProfile p, JobCandidate j, EngineConfig cfg, Set<JobType> hot, Feedback fb) {
        EngineConfig.FactorWeights w = cfg.factorWeights();
        Commute c = commute(p, j);
        boolean range = c.tier() != Tier.UNKNOWN && c.tier() != Tier.FAR && inRange(p.commuteAccept(), c.tier());

        // 工资
        SalaryCase salaryCase;
        int salary;
        if (p.salaryFloorMin() == null) {
            salaryCase = SalaryCase.DEFAULT;
            salary = N_SALARY / 2;
        } else {
            BigDecimal gap = p.salaryFloorMin() <= 0 ? BigDecimal.ZERO : salaryGap(p.salaryFloorMin(), j);
            boolean meets = gap.signum() == 0;
            salaryCase = p.salaryUnsure() ? (meets ? SalaryCase.MEETS_LAST : SalaryCase.BELOW_LAST)
                    : (meets ? SalaryCase.MEETS : SalaryCase.BELOW);
            salary = meets ? N_SALARY : gap.compareTo(SALARY_GAP_LIMIT) >= 0 ? 0
                    : BigDecimal.valueOf(N_SALARY).multiply(BigDecimal.ONE.subtract(gap.divide(SALARY_GAP_LIMIT, 4, RoundingMode.HALF_UP)))
                    .setScale(0, RoundingMode.HALF_UP).intValue();
        }

        // 工种
        boolean historyHit = j.jobTags().stream().anyMatch(p.jobHistory()::contains);
        boolean hotTag = j.jobTags().stream().anyMatch(hot::contains);
        boolean newbieFit = p.jobNewbie() && (j.newbieFriendly() || j.trainingProvided());
        int jobType;
        if (p.jobNewbie()) {
            // 新手：新手友好 / 有培训满分；重体力且不是新手友好的不推荐（0 分）；其余给中间分，不因为没经验扣到底
            jobType = newbieFit ? N_JOB_TYPE : j.physicalLevel() == PhysicalLevel.HIGH ? 0 : N_JOB_TYPE / 2;
        } else if (p.jobHistory().isEmpty()) {
            // 没有可比较的经历（旧版画像选了「都可以」）：中间分
            jobType = N_JOB_TYPE / 2;
        } else {
            jobType = (historyHit ? 12 : 0) + (hotTag ? 8 : 0);
        }

        // 通勤
        CommuteAccept ca = p.commuteAccept() == null ? CommuteAccept.FLEXIBLE : p.commuteAccept();
        int commute;
        if (c.tier() == Tier.UNKNOWN) {
            commute = 10;
        } else {
            commute = switch (ca) {
                case WITHIN_30MIN -> c.tier() == Tier.T30 ? N_COMMUTE : c.tier() == Tier.T60 ? 7 : 0;
                case WITHIN_60MIN -> c.tier() == Tier.FAR ? 5 : N_COMMUTE;
                case DORM -> j.hasDorm() || c.tier() == Tier.T30 ? 12 : c.tier() == Tier.T60 ? 8 : 0;
                case FLEXIBLE -> c.tier() == Tier.T30 ? 12 : c.tier() == Tier.T60 ? 10 : j.hasDorm() ? 10 : 5;
            };
        }

        // 班次与体力：只看这个岗位实际要求的条件
        List<Condition> depends = new ArrayList<>();
        List<Condition> rejected = new ArrayList<>();
        for (Condition cond : required(j)) {
            Accept acc = p.accept(cond);
            if (acc == Accept.DEPENDS) {
                depends.add(cond);
            } else if (acc == Accept.REJECT) {
                rejected.add(cond);
            }
        }
        int conditions = !rejected.isEmpty() ? 0 : !depends.isEmpty() ? 8 : N_CONDITIONS;

        // 住宿安排
        LivingPlan lp = p.livingPlan() == null ? LivingPlan.UNSURE : p.livingPlan();
        int living;
        if (p.livingPlan() == null && p.legacy() == null && p.commuteAccept() != null) {
            // 题库 v4 不再问「上班后住哪儿」（D-79）：按通勤那一题推——选了时间的按每天来回算，选「能住宿舍」的看岗位有没有宿舍
            living = switch (ca) {
                case WITHIN_30MIN, WITHIN_60MIN -> range ? 8 : c.tier() == Tier.UNKNOWN ? 5 : j.hasLivingSupport() ? 4 : 0;
                case DORM -> j.hasDorm() ? N_LIVING : 3;
                case FLEXIBLE -> j.hasLivingSupport() ? 6 : 3;
            };
        } else {
            living = switch (lp) {
                case DORM -> j.hasDorm() ? N_LIVING : 0;
                case HOME -> range ? 8 : c.tier() == Tier.UNKNOWN ? 5 : 0;
                case RENT -> j.hasLivingSupport() ? 6 : 4;
                case UNSURE -> j.hasLivingSupport() ? 6 : 3;
            };
        }

        // 到岗时间
        AvailableTime at = p.availableTime() == null ? AvailableTime.UNSURE : p.availableTime();
        int arrival = switch (at) {
            case ANYTIME -> j.urgent() ? N_ARRIVAL : 8;
            case WITHIN_WEEK -> 8;
            case WITHIN_MONTH, UNSURE -> 6;
        };

        int adjust = adjust(j, cfg.adjust(), feedbackPenalty(p, j, c, fb));
        FactorScores f = new FactorScores(scale(salary, w.salary(), N_SALARY), scale(jobType, w.jobType(), N_JOB_TYPE),
                scale(commute, w.commute(), N_COMMUTE), scale(conditions, w.conditions(), N_CONDITIONS),
                scale(living, w.living(), N_LIVING), scale(arrival, w.arrival(), N_ARRIVAL), adjust);
        int total = Math.max(0, Math.min(100, f.base() + adjust));
        BigDecimal match = BigDecimal.valueOf(total).setScale(2, RoundingMode.UNNECESSARY);
        boolean displayed = total >= cfg.displayThreshold();
        Level level = total >= cfg.levelHigh() ? Level.HIGH : total >= cfg.levelMedium() ? Level.MEDIUM : Level.LOW;
        boolean nearAge = p.age() != null && (p.age() >= j.ageMax() - AGE_NEAR_LIMIT || p.age() <= j.ageMin());
        Eval e = new Eval(c, salaryCase, historyHit, newbieFit, hotTag, List.copyOf(depends), List.copyOf(rejected), range, nearAge);
        return new Scored(j, match, f, match.setScale(3, RoundingMode.UNNECESSARY), displayed, level,
                ReasonText.reason(p, j, e), ReasonText.risks(p, j, e), ReasonText.defaultNotes(p, j, e));
    }

    /** 这个岗位实际要求的工作条件（对应第 5 题的行）。 */
    static List<Condition> required(JobCandidate j) {
        List<Condition> r = new ArrayList<>();
        if (j.nightShift()) {
            r.add(Condition.NIGHT);
        } else if (j.shift() == ShiftType.DAY || j.shift() == ShiftType.LONG_DAY) {
            r.add(Condition.DAY);
        }
        if (j.standType() == StandType.STAND) {
            r.add(Condition.STAND);
        } else if (j.standType() == StandType.SIT) {
            r.add(Condition.SIT);
        }
        if (j.needsOvertime()) {
            r.add(Condition.OVERTIME);
        }
        if (j.physicalLevel() == PhysicalLevel.HIGH) {
            r.add(Condition.PHYSICAL);
        }
        return r;
    }

    /** 运营微调：各项加减分之和夹在 ±maxTotal 之内。 */
    static int adjust(JobCandidate j, EngineConfig.Adjust a) {
        return adjust(j, a, 0);
    }

    /** 本人历史反馈带来的减分（微调项五）。 */
    static int feedbackPenalty(MatchProfile p, JobCandidate j, Commute c, Feedback fb) {
        int n = fb.dislikes(j);
        int pen = n >= 2 ? DISLIKE_TWICE : n == 1 ? DISLIKE_ONCE : 0;
        // 说过「太远」：通勤按收紧一档看，30 分钟以外的岗位减分（不改他选的通勤答案）
        if (fb.tooFar() && (c.tier() == Tier.T60 || c.tier() == Tier.FAR)) {
            pen += FEEDBACK_MINOR;
        }
        // 说过「工资低」：底线按上调一档看（不超过他选的档位上限），够不着的岗位减分
        if (fb.salaryLow() && p.salaryFloorMin() != null && p.salaryFloorMin() > 0) {
            int raised = p.salaryFloorMin() + SALARY_STEP;
            if (p.salaryFloorMax() != null && p.salaryFloorMax() > p.salaryFloorMin()) {
                raised = Math.min(raised, p.salaryFloorMax());
            }
            if (salaryGap(raised, j).signum() > 0) {
                pen += FEEDBACK_MINOR;
            }
        }
        return pen;
    }

    static int adjust(JobCandidate j, EngineConfig.Adjust a, int feedbackPenalty) {
        int sum = -feedbackPenalty;
        if (j.quotaRemaining() > 0 && j.quotaRemaining() <= a.lowQuotaMax()) {
            sum += a.lowQuotaBonus();
        }
        if (j.postedDays() > a.longPostDays()) {
            sum += a.longPostBonus();
        }
        if (j.companyCreditScore() >= a.highCreditMin()) {
            sum += a.highCreditBonus();
        } else if (j.companyCreditScore() < a.lowCreditBelow()) {
            sum -= a.lowCreditPenalty();
        }
        if (j.complaintVerified() == 0) {
            sum += a.noComplaintBonus();
        } else if (j.complaintVerified() < a.complaintBlockAt()) {
            sum -= a.complaintPenalty();
        }
        int max = Math.abs(a.maxTotal());
        return Math.max(-max, Math.min(max, sum));
    }

    /** 名义分按引擎参数里的满分缩放（默认参数下满分 = 名义满分，不变）。 */
    static int scale(int raw, int weight, int nominal) {
        if (weight == nominal) {
            return raw;
        }
        return BigDecimal.valueOf((long) raw * weight).divide(BigDecimal.valueOf(nominal), 0, RoundingMode.HALF_UP).intValue();
    }

    /** 球面距离（公里）。 */
    static final class Geo {
        private Geo() {
        }

        static double km(double lat1, double lng1, double lat2, double lng2) {
            double r = 6371.0;
            double dLat = Math.toRadians(lat2 - lat1);
            double dLng = Math.toRadians(lng2 - lng1);
            double a = Math.sin(dLat / 2) * Math.sin(dLat / 2)
                    + Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2)) * Math.sin(dLng / 2) * Math.sin(dLng / 2);
            return 2 * r * Math.asin(Math.sqrt(a));
        }
    }
}
