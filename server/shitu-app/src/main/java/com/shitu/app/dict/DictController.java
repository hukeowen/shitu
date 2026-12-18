package com.shitu.app.dict;

import com.shitu.common.api.ApiResponse;
import com.shitu.common.enums.*;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 枚举字典：前端统一从这里取中文名，不在前端硬编码（02-架构 §13）。
 */
@Tag(name = "字典")
@RestController
@RequestMapping("/api/v1/dict")
public class DictController {

    public record DictItem(String value, String label) {
    }

    private static final List<Class<? extends LabeledEnum>> ENUMS = List.of(
            UserStatus.class, DomainTag.class, MatchScope.class, ReleaseReason.class, ActorRole.class,
            ChannelType.class, ApplicationStatus.class, JobStatus.class, CompanyStatus.class,
            ContractStatus.class, AdvanceStatus.class, FeeType.class, JobType.class, ShiftType.class,
            OpsRole.class, ClientContractStatus.class, ProjectStatus.class, MemberStatus.class, AuthDomain.class,
            // D-65 岗位结构化标签
            StandType.class, PhysicalLevel.class, OvertimeReq.class, DormType.class, MealType.class,
            LatestArrival.class, PayFrequency.class, SalaryPart.class);

    private static final Map<String, Map<String, String>> STATIC = statics();

