package com.shitu.matching.session;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/** 答题会话（快照：所用题库 / 引擎版本、答案、画像 → 结果可复现、可解释）。 */
@Data
@TableName("match_session")
public class MatchSession {
    @TableId(type = IdType.INPUT)
    private String sessionId;
    private String userId;
    private Integer quizVersionId;
    private Integer engineVersionId;
    /** ALL_PLATFORM / OWN_COMPANY */
    private String scope;
    private String scopeCompanyId;
    /** JSON 数组：ProfileBuilder.Answer（v3：seq + code / codes / area / number / matrix / notes） */
    private String answers;
    /** JSON：MatchProfile（profile_version = 3）；更早的会话是旧结构，统一用 MatchProfile.read 读取 */
    private String profile;
    /** 画像结构版本：3 = D-65 的 v3 画像；null = 旧结构 */
    private Integer profileVersion;
    /** JSON 字符串数组：本次画像用到的默认策略标记（V1_7_8） */
    private String defaultFlags;
    /** JSON 字符串数组：这次答案触发的一致性校验（D-74，V1_8_3）；null = 早于 D-74 的会话 */
    private String consistencyChecks;
    /** JSON：没匹配到岗位时的原因诊断（NoMatchDiagnosis，D-79，V1_8_4）；匹配到了为 null。只给平台看 */
    private String diagnosis;
    /** MATCHED / NO_MATCH */
    private String status;
    private LocalDateTime startedAt;
    private LocalDateTime finishedAt;
}
