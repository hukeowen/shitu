package com.shitu.matching.domain;

import com.shitu.common.enums.JobType;
import com.shitu.common.enums.ShiftType;
import com.shitu.matching.domain.MatchProfile.Accept;
import com.shitu.matching.domain.MatchProfile.Condition;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * 给企业侧（驻场、人才经纪人、公司后台）看的画像摘要（D-65）：做过工种、绝对不做工种、上一份到手档位、
 * 底线是否不确定、现居区域、通勤接受度、六项条件接受度、居住安排、到岗时间。
 * <p><b>不输出工资底线金额、不输出年龄</b>（只用于匹配）。旧版画像（题库 v1 / v2）按旧口径输出。
 */
public final class ProfileDigest {

    private static final Map<String, String> SALARY_RANGE = Map.of(
            "BELOW_4000", "4000 以下", "R4000_5000", "4000—5000", "R5000_6000", "5000—6000",
            "R6000_8000", "6000—8000", "R8000_10000", "8000—10000", "ABOVE_10000", "10000 以上",
            "BELOW_5000", "5000 以下", "R5000_7000", "5000—7000", "ABOVE_7000", "7000 以上");
    private static final Map<String, String> FOLLOW_UP = Map.of("SUBSIDY_BETTER", "补贴高一点", "OCCASIONALLY_OK", "偶尔可以",
            "COMP_TIME", "有调休", "UNCLEAR", "说不清");

    private ProfileDigest() {
    }

    /** 画像标签（每条一句短语，按上面的顺序）。 */
    public static List<String> tags(MatchProfile p) {
        if (p.legacy() != null) {
            return legacyTags(p.legacy());
        }
        List<String> t = new ArrayList<>();
        if (p.jobNewbie()) {
            t.add("没做过这类工作（新手）");
        } else if (!p.jobHistory().isEmpty()) {
            t.add("做过：" + jobs(p.jobHistory()));
        }
        if (!p.jobReject().isEmpty()) {
            t.add("绝对不做：" + jobs(p.jobReject()));
        }
        if (p.lastSalaryRange() != null) {
            t.add("上一份到手：" + SALARY_RANGE.getOrDefault(p.lastSalaryRange(), "没做过 / 不确定"));
        }
        t.add(p.salaryUnsure() ? "最低工资要求：不确定" : "最低工资要求：已填（金额不展示）");
        if (p.currentArea() != null) {
            t.add("现住：" + area(p.currentArea()));
        }
        if (p.commuteAccept() != null) {
            t.add("通勤：" + commute(p));
        }
        t.addAll(conditions(p));
        if (p.livingPlan() != null) {
            t.add("居住：" + switch (p.livingPlan()) {
                case HOME -> "住家里 / 亲戚家，每天通勤";
                case DORM -> "住厂里宿舍";
                case RENT -> "自己租房";
                case UNSURE -> "还没想好，看岗位";
            });
        }
        if (p.availableTime() != null) {
            t.add("到岗：" + switch (p.availableTime()) {
                case ANYTIME -> "三天内 / 随时";
                case WITHIN_WEEK -> "一周内";
                case WITHIN_MONTH -> "一个月内";
                case UNSURE -> "还不确定";
            });
        }
        if (p.health() != null) {
            t.add("身体情况：" + switch (p.health()) {
                case GOOD -> "能正常上班";
                case MINOR -> "有点小毛病，不影响干活";
                case LIMITED -> "有些活干不了，对接时先确认";
                case TALK -> "本人想当面说，对接时先确认";
            });
        }
        return t;
    }

    private static String jobs(List<JobType> list) {
        return String.join("、", JobGroup.labels(list));
    }

    private static String area(MatchProfile.Area a) {
        StringBuilder sb = new StringBuilder();
        for (String s : new String[]{a.province(), a.city(), a.district(), a.town()}) {
            if (s != null && !s.isBlank() && sb.indexOf(s) < 0) {
                sb.append(s);
            }
        }
        return sb.toString();
    }

