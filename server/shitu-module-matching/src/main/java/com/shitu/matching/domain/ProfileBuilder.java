package com.shitu.matching.domain;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.shitu.common.enums.JobType;
import com.shitu.common.enums.ShiftType;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * 答案 → 画像（C-302 / C-303）。题目来自题库当前生效版本，按 {@code profile_field} 识别含义，
 * 平台调整题目文案、选项文字、顺序都不影响画像生成。
 * <p>题库 v3（D-65）：7 个大题拆成若干行小题（{@link QuestionDef#groupNo()} 相同的属于同一大题），题型：
 * <ul>
 *   <li>JUDGE / CHOICE：单选，答案为选项编码 {@link Answer#code()}；</li>
 *   <li>MULTI：多选，答案为 {@link Answer#codes()}；{@code config.maxPick} 限制个数，{@code config.exclusive} 里的选项不能与其它选项同选；
 *       {@code config.dynamic = JOB_TAGS} 时选项由服务端按在招岗位的工种动态生成，答案里任何合法的工种编码都接受；</li>
 *   <li>AREA：省 / 市 / 区县（必填）+ 镇街（选填），答案为 {@link Answer#area()}；</li>
 *   <li>NUMBER：数字输入（年龄），范围 {@code config.min}–{@code config.max}；</li>
 *   <li>MATRIX：每行一个条件，固定三列 接受 / 不接受 / 看情况；选「看情况」的行在 {@link Answer#notes()} 里给追问答案
 *       （{@code config.followUpOptions} 里的编码；没给按「说不清」）。</li>
 * </ul>
 * {@code config.showIf} 控制追问是否出现：不出现的小题不用答，答了也忽略。
 * <p>题库 v1 / v2（没有 job_history 字段的题目集）仍按旧规则生成 {@link LegacyProfile} 再转成 v3 画像，
 * 保证平台把归档版本重新发布（回滚）后还能匹配。
 */
public final class ProfileBuilder {

    public static final String JUDGE = "JUDGE";
    public static final String CHOICE = "CHOICE";
    public static final String NUMBER = "NUMBER";
    public static final String MATRIX = "MATRIX";
    public static final String MULTI = "MULTI";
    public static final String AREA = "AREA";
    public static final Set<String> TYPES = Set.of(JUDGE, CHOICE, NUMBER, MATRIX, MULTI, AREA);

    /** 矩阵题固定三列：接受 / 不接受 / 看情况。 */
    public static final List<String> MATRIX_COLUMNS = List.of("ACCEPT", "REJECT", "DEPENDS");
    public static final int NOTE_MAX = 50;
    /** 年龄题允许配置的最大范围（D-15 未满 16 岁不能注册）；题库 v3 实际配置为 18–60。 */
    public static final int AGE_MIN = 16;
    public static final int AGE_MAX = 65;
    /** 动态选项来源：在招岗位的工种标签。 */
    public static final String DYNAMIC_JOB_TAGS = "JOB_TAGS";
    /** 年龄题的填法：选出生年月（页面换算成年龄提交；库里只留年龄，不留生日）。 */
    public static final String INPUT_BIRTH_YM = "BIRTH_YM";
    /** 第 1 题「都没做过」、「没有（绝对不想做的）」的选项编码。 */
    public static final String CODE_NONE_DONE = "NONE_DONE";
    public static final String CODE_NONE = "NONE";
    /** 矩阵追问没答时的默认编码。 */
    public static final String FOLLOW_UP_UNCLEAR = "UNCLEAR";

    /** 题库 v3 的画像字段。 */
    public static final String F_JOB_HISTORY = "job_history";
    public static final String F_JOB_REJECT = "job_reject";
    public static final String F_LAST_SALARY = "last_salary";
    public static final String F_SALARY_FLOOR = "salary_floor";
    public static final String F_CURRENT_AREA = "current_area";
    public static final String F_COMMUTE = "commute";
    public static final String F_COMMUTE_COND = "commute_cond";
    public static final String F_RELOCATE = "relocate";
    public static final String F_AGE = "age";
    public static final String F_WORK_CONDITIONS = "work_conditions";
    public static final String F_LIVING_PLAN = "living_plan";
    public static final String F_AVAILABLE_TIME = "available_time";
    /** 题库 v4（D-79）：身体情况能不能正常上班（单选）。只给对接的招聘老师参考，不参与过滤和打分。 */
    public static final String F_HEALTH = "health";
    public static final Set<String> V3_FIELDS = Set.of(F_JOB_HISTORY, F_JOB_REJECT, F_LAST_SALARY, F_SALARY_FLOOR,
            F_CURRENT_AREA, F_COMMUTE, F_COMMUTE_COND, F_RELOCATE, F_AGE, F_WORK_CONDITIONS, F_LIVING_PLAN, F_AVAILABLE_TIME,
            F_HEALTH);
    /**
     * 题库 v3 / v4 必须包含的字段（追问 commute_cond / relocate / job_reject 可以不设；
     * 「上班后住哪儿」living_plan 和「身体情况」health 也可以不设：v4 取消了前者、加了后者，D-79）。
     */
    public static final Set<String> V3_REQUIRED = Set.of(F_JOB_HISTORY, F_SALARY_FLOOR, F_CURRENT_AREA, F_COMMUTE, F_AGE,
            F_WORK_CONDITIONS, F_AVAILABLE_TIME);

    /** 选项定义（与 quiz_question.options JSON 一致）。value 可为字符串或数字；工资题用 min / max；矩阵题每个选项是一行。 */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record OptionDef(String code, String label, String sub, String value, BigDecimal min, BigDecimal max,
                            Boolean needRegion) {
        public static OptionDef of(String code, String label) {
            return new OptionDef(code, label, null, code, null, null, null);
        }
    }

    /** 矩阵题「看情况」的固定追问选项。 */
    public record FollowUpOption(String code, String label) {
    }

    /**
     * 追问出现条件：前面某个小题（按 profile_field）的答案满足条件才出现。
     *
     * @param field    被依赖的小题的 profile_field（必须排在前面）
     * @param codes    答案里含其中任意一个编码才出现；null / 空 = 不限
     * @param notCodes 答案里含其中任意一个编码就不出现；null / 空 = 不限
     */
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    public record ShowIf(String field, List<String> codes, List<String> notCodes) {
    }

    /**
     * 题型参数（quiz_question.config JSON；没有参数的题为 null）。
     *
     * @param min             数字题下限
     * @param max             数字题上限
     * @param unit            数字题单位（如「岁」）
     * @param followUp        矩阵题选「看情况」时的中性追问（如「什么情况下可以？」），null = 不追问
     * @param followUpOptions 矩阵题追问的固定选项；为空时追问是自由填写（题库 v2 的做法）
     * @param maxPick         多选题最多选几个；null = 不限
     * @param exclusive       多选题的互斥选项编码：选了它就不能再选别的
     * @param showIf          追问出现条件；null = 总是出现
     * @param dynamic         JOB_TAGS = 选项由服务端按在招岗位的工种动态生成，库里只存排在最后的固定选项
     * @param input           数字题的填法：BIRTH_YM = 让用户选出生年月，由页面换算成年龄再提交（D-79）；null = 直接填数字
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record QuestionConfig(Integer min, Integer max, String unit, String followUp,
                                 List<FollowUpOption> followUpOptions, Integer maxPick, List<String> exclusive,
                                 ShowIf showIf, String dynamic, String input) {
        /** 数字题。 */
        public static QuestionConfig number(int min, int max, String unit) {
            return new QuestionConfig(min, max, unit, null, null, null, null, null, null, null);
        }

        /** 矩阵题（自由填写的追问）。 */
        public static QuestionConfig matrix(String followUp) {
            return new QuestionConfig(null, null, null, followUp, null, null, null, null, null, null);
        }

        /** 矩阵题（固定追问选项）。 */
        public static QuestionConfig matrix(String followUp, List<FollowUpOption> options) {
            return new QuestionConfig(null, null, null, followUp, options, null, null, null, null, null);
        }

        /** 多选题。 */
        public static QuestionConfig multi(Integer maxPick, List<String> exclusive, String dynamic, ShowIf showIf) {
            return new QuestionConfig(null, null, null, null, null, maxPick, exclusive, showIf, dynamic, null);
        }

        /** 只有出现条件。 */
        public static QuestionConfig showIf(String field, List<String> codes) {
            return new QuestionConfig(null, null, null, null, null, null, null, new ShowIf(field, codes, null), null, null);
        }
    }

    /**
     * @param seq     行号（答案按它对应题目）
     * @param groupNo 大题号（1–7）；旧题库没有，按 seq 处理
     */
    public record QuestionDef(int seq, Integer groupNo, String questionType, String profileField, String matchRole,
                              List<OptionDef> options, QuestionConfig config) {
        /** 单选题（题库 v1 的写法）。 */
        public QuestionDef(int seq, String profileField, String matchRole, List<OptionDef> options) {
            this(seq, null, CHOICE, profileField, matchRole, options, null);
        }

        public QuestionDef(int seq, String questionType, String profileField, String matchRole, List<OptionDef> options,
                           QuestionConfig config) {
            this(seq, null, questionType, profileField, matchRole, options, config);
        }

        String type() {
            return questionType == null ? CHOICE : questionType;
        }

        /** 给用户看的题号。 */
        int no() {
            return groupNo == null || groupNo <= 0 ? seq : groupNo;
        }
    }

    /**
     * 用户对某一行小题的回答（按题型只填对应的字段）：
     * 单选 code；多选 codes；区域 area；数字 number；矩阵 matrix（行编码 → ACCEPT / REJECT / DEPENDS）
     * 与 notes（行编码 → 追问答案）。旧会话（题库 v1 / v2）的答案只有 seq / code / region / number / matrix / notes，照样能读出来。
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Answer(int seq, String code, String region, Integer number, Map<String, String> matrix,
                         Map<String, String> notes, List<String> codes, MatchProfile.Area area) {
        @JsonCreator
        public Answer {
        }

        public Answer(int seq, String code, String region) {
            this(seq, code, region, null, null, null, null, null);
        }

        public static Answer choice(int seq, String code) {
            return new Answer(seq, code, null, null, null, null, null, null);
        }

        public static Answer number(int seq, int n) {
            return new Answer(seq, null, null, n, null, null, null, null);
        }

        public static Answer matrix(int seq, Map<String, String> matrix, Map<String, String> notes) {
            return new Answer(seq, null, null, null, matrix, notes, null, null);
        }

        public static Answer multi(int seq, String... codes) {
            return new Answer(seq, null, null, null, null, null, List.of(codes), null);
        }

        public static Answer area(int seq, String province, String city, String district, String town) {
            return new Answer(seq, null, null, null, null, null, null, new MatchProfile.Area(province, city, district, town));
        }
    }

    public static final class InvalidAnswerException extends RuntimeException {
        public InvalidAnswerException(String message) {
            super(message);
        }
    }

    private ProfileBuilder() {
    }

    /** 题目集是不是题库 v3 的结构（含 job_history 字段）。 */
    public static boolean isV3(List<QuestionDef> questions) {
        return questions.stream().anyMatch(q -> F_JOB_HISTORY.equals(q.profileField()));
    }

    /**
     * @param age 已实名时的年龄（实名年龄优先于自报年龄），否则为 null
     * @throws InvalidAnswerException 漏答、选项不存在、超过可选个数、互斥选项同选、区域没选全、数字超范围、矩阵有行没选
     */
    public static MatchProfile build(List<QuestionDef> questions, List<Answer> answers, Integer age,
                                     BigDecimal lng, BigDecimal lat) {
        if (!isV3(questions)) {
            return MatchProfile.fromLegacy(buildLegacy(questions, answers, age, lng, lat));
        }
        Map<Integer, Answer> bySeq = new HashMap<>();
        for (Answer a : answers) {
            if (a != null) {
                bySeq.put(a.seq(), a);
            }
        }
        // 已答小题选中的编码（showIf 判断用）与选中的选项
        Map<String, List<String>> picked = new HashMap<>();
        Map<String, OptionDef> chosen = new HashMap<>();
        MatchProfile.Builder b = new MatchProfile.Builder();
        b.lng = lng;
        b.lat = lat;
        Integer answeredAge = null;
        Set<Integer> missing = new LinkedHashSet<>();
        boolean anyDepends = false;
        for (QuestionDef q : questions) {
            if (!visible(q, picked)) {
                continue;
            }
            Answer a = bySeq.get(q.seq());
            if (a == null || unanswered(q, a)) {
                missing.add(q.no());
                continue;
            }
            switch (q.type()) {
                case NUMBER -> {
                    checkNumber(q, a);
                    if (F_AGE.equals(q.profileField())) {
                        answeredAge = a.number();
                    }
                }
                case MULTI -> {
                    List<String> codes = multiCodes(q, a);
                    picked.put(q.profileField(), codes);
                    if (F_JOB_HISTORY.equals(q.profileField())) {
                        b.jobNewbie = codes.contains(CODE_NONE_DONE);
                        b.jobHistory = jobTypes(codes);
                    } else if (F_JOB_REJECT.equals(q.profileField())) {
                        b.jobReject = jobTypes(codes);
                    }
                }
                case AREA -> {
                    MatchProfile.Area area = checkArea(q, a);
                    if (F_CURRENT_AREA.equals(q.profileField())) {
                        b.currentArea = area;
                    }
                }
                case MATRIX -> {
                    for (OptionDef row : q.options()) {
                        String v = a.matrix().get(row.code());
                        if (v == null || !MATRIX_COLUMNS.contains(v)) {
                            throw new InvalidAnswerException("第 " + q.no() + " 题「" + row.label() + "」还没选");
                        }
                        String note = followUp(q, a, row, v);
                        if (F_WORK_CONDITIONS.equals(q.profileField())) {
                            MatchProfile.Condition c = parseCondition(row.value());
                            MatchProfile.Accept acc = MatchProfile.Accept.valueOf(v);
                            b.set(c, acc);
                            if (acc == MatchProfile.Accept.DEPENDS) {
                                anyDepends = true;
                                if (note != null) {
                                    b.conditionNotes.put(c.name(), note);
                                }
                            }
                        }
                    }
                }
                default -> {
                    OptionDef opt = q.options().stream().filter(o -> o.code().equals(a.code())).findFirst()
                            .orElseThrow(() -> new InvalidAnswerException("第 " + q.no() + " 题选项不存在"));
                    chosen.put(q.profileField(), opt);
                    picked.put(q.profileField(), List.of(opt.code()));
                }
            }
        }
        if (!missing.isEmpty()) {
            throw new InvalidAnswerException("还有 " + missing.size() + " 道题没答完（第 "
                    + String.join("、", missing.stream().map(String::valueOf).toList()) + " 题）");
        }

        // 第 2 题：上一份到手档位 + 最低底线。底线「不确定」→ 取上一份的档；两个都不确定 → 底线留空，由打分器按默认策略处理
        OptionDef last = chosen.get(F_LAST_SALARY);
        OptionDef floor = chosen.get(F_SALARY_FLOOR);
        boolean lastKnown = last != null && last.min() != null && !MatchProfile.SALARY_UNKNOWN.equals(last.value());
        b.lastSalaryRange = lastKnown ? last.value() : MatchProfile.SALARY_UNKNOWN;
        boolean floorKnown = floor != null && floor.min() != null && !MatchProfile.SALARY_UNKNOWN.equals(floor.value());
        b.salaryUnsure = !floorKnown;
        OptionDef basis = floorKnown ? floor : lastKnown ? last : null;
        if (basis != null) {
            b.salaryFloorMin = basis.min().intValue();
            b.salaryFloorMax = basis.max() == null ? null : Integer.valueOf(basis.max().intValue());
        }

        // 第 3 题：通勤；只有「看情况」→「可以外派」才有外派范围
        b.commuteAccept = value(chosen, F_COMMUTE).map(MatchProfile.CommuteAccept::valueOf).orElse(MatchProfile.CommuteAccept.FLEXIBLE);
        b.commuteCond = b.commuteAccept == MatchProfile.CommuteAccept.FLEXIBLE
                ? value(chosen, F_COMMUTE_COND).map(MatchProfile.CommuteCond::valueOf).orElse(null) : null;
        b.relocateAccept = b.commuteCond == MatchProfile.CommuteCond.RELOCATE
                ? value(chosen, F_RELOCATE).map(MatchProfile.RelocateAccept::valueOf).orElse(MatchProfile.RelocateAccept.UNSURE)
                : MatchProfile.RelocateAccept.NONE;
        b.age = age != null ? age : answeredAge;
        // 题库 v4 不再问「上班后住哪儿」：居住安排留空（打分按「看岗位」算，不触发宿舍硬过滤，也不写默认说明）
        boolean asksLiving = questions.stream().anyMatch(q -> F_LIVING_PLAN.equals(q.profileField()));
        b.livingPlan = asksLiving
                ? value(chosen, F_LIVING_PLAN).map(MatchProfile.LivingPlan::valueOf).orElse(MatchProfile.LivingPlan.UNSURE) : null;
        b.health = value(chosen, F_HEALTH).map(MatchProfile.Health::valueOf).orElse(null);
        b.availableTime = value(chosen, F_AVAILABLE_TIME).map(MatchProfile.AvailableTime::valueOf)
                .orElse(MatchProfile.AvailableTime.UNSURE);

        // 默认策略标记（原文第二部分第 5 节）
        if (b.jobNewbie) {
            b.defaultFlags.add(MatchProfile.Flags.NEWBIE);
        }
        if (b.salaryUnsure) {
            b.defaultFlags.add(MatchProfile.Flags.SALARY);
        }
        if (b.commuteAccept == MatchProfile.CommuteAccept.FLEXIBLE) {
            b.defaultFlags.add(MatchProfile.Flags.COMMUTE);
        }
        if (b.relocateAccept == MatchProfile.RelocateAccept.UNSURE) {
            b.defaultFlags.add(MatchProfile.Flags.RELOCATE);
        }
        if (anyDepends) {
            b.defaultFlags.add(MatchProfile.Flags.CONDITION);
        }
        if (b.livingPlan == MatchProfile.LivingPlan.UNSURE) {
            b.defaultFlags.add(MatchProfile.Flags.LIVING);
        }
        if (b.availableTime == MatchProfile.AvailableTime.UNSURE) {
            b.defaultFlags.add(MatchProfile.Flags.ARRIVAL);
        }
        return b.build();
    }

    /** 追问是否出现（按前面小题已选的编码判断）。被依赖的小题没出现 / 没答 → 追问也不出现。 */
    static boolean visible(QuestionDef q, Map<String, List<String>> picked) {
        ShowIf s = q.config() == null ? null : q.config().showIf();
        if (s == null || s.field() == null) {
            return true;
        }
        List<String> got = picked.get(s.field());
        if (got == null) {
            return false;
        }
        if (s.codes() != null && !s.codes().isEmpty() && got.stream().noneMatch(s.codes()::contains)) {
            return false;
        }
        return s.notCodes() == null || got.stream().noneMatch(s.notCodes()::contains);
    }

    private static boolean unanswered(QuestionDef q, Answer a) {
        return switch (q.type()) {
            case NUMBER -> a.number() == null;
            case MATRIX -> a.matrix() == null || a.matrix().isEmpty();
            case MULTI -> a.codes() == null || a.codes().stream().noneMatch(c -> c != null && !c.isBlank());
            case AREA -> a.area() == null;
            default -> a.code() == null;
        };
    }

    private static void checkNumber(QuestionDef q, Answer a) {
        int min = q.config() != null && q.config().min() != null ? q.config().min() : AGE_MIN;
        int max = q.config() != null && q.config().max() != null ? q.config().max() : AGE_MAX;
        if (a.number() < min || a.number() > max) {
            String unit = q.config() != null && q.config().unit() != null ? q.config().unit() : "";
            throw new InvalidAnswerException("第 " + q.no() + " 题请填 " + min + "–" + max + " " + unit + "之间的数");
        }
    }

    /** 多选题：去重、校验选项存在、互斥、个数上限。 */
    private static List<String> multiCodes(QuestionDef q, Answer a) {
        QuestionConfig cfg = q.config();
        boolean dynamicTags = cfg != null && DYNAMIC_JOB_TAGS.equals(cfg.dynamic());
        Map<String, OptionDef> byCode = new HashMap<>();
        q.options().forEach(o -> byCode.put(o.code(), o));
        List<String> codes = new ArrayList<>();
        for (String c : a.codes()) {
            if (c == null || c.isBlank() || codes.contains(c)) {
                continue;
            }
            if (!byCode.containsKey(c) && !(dynamicTags && isJobType(c))) {
                throw new InvalidAnswerException("第 " + q.no() + " 题选项不存在");
            }
            codes.add(c);
        }
        if (cfg != null && cfg.exclusive() != null && codes.size() > 1) {
            for (String ex : cfg.exclusive()) {
                if (codes.contains(ex)) {
                    String label = byCode.containsKey(ex) ? byCode.get(ex).label() : ex;
                    throw new InvalidAnswerException("第 " + q.no() + " 题选了「" + label + "」就不能再选别的");
                }
            }
        }
        if (cfg != null && cfg.maxPick() != null && codes.size() > cfg.maxPick()) {
            throw new InvalidAnswerException("第 " + q.no() + " 题最多选 " + cfg.maxPick() + " 个");
        }
        return codes;
    }

    private static boolean isJobType(String code) {
        try {
            JobType.valueOf(code);
            return true;
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    /** 选中的编码里属于工种的那些（「都没做过」「没有」不是工种）；工种大类（题库 v4）展开成它包含的工种。 */
    private static List<JobType> jobTypes(List<String> codes) {
        List<JobType> out = new ArrayList<>();
        for (String c : codes) {
            JobGroup g = JobGroup.ofCode(c);
            if (g != null) {
                for (JobType t : JobType.values()) {
                    if (g.members().contains(t) && !out.contains(t)) {
                        out.add(t);
                    }
                }
            } else if (isJobType(c) && !out.contains(JobType.valueOf(c))) {
                out.add(JobType.valueOf(c));
            }
        }
        return out;
    }

    private static MatchProfile.Area checkArea(QuestionDef q, Answer a) {
        MatchProfile.Area r = a.area();
        if (blank(r.province()) || blank(r.city()) || blank(r.district())) {
            throw new InvalidAnswerException("第 " + q.no() + " 题请选到省、市、区县");
        }
        if (r.province().trim().length() > 20 || r.city().trim().length() > 20 || r.district().trim().length() > 20) {
            throw new InvalidAnswerException("第 " + q.no() + " 题的省市区名称太长");
        }
        if (r.town() != null && r.town().trim().length() > 30) {
            throw new InvalidAnswerException("镇 / 街道不超过 30 个字");
        }
        return new MatchProfile.Area(r.province().trim(), r.city().trim(), r.district().trim(),
                blank(r.town()) ? null : r.town().trim());
    }

    /**
     * 矩阵题某一行的追问答案：没选「看情况」→ null；配置了固定追问选项 → 必须是其中之一，没给按「说不清」；
     * 没配置固定选项（题库 v2）→ 自由填写，≤ {@link #NOTE_MAX} 字。
     */
    private static String followUp(QuestionDef q, Answer a, OptionDef row, String column) {
        String note = a.notes() == null ? null : a.notes().get(row.code());
        List<FollowUpOption> fixed = q.config() == null ? null : q.config().followUpOptions();
        if (fixed == null || fixed.isEmpty()) {
            if (note != null && note.trim().length() > NOTE_MAX) {
                throw new InvalidAnswerException("补充说明不超过 " + NOTE_MAX + " 个字");
            }
            return "DEPENDS".equals(column) && !blank(note) ? note.trim() : null;
        }
        if (!"DEPENDS".equals(column)) {
            return null;
        }
        if (blank(note)) {
            return fixed.stream().anyMatch(o -> FOLLOW_UP_UNCLEAR.equals(o.code())) ? FOLLOW_UP_UNCLEAR : null;
        }
        if (fixed.stream().noneMatch(o -> o.code().equals(note))) {
            throw new InvalidAnswerException("第 " + q.no() + " 题「" + row.label() + "」的追问选项不存在");
        }
        return note;
    }

    private static MatchProfile.Condition parseCondition(String v) {
        try {
            return MatchProfile.Condition.valueOf(require(v));
        } catch (IllegalArgumentException e) {
            throw new InvalidAnswerException("题库配置有误：工作条件取值「" + v + "」不合法");
        }
    }

    private static boolean blank(String s) {
        return s == null || s.isBlank();
    }

    // ------------------------------------------------------------------ 题库 v1 / v2（旧规则，只在回滚到归档版本时用）

    static LegacyProfile buildLegacy(List<QuestionDef> questions, List<Answer> answers, Integer age,
                                     BigDecimal lng, BigDecimal lat) {
        Map<Integer, Answer> bySeq = new HashMap<>();
        for (Answer a : answers) {
            if (a != null) {
                bySeq.put(a.seq(), a);
            }
        }
        Map<String, OptionDef> chosen = new HashMap<>();
        Map<String, Answer> answerByField = new HashMap<>();
        Integer answeredAge = null;
        Map<ShiftType, LegacyProfile.ShiftTolerance> tolerance = null;
        Map<ShiftType, String> shiftNotes = null;
        List<Integer> missing = new ArrayList<>();
        for (QuestionDef q : questions) {
            Answer a = bySeq.get(q.seq());
            if (a == null || unanswered(q, a)) {
                missing.add(q.seq());
                continue;
            }
            switch (q.type()) {
                case NUMBER -> {
                    checkNumber(q, a);
                    if (F_AGE.equals(q.profileField())) {
                        answeredAge = a.number();
                    }
                }
                case MATRIX -> {
                    Map<ShiftType, LegacyProfile.ShiftTolerance> t = new EnumMap<>(ShiftType.class);
                    Map<ShiftType, String> n = new EnumMap<>(ShiftType.class);
                    for (OptionDef row : q.options()) {
                        String v = a.matrix().get(row.code());
                        if (v == null || !MATRIX_COLUMNS.contains(v)) {
                            throw new InvalidAnswerException("第 " + q.seq() + " 题「" + row.label() + "」还没选");
                        }
                        String note = a.notes() == null ? null : a.notes().get(row.code());
                        if (note != null && note.trim().length() > NOTE_MAX) {
                            throw new InvalidAnswerException("补充说明不超过 " + NOTE_MAX + " 个字");
                        }
                        if ("shift_matrix".equals(q.profileField())) {
                            ShiftType s = parseShift(row.value());
                            t.put(s, LegacyProfile.ShiftTolerance.valueOf(v));
                            if ("DEPENDS".equals(v) && note != null && !note.isBlank()) {
                                n.put(s, note.trim());
                            }
                        }
                    }
                    if ("shift_matrix".equals(q.profileField())) {
                        tolerance = t;
                        shiftNotes = n;
                    }
                }
                default -> {
                    OptionDef opt = q.options().stream().filter(o -> o.code().equals(a.code())).findFirst()
                            .orElseThrow(() -> new InvalidAnswerException("第 " + q.seq() + " 题选项不存在"));
                    if (Boolean.TRUE.equals(opt.needRegion()) && (a.region() == null || a.region().isBlank())) {
                        throw new InvalidAnswerException("请选择想去的城市");
                    }
                    chosen.put(q.profileField(), opt);
                    answerByField.put(q.profileField(), a);
                }
            }
        }
        if (!missing.isEmpty()) {
            throw new InvalidAnswerException("还有 " + missing.size() + " 道题没有回答");
        }

        LegacyProfile.FactoryWillingness factory = value(chosen, "accept_factory")
                .map(LegacyProfile.FactoryWillingness::valueOf).orElse(LegacyProfile.FactoryWillingness.YES);
        String lockedCity = value(chosen, "locked_region").filter("LOCKED"::equals)
                .map(v -> answerByField.get("locked_region").region().trim()).orElse(null);
        JobType jobType = value(chosen, "expect_job_type").filter(v -> !"ANY".equals(v)).map(JobType::valueOf).orElse(null);
        OptionDef salary = chosen.get("expect_salary");
        ShiftType shift = value(chosen, "shift_pref").map(ShiftType::valueOf).orElse(null);
        LegacyProfile.DormRequirement dorm = value(chosen, "dorm_req").map(ProfileBuilder::parseDorm).orElse(null);
        int years = value(chosen, "work_years").map(Integer::parseInt).orElse(0);
        return new LegacyProfile(factory, lockedCity, jobType, salary == null ? null : salary.min(),
                salary == null ? null : salary.max(), shift, dorm, years, age != null ? age : answeredAge, lng, lat,
                tolerance, shiftNotes);
    }

    /** 住宿：v2 选项取值 NEEDED / NOT_NEEDED，分别等同于 v1 的 REQUIRED / NONE。 */
    static LegacyProfile.DormRequirement parseDorm(String v) {
        return switch (v) {
            case "NEEDED" -> LegacyProfile.DormRequirement.REQUIRED;
            case "NOT_NEEDED" -> LegacyProfile.DormRequirement.NONE;
            default -> LegacyProfile.DormRequirement.valueOf(v);
        };
    }

    private static ShiftType parseShift(String v) {
        try {
            return ShiftType.valueOf(require(v));
        } catch (IllegalArgumentException e) {
            throw new InvalidAnswerException("题库配置有误：班次取值「" + v + "」不合法");
        }
    }

    // ------------------------------------------------------------------ 题库保存 / 发布前的校验

    /**
     * 校验整道题的题型与参数（数字范围、矩阵行、多选参数、字段与题型是否对得上）。
     * @return 错误描述；合法返回 null
     */
    public static String checkQuestion(String type, String field, List<OptionDef> options, QuestionConfig config) {
        String t = type == null ? CHOICE : type;
        if (!TYPES.contains(t)) {
            return "未知的题型：" + t;
        }
        if (F_AGE.equals(field) && !NUMBER.equals(t)) {
            return "年龄题必须是数字题";
        }
        if (("shift_matrix".equals(field) || F_WORK_CONDITIONS.equals(field)) && !MATRIX.equals(t)) {
            return "接受度题必须是矩阵题";
        }
        if ((F_JOB_HISTORY.equals(field) || F_JOB_REJECT.equals(field)) && !MULTI.equals(t)) {
            return "工种题必须是多选题";
        }
        if (F_CURRENT_AREA.equals(field) && !AREA.equals(t)) {
            return "现居区域题必须是区域选择题";
        }
        if (Set.of(F_LAST_SALARY, F_SALARY_FLOOR, F_COMMUTE, F_COMMUTE_COND, F_RELOCATE, F_LIVING_PLAN, F_AVAILABLE_TIME, F_HEALTH)
                .contains(field) && !CHOICE.equals(t) && !JUDGE.equals(t)) {
            return "这道题必须是单选题";
        }
        switch (t) {
            case NUMBER -> {
                if (config == null || config.min() == null || config.max() == null) {
                    return "数字题要填最小值和最大值";
                }
                if (config.min() > config.max()) {
                    return "最小值不能大于最大值";
                }
                if (F_AGE.equals(field) && (config.min() < AGE_MIN || config.max() > AGE_MAX)) {
                    return "年龄范围只能在 " + AGE_MIN + "–" + AGE_MAX + " 岁之间";
                }
                if (config.unit() != null && config.unit().length() > 8) {
                    return "单位不超过 8 个字";
                }
                if (config.input() != null && !(INPUT_BIRTH_YM.equals(config.input()) && F_AGE.equals(field))) {
                    return "填法只支持年龄题的 BIRTH_YM（选出生年月）";
                }
            }
            case MATRIX -> {
                if (options == null || options.size() < 2 || options.size() > 8) {
                    return "矩阵题要有 2–8 行";
                }
                if (config != null && config.followUp() != null && config.followUp().length() > 30) {
                    return "追问不超过 30 个字";
                }
                if (!"shift_matrix".equals(field) && !F_WORK_CONDITIONS.equals(field)) {
                    return "矩阵题目前只能用于工作条件接受度（work_conditions）";
                }
                Set<String> values = new HashSet<>();
                for (OptionDef o : options) {
                    if (o.value() == null || !values.add(o.value())) {
                        return "行重复或为空：" + o.label();
                    }
                }
                if (config != null && config.followUpOptions() != null) {
                    if (config.followUpOptions().size() > 6) {
                        return "追问选项最多 6 个";
                    }
                    Set<String> codes = new HashSet<>();
                    for (FollowUpOption o : config.followUpOptions()) {
                        if (blank(o.code()) || blank(o.label()) || !codes.add(o.code())) {
                            return "追问选项的编码重复或缺少文字";
                        }
                    }
                }
            }
            case MULTI -> {
                if (!F_JOB_HISTORY.equals(field) && !F_JOB_REJECT.equals(field)) {
                    return "多选题目前只能用于工种（job_history / job_reject）";
                }
                if (config != null && config.maxPick() != null && (config.maxPick() < 1 || config.maxPick() > 10)) {
                    return "最多可选个数须在 1–10";
                }
                if (config != null && config.dynamic() != null && !DYNAMIC_JOB_TAGS.equals(config.dynamic())) {
                    return "动态选项来源只支持 JOB_TAGS";
                }
                if (config != null && config.exclusive() != null) {
                    for (String ex : config.exclusive()) {
                        if (options == null || options.stream().noneMatch(o -> ex.equals(o.code()))) {
                            return "互斥选项「" + ex + "」不在选项里";
                        }
                    }
                }
            }
            case AREA -> {
                if (!F_CURRENT_AREA.equals(field)) {
                    return "区域选择题目前只能用于现居区域（current_area）";
                }
            }
            default -> {
                // 单选题
            }
        }
        return null;
    }

    /**
     * 校验选项取值能被 {@link #build} 正确解析（否则要到 C 端答题时才报错）。矩阵题的每一行也按选项校验。
     * @return 错误描述；合法返回 null
     */
    public static String checkOption(String field, OptionDef o) {
        String v = o.value();
        try {
            switch (field) {
                case "accept_factory" -> LegacyProfile.FactoryWillingness.valueOf(require(v));
                case "locked_region" -> {
                    if (!"LOCKED".equals(v) && !"ANY".equals(v)) {
                        return "地域锁定题的取值只能是 LOCKED 或 ANY";
                    }
                    if ("LOCKED".equals(v) && !Boolean.TRUE.equals(o.needRegion())) {
                        return "取值为 LOCKED 的选项必须勾选「需要选城市」";
                    }
                }
                case "expect_job_type" -> {
                    if (!"ANY".equals(require(v))) {
                        JobType.valueOf(v);
                    }
                }
                case "shift_pref", "shift_matrix" -> ShiftType.valueOf(require(v));
                case "dorm_req" -> parseDorm(require(v));
                case "work_years" -> {
                    if (Integer.parseInt(require(v)) < 0) {
                        return "工作年限不能为负数";
                    }
                }
                case "expect_salary" -> {
                    if (o.min() != null && o.max() != null && o.min().compareTo(o.max()) > 0) {
                        return "薪资下限不能高于上限";
                    }
                }
                case F_JOB_HISTORY -> {
                    if (!CODE_NONE_DONE.equals(o.code()) && JobGroup.ofCode(o.code()) == null) {
                        JobType.valueOf(require(o.code()));
                    }
                }
                case F_JOB_REJECT -> {
                    if (!CODE_NONE.equals(o.code()) && JobGroup.ofCode(o.code()) == null) {
                        JobType.valueOf(require(o.code()));
                    }
                }
                case F_LAST_SALARY, F_SALARY_FLOOR -> {
                    if (MatchProfile.SALARY_UNKNOWN.equals(require(v))) {
                        return null;
                    }
                    if (o.min() == null || o.max() == null) {
                        return "工资档「" + o.label() + "」要填到手区间的下限和上限";
                    }
                    if (o.min().compareTo(o.max()) > 0) {
                        return "工资档的下限不能高于上限";
                    }
                }
                case F_COMMUTE -> MatchProfile.CommuteAccept.valueOf(require(v));
                case F_COMMUTE_COND -> MatchProfile.CommuteCond.valueOf(require(v));
                case F_RELOCATE -> {
                    if (MatchProfile.RelocateAccept.valueOf(require(v)) == MatchProfile.RelocateAccept.NONE) {
                        return "外派范围的取值不能是 NONE";
                    }
                }
                case F_WORK_CONDITIONS -> MatchProfile.Condition.valueOf(require(v));
                case F_LIVING_PLAN -> MatchProfile.LivingPlan.valueOf(require(v));
                case F_AVAILABLE_TIME -> MatchProfile.AvailableTime.valueOf(require(v));
                case F_HEALTH -> MatchProfile.Health.valueOf(require(v));
                default -> {
                    return null;
                }
            }
        } catch (IllegalArgumentException e) {
            return "选项「" + o.label() + "」的取值「" + v + "」不合法";
        }
        return null;
    }

    private static String require(String v) {
        if (v == null || v.isBlank()) {
            throw new IllegalArgumentException("blank");
        }
        return v;
    }

    private static Optional<String> value(Map<String, OptionDef> chosen, String field) {
        OptionDef o = chosen.get(field);
        return o == null || o.value() == null ? Optional.empty() : Optional.of(o.value());
    }
}
