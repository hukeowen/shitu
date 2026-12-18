package com.shitu.matching.domain;

import com.shitu.common.enums.DormType;
import com.shitu.matching.domain.MatchProfile.Accept;
import com.shitu.matching.domain.MatchProfile.AvailableTime;
import com.shitu.matching.domain.MatchProfile.CommuteAccept;
import com.shitu.matching.domain.MatchProfile.Condition;
import com.shitu.matching.domain.MatchProfile.Flags;
import com.shitu.matching.domain.MatchProfile.LivingPlan;
import com.shitu.matching.domain.MatchProfile.RelocateAccept;

import java.util.ArrayList;
import java.util.List;

/**
 * 推荐理由、风险提示、默认策略说明（模板拼接，按《AI问薪整改意见 1.1》第二部分第 5、7 节；大模型润色是可选项）。
 * <p>写法约束（原文第一部分第 5 节、第二部分第 9 节）：只陈述事实和「以岗位详情和驻场确认为准」，
 * 不出现承诺和夸大的说法，不出现 {@link #BANNED} 里的词，也不写具体金额。
 * 每个结果都有一句推荐理由和至少一句风险提示。
 */
public final class ReasonText {

    /** 禁用词（题干、选项、推荐理由、风险提示、默认说明里都不得出现）。 */
    public static final List<String> BANNED = List.of("期望薪资", "住宿补贴", "房补", "夫妻房", "餐补", "包吃", "包住",
            "夜班补贴", "今天就能到", "马上到岗", "高薪", "轻松", "包你满意", "保证");

    /** 兜底的风险提示：没有别的可说时也要提醒以实际为准。 */
    public static final String FALLBACK_RISK = "工资、班次等实际情况以岗位详情和驻场确认为准。";
    /** 新手但本次没有新手友好的岗位。 */
    public static final String NO_NEWBIE_JOB = "暂无新手友好岗位，可放宽工资或地点条件后再匹配。";
    private static final int MAX_RISKS = 4;

    private ReasonText() {
    }

    // ------------------------------------------------------------------ 推荐理由

    static String reason(MatchProfile p, JobCandidate j, MatchScorer.Eval e) {
        List<String> parts = new ArrayList<>();
        // 工种
        if (e.newbieFit()) {
            parts.add("你表示没做过这类工作，该岗位" + (j.newbieFriendly() ? "标注新手友好" : "")
                    + (j.newbieFriendly() && j.trainingProvided() ? "并" : "") + (j.trainingProvided() ? "提供培训" : ""));
        } else if (e.historyHit()) {
            parts.add("该岗位与你做过的工作相关");
        }
        // 工资
        switch (e.salary()) {
            case MEETS -> parts.add("综合到手工资不低于你的最低要求");
            case MEETS_LAST -> parts.add("综合到手工资不低于你上一份的工资档");
            case DEFAULT -> {
                if (p.legacy() == null) {
                    parts.add("你未确定最低到手工资，系统按平台同类岗位的工资区间推荐");
                }
            }
            default -> {
                // 低于底线：不作为推荐理由，放到风险提示里
            }
        }
        // 通勤 / 外派
        CommuteAccept ca = p.commuteAccept() == null ? CommuteAccept.FLEXIBLE : p.commuteAccept();
        if (e.commute().crossCity()) {
            parts.add("你表示可以外派，该岗位的工作地点在你选择的外派范围内");
        } else if (ca == CommuteAccept.FLEXIBLE && p.legacy() == null) {
            parts.add("你对通勤选择了看情况，系统先按通勤可协商的岗位推荐");
        } else if (ca == CommuteAccept.DORM && j.hasDorm()) {
            parts.add("该岗位提供宿舍，可以按住宿舍安排");
        } else if (e.commuteInRange() && ca != CommuteAccept.FLEXIBLE) {
            parts.add("通勤在你接受范围内");
        }
        // 班次体力
        if (e.depends().isEmpty() && e.rejected().isEmpty()) {
            parts.add("班次和体力条件匹配");
        }
        // 住宿
        if (p.livingPlan() == LivingPlan.UNSURE && j.hasLivingSupport() && p.legacy() == null) {
            parts.add("你还没想好住哪儿，该岗位有住宿条件");
        } else if (p.livingPlan() == LivingPlan.DORM && j.hasDorm() && ca != CommuteAccept.DORM) {
            parts.add("该岗位提供宿舍");
        }
        // 到岗
        if (p.availableTime() == AvailableTime.UNSURE) {
            parts.add("你到岗时间还不确定，系统先按一周内可到岗推荐");
        } else if (p.availableTime() != null && p.legacy() == null) {
            parts.add("到岗时间匹配");
        }
        if (parts.isEmpty()) {
            return "该岗位的综合条件与你填写的情况较接近。";
        }
        return String.join("，", parts) + "。";
    }

    // ------------------------------------------------------------------ 风险提示

