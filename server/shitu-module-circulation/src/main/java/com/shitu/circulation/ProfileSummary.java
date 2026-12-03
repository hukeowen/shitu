package com.shitu.circulation;

import com.shitu.matching.domain.MatchProfile;
import com.shitu.matching.domain.ProfileDigest;

/**
 * AI 分析报告的画像摘要（模板拼接；大模型润色可选，02-架构 §8）。
 * 内容来自 {@link ProfileDigest}（D-65）：做过 / 绝对不做的工种、上一份到手档位、底线是否不确定、现居区域、
 * 通勤接受度、六项条件接受度、居住安排、到岗时间——不含工资底线金额和年龄。
 */
final class ProfileSummary {

    private ProfileSummary() {
    }

    static String of(MatchProfile p, int matchCount, String trigger) {
        String why = switch (trigger == null ? "" : trigger) {
            case "LOW_MATCH" -> "匹配度不足自动转入";
            case "REMATCH_LIMIT" -> "本周期已匹配 " + matchCount + " 次未报名";
            case "SITE_TRANSFER" -> "驻场流转";
            default -> "";
        };
        return String.join("；", ProfileDigest.tags(p)) + (why.isEmpty() ? "" : "。入池原因：" + why);
    }
}