    private static String commute(MatchProfile p) {
        return switch (p.commuteAccept()) {
            case WITHIN_30MIN -> "30 分钟内";
            case WITHIN_60MIN -> "60 分钟内";
            case DORM -> "能住宿舍";
            case FLEXIBLE -> {
                if (p.commuteCond() == null) {
                    yield "看情况";
                }
                yield "看情况（" + switch (p.commuteCond()) {
                    case FARTHER -> "通勤可以再远一点";
                    case DORM -> "可以住宿舍";
                    case RELOCATE -> "可以外派：" + switch (p.relocateAccept()) {
                        case SAME_CITY -> "同市";
                        case SAME_PROVINCE -> "省内";
                        case OTHER_PROVINCE -> "外省也行";
                        default -> "范围说不清";
                    };
                    case UNCLEAR -> "说不清";
                } + "）";
            }
        };
    }

    /** 六项条件按 接受 / 看情况 / 不接受 归并成最多三句。 */
    private static List<String> conditions(MatchProfile p) {
        if (p.shiftAccept() == null && p.nightShiftAccept() == null && p.standAccept() == null && p.sitAccept() == null
                && p.overtimeAccept() == null && p.physicalAccept() == null) {
            return List.of();
        }
        Map<Accept, List<String>> by = new EnumMap<>(Accept.class);
        for (Condition c : Condition.values()) {
            if (!p.asked(c)) {
                continue;
            }
            Accept a = p.accept(c);
            String note = a == Accept.DEPENDS && p.conditionNotes() != null ? FOLLOW_UP.get(p.conditionNotes().get(c.name())) : null;
            by.computeIfAbsent(a, k -> new ArrayList<>()).add(note == null ? c.label() : c.label() + "（" + note + "）");
        }
        List<String> out = new ArrayList<>();
        if (by.containsKey(Accept.ACCEPT)) {
            out.add("接受：" + String.join("、", by.get(Accept.ACCEPT)));
        }
        if (by.containsKey(Accept.DEPENDS)) {
            out.add("看情况：" + String.join("、", by.get(Accept.DEPENDS)));
        }
        if (by.containsKey(Accept.REJECT)) {
            out.add("不接受：" + String.join("、", by.get(Accept.REJECT)));
        }
        return out;
    }

    // ------------------------------------------------------------------ 旧版画像

    private static List<String> legacyTags(LegacyProfile p) {
        List<String> t = new ArrayList<>();
        t.add(switch (p.factory()) {
            case YES -> "接受进厂";
            case MAYBE -> "可以考虑进厂";
            case NO -> "不接受进厂";
        });
        t.add(p.lockedCity() == null ? "地域不限" : "只看" + p.lockedCity());
        t.add(p.jobType() == null ? "工种不限" : "想做" + p.jobType().label());
        if (p.shift() != null) {
            t.add("可接受" + p.shift().label());
        }
        if (p.shiftTolerance() != null) {
            Map<LegacyProfile.ShiftTolerance, List<String>> by = new EnumMap<>(LegacyProfile.ShiftTolerance.class);
            for (ShiftType s : ShiftType.values()) {
                LegacyProfile.ShiftTolerance st = p.shiftTolerance().get(s);
                if (st == null) {
                    continue;
                }
                String note = p.shiftNotes() == null ? null : p.shiftNotes().get(s);
                by.computeIfAbsent(st, k -> new ArrayList<>()).add(note == null ? s.label() : s.label() + "（" + note + "）");
            }
            if (by.containsKey(LegacyProfile.ShiftTolerance.ACCEPT)) {
                t.add(String.join("、", by.get(LegacyProfile.ShiftTolerance.ACCEPT)) + "可以");
            }
            if (by.containsKey(LegacyProfile.ShiftTolerance.DEPENDS)) {
                t.add(String.join("、", by.get(LegacyProfile.ShiftTolerance.DEPENDS)) + "看情况");
            }
            if (by.containsKey(LegacyProfile.ShiftTolerance.REJECT)) {
                t.add(String.join("、", by.get(LegacyProfile.ShiftTolerance.REJECT)) + "不接受");
            }
        }
        if (p.dorm() != null) {
            t.add(switch (p.dorm()) {
                case REQUIRED -> "需要住宿";
                case SMALL_ROOM -> "要求 4 人间以内";
                case AIRCON -> "宿舍要有空调";
                case NONE -> "不需要住宿";
            });
        }
        t.add(switch (p.workYears()) {
            case 0 -> "无相关经验";
            case 1 -> "经验 1 年以内";
            case 2 -> "经验 1–3 年";
            default -> "经验 3 年以上";
        });
        return t;
    }
}