    static List<String> risks(MatchProfile p, JobCandidate j, MatchScorer.Eval e) {
        List<String> r = new ArrayList<>();
        if (!e.rejected().isEmpty()) {
            r.add("该岗位需要" + labels(e.rejected()) + "，这一项你选了不接受，报名前请先确认能否适应。");
        }
        if (!e.depends().isEmpty()) {
            String s = "该岗位的" + labels(e.depends()) + "你选择了看情况，系统按可协商处理，建议报名前与驻场确认该条件是否满足，避免到岗后落差。";
            if (e.depends().contains(Condition.NIGHT) && j.nightAllowance()) {
                s += "该岗位夜班另有计薪项，具体以岗位详情为准。";
            }
            r.add(s);
        }
        switch (e.salary()) {
            case BELOW -> r.add("该岗位综合到手工资略低于你的最低要求，实际到手以岗位详情和驻场确认为准。");
            case BELOW_LAST -> r.add("该岗位综合到手工资略低于你上一份的工资档，实际到手以岗位详情和驻场确认为准。");
            case DEFAULT, MEETS_LAST -> r.add("实际到手工资以岗位详情和驻场确认为准。");
            default -> {
                // 达到底线：不单独提示
            }
        }
        if (e.nearAgeLimit()) {
            r.add("该岗位年龄要求较紧，建议尽快确认。");
        }
        CommuteAccept ca = p.commuteAccept() == null ? CommuteAccept.FLEXIBLE : p.commuteAccept();
        if (e.commute().crossCity()) {
            r.add("外派岗位需确认住宿、往返频率和实际工作地点。");
        } else if (ca == CommuteAccept.FLEXIBLE && p.legacy() == null) {
            r.add("报名前需与驻场确认实际通勤时间和住宿安排。");
        } else if ((ca == CommuteAccept.WITHIN_30MIN || ca == CommuteAccept.WITHIN_60MIN) && !e.commuteInRange()
                && e.commute().tier() != MatchScorer.Tier.UNKNOWN) {
            r.add("通勤可能比你能接受的时间长，报名前请先确认路线和时间。");
        }
        if (p.livingPlan() == LivingPlan.DORM && !j.hasDorm()) {
            r.add(j.dormType() == DormType.UNKNOWN ? "该岗位住宿情况待确认，报名前请先问清楚。" : "该岗位未提供宿舍，报名前请先确认住宿怎么安排。");
        } else if ((p.livingPlan() == LivingPlan.UNSURE && p.legacy() == null) || p.livingPlan() == LivingPlan.DORM
                || ca == CommuteAccept.DORM) {
            r.add("宿舍是否提供、是否收费以岗位详情和驻场确认为准。");
        }
        if (p.availableTime() == AvailableTime.UNSURE) {
            r.add("如实际到岗时间晚于一周，需与驻场确认岗位是否可等。");
        }
        if (e.newbieFit() || p.jobNewbie()) {
            r.add("建议报名前确认培训安排和实际工作内容。");
        }
        if (p.health() == MatchProfile.Health.LIMITED && j.physicalLevel() == com.shitu.common.enums.PhysicalLevel.HIGH) {
            r.add(0, "该岗位体力要求较高，报名前请先和招聘老师说明身体情况。");
        }
        if (r.isEmpty()) {
            r.add(FALLBACK_RISK);
        }
        return List.copyOf(r.subList(0, Math.min(MAX_RISKS, r.size())));
    }

    private static String labels(List<Condition> cs) {
        StringBuilder sb = new StringBuilder();
        for (Condition c : cs) {
            sb.append("「").append(c.label()).append("」");
        }
        return sb.toString();
    }

    // ------------------------------------------------------------------ 默认策略说明

    /** 整次匹配用到的默认策略说明（按画像的 default_flags）。 */
    public static List<String> defaultNotes(MatchProfile p) {
        List<String> n = new ArrayList<>();
        if (p.hasFlag(Flags.NEWBIE)) {
            n.add("先按新手友好岗位推荐，后续可根据报名反馈调整。");
        }
        if (p.hasFlag(Flags.SALARY)) {
            n.add(p.salaryFloorMin() != null
                    ? "你没确定最低到手工资，先按你上一份的工资档推荐。"
                    : "按平台同类岗位默认工资区间推荐。");
        }
        if (p.hasFlag(Flags.COMMUTE)) {
            n.add("先按通勤可协商的岗位推荐。");
        }
        if (p.hasFlag(Flags.RELOCATE)) {
            n.add("外派范围未明确，先按同市和省内推荐。");
        }
        if (p.hasFlag(Flags.CONDITION)) {
            n.add("有的工作条件你选择了看情况，建议报名前与驻场确认。");
        }
        if (p.hasFlag(Flags.LIVING)) {
            n.add("先按有住宿条件的岗位推荐。");
        }
        if (p.hasFlag(Flags.ARRIVAL)) {
            n.add("先按一周内可到岗推荐。");
        }
        if (p.health() == MatchProfile.Health.LIMITED || p.health() == MatchProfile.Health.TALK) {
            n.add("招聘老师对接时会先和你确认身体情况适不适合岗位。");
        }
        if (allAccept(p)) {
            n.add("这些工作条件你都能接受，已优先按工资、路程、工种给你找。");
        }
        n.addAll(Consistency.notes(p));
        return n;
    }

    /** 单条结果涉及的默认策略说明：「看情况」那条只在这个岗位确实涉及该条件时才带。 */
    static List<String> defaultNotes(MatchProfile p, JobCandidate j, MatchScorer.Eval e) {
        List<String> all = new ArrayList<>(defaultNotes(p));
        if (p.hasFlag(Flags.CONDITION) && e.depends().isEmpty()) {
            all.remove("有的工作条件你选择了看情况，建议报名前与驻场确认。");
        }
        if (p.hasFlag(Flags.RELOCATE) && p.relocateAccept() == RelocateAccept.UNSURE && !e.commute().crossCity()) {
            all.remove("外派范围未明确，先按同市和省内推荐。");
        }
        return List.copyOf(all);
    }

    private static boolean allAccept(MatchProfile p) {
        if (p.legacy() != null) {
            return false;
        }
        boolean any = false;
        for (Condition c : Condition.values()) {
            if (p.accept(c) != Accept.ACCEPT) {
                return false;
            }
            any |= p.asked(c);
        }
        return any;
    }
}
