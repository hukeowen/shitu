package com.shitu.matching.session;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;

@Data
@TableName("match_result")
public class MatchResult {
    @TableId(type = IdType.AUTO)
    private Long id;
    private String sessionId;
    private Integer rankNo;
    private String jobId;
    private BigDecimal matchScore;
    /** HIGH / MEDIUM / LOW（V1_7_8；旧记录为 null，读取时按分数现算） */
    private String matchLevel;
    private BigDecimal jobWeight;
    private BigDecimal sortScore;
    /** JSON：各因子得分 */
    private String factorScores;
    private String reasonText;
    /** JSON 字符串数组：风险提示（V1_7_8） */
    private String risks;
    /** JSON 字符串数组：这条结果涉及的默认策略说明（V1_7_8） */
    private String defaultNotes;
    private Boolean displayed;
}