    private static Map<String, Map<String, String>> statics() {
        Map<String, Map<String, String>> s = new LinkedHashMap<>();
        s.put("BillStatus", ordered("GENERATED", "已生成", "ISSUED", "已下发", "DISPUTED", "异议中", "CONFIRMED", "已确认", "SETTLED", "已结算"));
        s.put("DisputeStatus", ordered("OPEN", "处理中", "ACCEPTED", "已采纳", "REJECTED", "已驳回"));
        s.put("LedgerDirection", ordered("PAYABLE", "流入应付", "RECEIVABLE", "流出应收"));
        s.put("BrokerCaseStatus", ordered("OPEN", "待联系", "CONTACTED", "已联系", "RECOMMENDED", "已推荐", "APPLIED", "已报名", "RELEASED", "已释放", "CLOSED", "已结束"));
        s.put("BrokerTriggerType", ordered("LOW_MATCH", "匹配度不足", "REMATCH_LIMIT", "多次匹配未报名", "SITE_TRANSFER", "驻场流转", "JOB_CHANGE", "在职换岗"));
        s.put("ResignStatus", ordered("PENDING", "待审核", "SCHEDULED", "待生效", "APPROVED", "已通过", "REJECTED", "已驳回", "WITHDRAWN", "本人已撤回"));
        s.put("StaffSource", ordered("OWN", "本公司", "PLATFORM", "平台", "TRANSFER", "流转"));
        s.put("AbsenceType", ordered("LEAVE", "请假", "ABSENT", "旷工"));
        s.put("EmploymentOrigin", ordered("PLATFORM_ONBOARD", "平台入职", "ROSTER_IMPORT", "花名册导入"));
        s.put("ComplaintCategory", ordered("FULL_STILL_HIRING", "招满了还在招", "INFO_FALSE", "岗位信息不实", "MISMATCH_AFTER_INTERVIEW", "面试后发现不符"));
        s.put("ComplaintStatus", ordered("PENDING", "待核实", "VERIFIED", "属实", "REJECTED", "不属实"));
        s.put("KycReviewType", ordered("ID_OCCUPIED_APPEAL", "身份证被占用申诉", "BLACKLIST_APPEAL", "失信申诉", "LOW_CONFIDENCE", "识别置信度低", "FRAUD_SUSPECT", "疑似刷单注册"));
        s.put("ReviewStatus", ordered("PENDING", "待处理", "APPROVED", "已通过", "REJECTED", "已驳回"));
        s.put("BlacklistReason", ordered("UNPAID_ADVANCE", "预支未还", "FRAUD", "冒名 / 欺诈", "MALICIOUS", "恶意行为"));
        s.put("VersionStatus", ordered("DRAFT", "草稿", "ACTIVE", "生效中", "ARCHIVED", "已归档"));
        s.put("NotifyChannel", ordered("INBOX", "站内信", "SMS", "短信"));
        // 题库 v3（D-65）的画像字段在前，旧题库（v1 / v2）的字段在后
        s.put("QuizProfileField", ordered("job_history", "做过的工种", "job_reject", "绝对不做的工种", "last_salary", "上一份到手",
                "salary_floor", "最低到手要求", "current_area", "现居区域", "commute", "通勤接受度", "commute_cond", "通勤追问",
                "relocate", "外派范围", "age", "年龄", "work_conditions", "工作条件接受度", "living_plan", "居住安排",
                "available_time", "到岗时间", "health", "身体情况",
                "accept_factory", "进厂意愿（旧）", "locked_region", "地域锁定（旧）", "expect_job_type", "想做的工种（旧）",
                "expect_salary", "工资要求（旧）", "shift_pref", "班次（旧）", "shift_matrix", "班次接受度（旧）", "dorm_req", "住宿（旧）",
                "work_years", "经验（旧）"));
        s.put("QuizMatchRole", ordered("HARD_FILTER", "硬过滤", "SOFT_WEIGHT", "软打分"));
        s.put("QuizQuestionType", ordered("JUDGE", "判断题", "CHOICE", "单选题", "MULTI", "多选题", "AREA", "区域选择", "NUMBER", "数字题",
                "MATRIX", "矩阵题"));
        // D-65 画像与匹配结果里的取值
        s.put("MatchLevel", ordered("HIGH", "很合适", "MEDIUM", "比较合适", "LOW", "基本合适"));
        s.put("SalaryRange", ordered("BELOW_4000", "4000 以下", "R4000_5000", "4000—5000", "R5000_6000", "5000—6000",
                "R6000_8000", "6000—8000", "R8000_10000", "8000—10000", "ABOVE_10000", "10000 以上",
                "BELOW_5000", "5000 以下", "R5000_7000", "5000—7000", "ABOVE_7000", "7000 以上", "UNKNOWN", "不确定"));
        s.put("CommuteAccept", ordered("WITHIN_30MIN", "30 分钟内", "WITHIN_60MIN", "60 分钟内", "DORM", "能住宿舍", "FLEXIBLE", "看情况"));
        s.put("CommuteCond", ordered("FARTHER", "通勤再远一点", "DORM", "可以住宿舍", "RELOCATE", "可以外派", "UNCLEAR", "说不清"));
        s.put("RelocateAccept", ordered("NONE", "不外派", "SAME_CITY", "同市", "SAME_PROVINCE", "省内", "OTHER_PROVINCE", "外省", "UNSURE", "说不清"));
        s.put("ConditionAccept", ordered("ACCEPT", "接受", "REJECT", "不接受", "DEPENDS", "看情况"));
        s.put("WorkCondition", ordered("DAY", "白班", "NIGHT", "夜班 / 两班倒", "STAND", "站班", "SIT", "坐班", "OVERTIME", "加班", "PHYSICAL", "体力活"));
        s.put("ConditionFollowUp", ordered("SUBSIDY_BETTER", "补贴高一点", "OCCASIONALLY_OK", "偶尔可以", "COMP_TIME", "有调休", "UNCLEAR", "说不清"));
        s.put("LivingPlan", ordered("HOME", "住家里 / 亲戚家，每天通勤", "DORM", "住厂里宿舍", "RENT", "自己租房", "UNSURE", "还没想好"));
        s.put("Health", ordered("GOOD", "能正常上班", "MINOR", "有点小毛病，不影响干活", "LIMITED", "有些活干不了", "TALK", "想当面说"));
        s.put("NoMatchCause", ordered("SUPPLY_SHORT", "岗位供给不足", "NO_JOB_IN_AREA", "所在区域没有岗位", "SALARY_FLOOR_HIGH", "工资底线过高",
                "HARD_FILTER", "硬条件卡得多", "RULE_STRICT", "匹配规则过严"));
        s.put("AvailableTime", ordered("ANYTIME", "三天内", "WITHIN_WEEK", "一周内", "WITHIN_MONTH", "一个月内", "UNSURE", "还不确定"));
        s.put("MatchDefaultFlag", ordered("NEWBIE_DEFAULT", "按新手友好岗位推荐", "SALARY_DEFAULT", "工资底线按默认处理",
                "COMMUTE_DEFAULT", "按通勤可协商推荐", "RELOCATE_DEFAULT", "外派范围按同市和省内", "CONDITION_DEFAULT", "有条件选了看情况",
                "LIVING_DEFAULT", "按有住宿条件推荐", "ARRIVAL_DEFAULT", "按一周内可到岗"));
        s.put("FactoryWillingness", ordered("YES", "接受", "MAYBE", "可以试试", "NO", "不接受"));
        s.put("LockedRegion", ordered("LOCKED", "锁定城市", "ANY", "不限"));
        s.put("DormRequirement", ordered("REQUIRED", "必须包住", "SMALL_ROOM", "4 人间以内", "AIRCON", "要有空调", "NONE", "不需要住宿"));
        s.put("KycResult", ordered("UNDERAGE", "未满 16 岁", "ID_OCCUPIED", "证件已被占用", "BLACKLISTED", "平台失信",
                "VERIFY_FAILED", "姓名与证件不一致", "ID_MISMATCH", "证件号无效", "PASS", "通过"));
        s.put("IncidentSeverity", ordered("MINOR", "轻伤", "SERIOUS", "需送医", "CRITICAL", "危重"));
        s.put("IncidentStatus", ordered("OPEN", "处理中", "CLOSED", "已结案"));
        s.put("CreditRule", ordered("MANUAL", "人工调整", "COMPLAINT_3X", "投诉属实累计 3 次", "STALE_JOB", "岗位长期未更新", "FRAUD_REGISTER", "刷单注册"));
        s.put("PenaltyLevel", ordered("1", "一级 · 警告", "2", "二级 · 限流 30 天", "3", "三级 · 封禁"));
        s.put("KycStatus", ordered("NONE", "未实名", "VERIFIED", "已实名", "REVIEWING", "人工复核中", "REJECTED", "未通过"));
        s.put("LifecycleEvent", ordered("REGISTER_VIA_COMPANY", "扫码注册", "REGISTER_PUBLIC", "自主注册", "ROSTER_IMPORT", "花名册导入",
                "APPLY", "报名", "INTERVIEW_PASS", "面试通过", "CONTRACT_SIGNED", "签约入职", "INTERVIEW_FAIL", "面试未通过",
                "CANCEL_APPLICATION", "取消报名", "MARK_NO_SHOW", "爽约", "TIMEOUT_24H", "24 小时未跟进", "CONFIRM_TIMEOUT", "确权超时",
                "RELEASE_MANUAL", "人工释放", "BROKER_SLA_TIMEOUT", "经纪人超时释放", "RESIGN", "离职", "INTERNAL_TRANSFER", "内部调岗",
                "COMPANY_CLOSED", "公司注销"));
        s.put("EmploymentEndReason", ordered("RESIGNED", "离职", "COMPANY_CLOSED", "公司注销"));
        s.put("FeedbackCategory", ordered("ACCOUNT", "账号与登录", "JOB", "岗位与报名", "PAY", "工资与预支", "CONTRACT", "合同与入职", "SUGGEST", "意见建议", "OTHER", "其他"));
        s.put("FeedbackStatus", ordered("OPEN", "待处理", "REPLIED", "已回复", "CLOSED", "已关闭"));
        s.put("PayslipAppealItem", ordered("GROSS", "应发工资", "SOCIAL", "社保", "TAX", "个税", "OTHER_DEDUCT", "其他扣款", "ADVANCE_DEDUCT", "预支抵扣", "NET", "实发金额", "OTHER", "其他"));
        s.put("PayslipAppealStatus", ordered("OPEN", "待处理", "RESOLVED", "已受理", "REJECTED", "未受理"));
        s.put("AdvanceStep", ordered("SITE", "驻场初审", "PM", "项目经理终审", "PAYOUT", "拨款"));
        s.put("AdvanceDecision", ordered("APPROVE", "通过", "REJECT", "驳回"));
        s.put("AdvanceLedgerType", ordered("PAYOUT", "预支拨款", "DEDUCT", "工资抵扣", "WRITE_OFF", "离职结清 / 核销"));
        return s;
    }

    private static Map<String, String> ordered(String... kv) {
        Map<String, String> m = new LinkedHashMap<>();
        for (int i = 0; i < kv.length; i += 2) {
            m.put(kv[i], kv[i + 1]);
        }
        return m;
    }

    private static final Map<String, List<DictItem>> DICT = build();

    private static Map<String, List<DictItem>> build() {
        Map<String, List<DictItem>> m = new LinkedHashMap<>();
        for (Class<? extends LabeledEnum> c : ENUMS) {
            m.put(c.getSimpleName(), Arrays.stream(c.getEnumConstants())
                    .map(e -> new DictItem(e.name(), e.label())).toList());
        }
        // 只存在于表字段 / 接口里的取值（未建 Java 枚举），同样由后端统一给中文名
        STATIC.forEach((type, items) -> m.put(type, items.entrySet().stream().map(e -> new DictItem(e.getKey(), e.getValue())).toList()));
        return Map.copyOf(m);
    }

    @Operation(summary = "全部枚举字典")
    @GetMapping
    public ApiResponse<Map<String, List<DictItem>>> all() {
        return ApiResponse.ok(DICT);
    }
}
