package com.shitu.job;

import com.baomidou.mybatisplus.annotation.FieldStrategy;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.annotation.Version;
import com.baomidou.mybatisplus.extension.handlers.JacksonTypeHandler;
import com.shitu.common.enums.DormType;
import com.shitu.common.enums.JobStatus;
import com.shitu.common.enums.JobType;
import com.shitu.common.enums.LatestArrival;
import com.shitu.common.enums.MealType;
import com.shitu.common.enums.OvertimeReq;
import com.shitu.common.enums.PayFrequency;
import com.shitu.common.enums.PhysicalLevel;
import com.shitu.common.enums.ShiftType;
import com.shitu.common.enums.StandType;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

@Data
@TableName(value = "job", autoResultMap = true)
public class Job {

    @TableId(type = IdType.INPUT)
    private String jobId;
    private String companyId;
    private String projectId;
    private String clientId;
    private String title;
    /** 主工种 = jobTags 的第一个（D-65 起由 jobTags 推出，保留给旧查询与报表）。 */
    private JobType jobType;
    /** 工种标签（D-65，JobType 编码，至少 1 个）：匹配时与求职者「做过 / 绝对不做」的工种比较。存编码字符串，读取用 {@link #tags()}。 */
    @TableField(typeHandler = JacksonTypeHandler.class)
    private List<String> jobTags;
    private Boolean factoryJob;
    /** 月综合到手工资区间（到手口径，不是底薪）。 */
    private BigDecimal salaryMin;
    private BigDecimal salaryMax;
    private PayFrequency payFrequency;
    /** 薪资结构（SalaryPart 编码数组；只用于展示，不构成承诺）。 */
    @TableField(typeHandler = JacksonTypeHandler.class)
    private List<String> salaryStructure;
    private ShiftType shiftType;
    private StandType standType;
    private PhysicalLevel physicalLevel;
    private OvertimeReq overtimeReq;
    /** 由 dormType 推出（PROVIDED_FREE / PROVIDED_PAID = true），与之保持同步。 */
    private Boolean dormProvided;
    private DormType dormType;
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private Integer dormRoomSize;
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private Boolean dormAircon;
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private Boolean dormPrivateBath;
    /** 由 mealType 推出（FREE_MEAL = true），与之保持同步。 */
    private Boolean mealProvided;
    private MealType mealType;
    private Integer minWorkYears;
    private Integer ageMin;
    private Integer ageMax;
    private LatestArrival latestArrival;
    private Boolean newbieFriendly;
    private Boolean trainingProvided;
    private String duties;
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private String benefits;
    @TableField(typeHandler = JacksonTypeHandler.class, updateStrategy = FieldStrategy.ALWAYS)
    private List<String> requiredDocuments;
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private String notes;
    private String interviewAddress;
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private String interviewTimeDesc;
    private Integer quotaTotal;
    private Integer quotaRemaining;
    private JobStatus jobStatus;
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private String auditRemark;
    private LocalDateTime submittedAt;
    private LocalDateTime postedAt;
    private LocalDateTime decayResetAt;
    /** 仅平台可见（R-14），租户接口不得返回。 */
    private BigDecimal matchWeight;
    private Integer complaintVerified;
    private LocalDateTime lastInfoUpdateAt;
    private String createdBy;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
    @Version
    private Integer version;

    public int occupied() {
        return quotaTotal - quotaRemaining;
    }

    /** 工种标签（解析成枚举；库里没有标签的旧数据退回主工种；认不出的编码忽略）。 */
    public List<JobType> tags() {
        List<JobType> out = new java.util.ArrayList<>();
        if (jobTags != null) {
            for (String t : jobTags) {
                try {
                    JobType jt = JobType.valueOf(t);
                    if (!out.contains(jt)) {
                        out.add(jt);
                    }
                } catch (IllegalArgumentException | NullPointerException ignore) {
                    // 认不出的编码不参与匹配
                }
            }
        }
        if (out.isEmpty() && jobType != null) {
            out.add(jobType);
        }
        return out;
    }

    /** 结构化标签是否齐全（D-65：缺任意一项的岗位不进推荐池）。 */
    public boolean tagsComplete() {
        return !tags().isEmpty() && shiftType != null && standType != null && physicalLevel != null && overtimeReq != null
                && dormType != null && mealType != null && latestArrival != null && newbieFriendly != null
                && trainingProvided != null && payFrequency != null;
    }
}
