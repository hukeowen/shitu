package com.shitu.matching.quiz;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.extension.handlers.JacksonTypeHandler;
import com.shitu.matching.domain.ProfileBuilder;
import lombok.Data;

import java.util.List;

@Data
@TableName(value = "quiz_question", autoResultMap = true)
public class QuizQuestion {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Integer versionId;
    private Integer seq;
    /** 大题号（1–7，V1_7_8 新增）：题库 v3 一个大题拆成几行小题；旧版本 = seq */
    private Integer groupNo;
    /** JUDGE 判断题 / CHOICE 单选 / NUMBER 数字 / MATRIX 矩阵 / MULTI 多选 / AREA 区域选择（D-62 / D-65） */
    private String questionType;
    private String stem;
    private String hint;
    private String profileField;
    /** HARD_FILTER / SOFT_WEIGHT */
    private String matchRole;
    @TableField(typeHandler = JacksonTypeHandler.class)
    private List<ProfileBuilder.OptionDef> options;
    /** 题型参数：数字范围、矩阵追问、多选上限 / 互斥 / 动态选项、追问出现条件；没有参数为 null（V1_7_7 新增列） */
    @TableField(typeHandler = JacksonTypeHandler.class)
    private ProfileBuilder.QuestionConfig config;

    public ProfileBuilder.QuestionDef toDef() {
        return new ProfileBuilder.QuestionDef(seq, groupNo, questionType, profileField, matchRole,
                options == null ? List.of() : options, config);
    }
}
