package com.shitu.matching.quiz;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.shitu.common.exception.BizException;
import com.shitu.common.exception.ErrorCode;
import com.shitu.framework.audit.AuditLogger;
import com.shitu.framework.tenant.TenantContext;
import com.shitu.common.enums.JobStatus;
import com.shitu.common.enums.JobType;
import com.shitu.job.Job;
import com.shitu.job.mapper.JobMapper;
import com.shitu.matching.domain.EngineConfig;
import com.shitu.matching.domain.ProfileBuilder;
import com.shitu.matching.mapper.EngineConfigRowMapper;
import com.shitu.matching.mapper.QuizQuestionMapper;
import com.shitu.matching.mapper.QuizVersionMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 题库（P-12）与引擎参数版本。C 端只读当前生效版本；平台中台：复制生效版本为草稿 → 编辑 → 发布（原生效版本归档），
 * 也可以把归档版本重新发布（回滚）。题库内容只影响答题界面和画像字段映射，不需要发版。
 */
@Service
public class QuizService {

    /** 旧题库（v1 / v2）的画像字段：只在把归档版本重新发布时还会用到。 */
    static final Set<String> LEGACY_FIELDS = Set.of("accept_factory", "locked_region", "expect_job_type",
            "expect_salary", "shift_pref", "dorm_req", "work_years", "age", "shift_matrix");
    /** 题库 v3 最多 7 个大题、16 行小题。 */
    static final int MAX_GROUPS = 7;
    static final int MAX_ROWS = 16;

    /**
     * 一行小题。题库 v3 一个大题可以有几行小题（groupNo 相同），前端按 groupNo 分页、按 seq 排序，
     * 按 config.showIf 决定追问是否出现；提交答案时每行小题一条，用 seq 对应。
     *
     * @param seq     行号（答案的 seq）
     * @param groupNo 大题号 1–7（旧题库 = seq）
     * @param options 单选 / 多选的选项；矩阵题的行；数字题、区域题为空。多选题带 config.dynamic 时，
     *                C 端接口返回的选项已经拼好（在招岗位的工种 + 库里的固定选项），平台中台接口只返回库里的固定选项
     * @param config  题型参数，见 {@link ProfileBuilder.QuestionConfig}；没有参数为 null
     */
    public record QuestionView(int seq, Integer groupNo, String questionType, String stem, String hint, String profileField,
                               String matchRole, List<ProfileBuilder.OptionDef> options,
                               ProfileBuilder.QuestionConfig config) {
        public QuestionView(int seq, String questionType, String stem, String hint, String profileField,
                            String matchRole, List<ProfileBuilder.OptionDef> options) {
            this(seq, null, questionType, stem, hint, profileField, matchRole, options, null);
        }

        public QuestionView(int seq, String questionType, String stem, String hint, String profileField,
                            String matchRole, List<ProfileBuilder.OptionDef> options, ProfileBuilder.QuestionConfig config) {
            this(seq, null, questionType, stem, hint, profileField, matchRole, options, config);
        }

        static QuestionView of(QuizQuestion q) {
            return new QuestionView(q.getSeq(), q.getGroupNo() == null || q.getGroupNo() <= 0 ? q.getSeq() : q.getGroupNo(),
                    q.getQuestionType(), q.getStem(), q.getHint(), q.getProfileField(),
                    q.getMatchRole(), q.getOptions() == null ? List.of() : q.getOptions(), q.getConfig());
        }

        int no() {
            return groupNo == null || groupNo <= 0 ? seq : groupNo;
        }

        QuestionView withOptions(List<ProfileBuilder.OptionDef> opts) {
            return new QuestionView(seq, groupNo, questionType, stem, hint, profileField, matchRole, opts, config);
        }
    }

    public record QuizView(int versionId, String name, String status, LocalDateTime publishedAt, List<QuestionView> questions) {
    }

    public record ActiveEngine(int versionId, EngineConfig config) {
    }

    private final QuizVersionMapper versions;
    private final QuizQuestionMapper questions;
    private final EngineConfigRowMapper engines;
    private final JobMapper jobs;
    private final ObjectMapper json;
    private final AuditLogger audit;
    private final Clock clock;

    public QuizService(QuizVersionMapper versions, QuizQuestionMapper questions, EngineConfigRowMapper engines,
                       JobMapper jobs, ObjectMapper json, AuditLogger audit, Clock clock) {
        this.versions = versions;
        this.questions = questions;
        this.engines = engines;
        this.jobs = jobs;
        this.json = json;
        this.audit = audit;
        this.clock = clock;
    }

    /** 当前生效题库（库里的原样，动态选项没有展开）。 */
    public QuizView active() {
        QuizVersion v = TenantContext.runAsSystem(() -> versions.selectOne(new LambdaQueryWrapper<QuizVersion>()
                .eq(QuizVersion::getStatus, "ACTIVE")));
        BizException.check(v != null, ErrorCode.SYS_INTERNAL, "题库未配置");
        return view(v);
    }

    /**
     * 给求职者答题用的当前生效题库（C-302）：带 {@code config.dynamic = JOB_TAGS} 的多选题，选项 = 平台当前有在招岗位的工种
     * （按工种字典顺序，不含「其他」）+ 库里的固定选项（其他 / 都没做过 / 没有）。只列真实在招的工种，不写平台没有的。
     */
    public QuizView activeForSeeker() {
        QuizView v = active();
        if (v.questions().stream().noneMatch(QuizService::dynamicTags)) {
            return v;
        }
        List<ProfileBuilder.OptionDef> tags = recruitingJobTags().stream()
                .map(t -> ProfileBuilder.OptionDef.of(t.name(), t.label())).toList();
        List<QuestionView> qs = v.questions().stream().map(q -> {
            if (!dynamicTags(q)) {
                return q;
            }
            List<ProfileBuilder.OptionDef> opts = new java.util.ArrayList<>(tags);
            q.options().stream().filter(o -> tags.stream().noneMatch(t -> t.code().equals(o.code()))).forEach(opts::add);
            return q.withOptions(opts);
        }).toList();
        return new QuizView(v.versionId(), v.name(), v.status(), v.publishedAt(), qs);
    }

    private static boolean dynamicTags(QuestionView q) {
        return q.config() != null && ProfileBuilder.DYNAMIC_JOB_TAGS.equals(q.config().dynamic());
    }

    /** 平台当前有在招岗位（招聘中、有名额）的工种，按字典顺序、不含「其他」；一个在招岗位都没有时退回整个工种字典。 */
    List<JobType> recruitingJobTags() {
        List<Job> list = TenantContext.runAsSystem(() -> jobs.selectList(new LambdaQueryWrapper<Job>()
                .select(Job::getJobId, Job::getJobType, Job::getJobTags)
                .eq(Job::getJobStatus, JobStatus.RECRUITING).gt(Job::getQuotaRemaining, 0)));
        Set<JobType> seen = java.util.EnumSet.noneOf(JobType.class);
        list.forEach(j -> seen.addAll(j.tags()));
        seen.remove(JobType.OTHER);
        if (seen.isEmpty()) {
            seen.addAll(java.util.EnumSet.complementOf(java.util.EnumSet.of(JobType.OTHER)));
        }
        return List.copyOf(seen);
    }

    public List<QuizQuestion> questionsOf(int versionId) {
        return TenantContext.runAsSystem(() -> questions.selectList(new LambdaQueryWrapper<QuizQuestion>()
                .eq(QuizQuestion::getVersionId, versionId).orderByAsc(QuizQuestion::getSeq)));
    }

    public ActiveEngine activeEngine() {
        EngineConfigRow r = TenantContext.runAsSystem(() -> engines.selectOne(new LambdaQueryWrapper<EngineConfigRow>()
                .eq(EngineConfigRow::getStatus, "ACTIVE")));
        BizException.check(r != null, ErrorCode.SYS_INTERNAL, "匹配引擎参数未配置");
        return new ActiveEngine(r.getVersionId(), parse(r.getConfig()));
    }

    public EngineConfig engine(int versionId) {
        EngineConfigRow r = TenantContext.runAsSystem(() -> engines.selectById(versionId));
        BizException.check(r != null, ErrorCode.SYS_NOT_FOUND);
        return parse(r.getConfig());
    }

    private EngineConfig parse(String config) {
        try {
            return json.readValue(config, EngineConfig.class);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("engine_config 解析失败", e);
        }
    }

    // ------------------------------------------------------------------ 平台中台 P-12

    public List<QuizView> list() {
        return versions.selectList(new LambdaQueryWrapper<QuizVersion>().orderByDesc(QuizVersion::getVersionId))
                .stream().map(this::view).toList();
    }

    public QuizView get(int versionId) {
        QuizVersion v = versions.selectById(versionId);
        BizException.check(v != null, ErrorCode.SYS_NOT_FOUND);
        return view(v);
    }

    /** 以当前生效版本为底复制出一个草稿（已有草稿时直接返回该草稿）。 */
    @Transactional
    public QuizView createDraft(String name) {
        QuizVersion draft = versions.selectOne(new LambdaQueryWrapper<QuizVersion>().eq(QuizVersion::getStatus, "DRAFT"));
        if (draft != null) {
            return view(draft);
        }
        QuizView base = active();
        QuizVersion max = versions.selectOne(new LambdaQueryWrapper<QuizVersion>().orderByDesc(QuizVersion::getVersionId).last("LIMIT 1"));
        QuizVersion v = new QuizVersion();
        v.setVersionId(max.getVersionId() + 1);
        v.setName(name == null || name.isBlank() ? "v" + v.getVersionId() + " 草稿" : name.trim());
        v.setStatus("DRAFT");
        v.setCreatedAt(LocalDateTime.now(clock));
        versions.insert(v);
        for (QuestionView q : base.questions()) {
            insertQuestion(v.getVersionId(), q);
        }
        audit.log("QUIZ_DRAFT_CREATE", "QUIZ_VERSION", String.valueOf(v.getVersionId()), Map.of("base", base.versionId()));
        return view(v);
    }

    /** 整体替换草稿的题目（题库 v3：≤ 7 个大题；旧结构：≤ 7 题且硬过滤题前置）。 */
    @Transactional
    public QuizView saveDraft(int versionId, String name, List<QuestionView> qs) {
        QuizVersion v = versions.selectById(versionId);
        BizException.check(v != null, ErrorCode.SYS_NOT_FOUND);
        BizException.check("DRAFT".equals(v.getStatus()), ErrorCode.SYS_BAD_REQUEST, "只能编辑草稿版本");
        validate(qs);
        if (name != null && !name.isBlank()) {
            v.setName(name.trim());
            versions.updateById(v);
        }
        questions.delete(new LambdaQueryWrapper<QuizQuestion>().eq(QuizQuestion::getVersionId, versionId));
        int seq = 1;
        for (QuestionView q : qs) {
            insertQuestion(versionId, new QuestionView(seq, q.groupNo() == null || q.groupNo() <= 0 ? seq : q.groupNo(),
                    q.questionType(), q.stem(), q.hint(), q.profileField(), q.matchRole(), q.options(), q.config()));
            seq++;
        }
        audit.log("QUIZ_DRAFT_SAVE", "QUIZ_VERSION", String.valueOf(versionId), null);
        return get(versionId);
    }

    /** 删除草稿（建错了、不想要了）：只能删草稿，生效和归档版本都要留着给匹配快照回放。 */
    @Transactional
    public void deleteDraft(int versionId) {
        QuizVersion v = versions.selectById(versionId);
        BizException.check(v != null, ErrorCode.SYS_NOT_FOUND);
        BizException.check("DRAFT".equals(v.getStatus()), ErrorCode.SYS_BAD_REQUEST, "只能删除草稿版本");
        questions.delete(new LambdaQueryWrapper<QuizQuestion>().eq(QuizQuestion::getVersionId, versionId));
        versions.deleteById(versionId);
        audit.log("QUIZ_DRAFT_DELETE", "QUIZ_VERSION", String.valueOf(versionId), Map.of("name", v.getName()));
    }

    /** 发布草稿或回滚到归档版本：原生效版本归档。 */
    @Transactional
    public QuizView publish(int versionId, String operatorId) {
        QuizVersion v = versions.selectById(versionId);
        BizException.check(v != null, ErrorCode.SYS_NOT_FOUND);
        BizException.check(!"ACTIVE".equals(v.getStatus()), ErrorCode.SYS_BAD_REQUEST, "该版本已是生效版本");
        validate(questionsOf(versionId).stream().map(QuestionView::of).toList());
        versions.update(null, new LambdaUpdateWrapper<QuizVersion>()
                .eq(QuizVersion::getStatus, "ACTIVE").set(QuizVersion::getStatus, "ARCHIVED"));
        versions.update(null, new LambdaUpdateWrapper<QuizVersion>()
                .eq(QuizVersion::getVersionId, versionId)
                .set(QuizVersion::getStatus, "ACTIVE")
                .set(QuizVersion::getPublishedBy, operatorId)
                .set(QuizVersion::getPublishedAt, LocalDateTime.now(clock)));
        audit.log("QUIZ_PUBLISH", "QUIZ_VERSION", String.valueOf(versionId), Map.of("from", v.getStatus()));
        return get(versionId);
    }

    static void validate(List<QuestionView> qs) {
        BizException.check(qs != null && !qs.isEmpty(), ErrorCode.SYS_BAD_REQUEST, "至少一道题");
        // 含 job_history 的是题库 v3 结构（D-65）；否则按旧结构（v1 / v2）校验，保证归档版本还能重新发布
        boolean v3 = qs.stream().anyMatch(q -> ProfileBuilder.F_JOB_HISTORY.equals(q.profileField()));
        Set<String> known = v3 ? ProfileBuilder.V3_FIELDS : LEGACY_FIELDS;
        if (v3) {
            BizException.check(qs.size() <= MAX_ROWS, ErrorCode.SYS_BAD_REQUEST, "小题最多 " + MAX_ROWS + " 行");
            BizException.check(qs.stream().map(QuestionView::no).distinct().count() <= MAX_GROUPS, ErrorCode.SYS_BAD_REQUEST,
                    "大题为 1–" + MAX_GROUPS + " 道");
        } else {
            BizException.check(qs.size() <= 7, ErrorCode.SYS_BAD_REQUEST, "题目为 1–7 道");
        }
        Set<String> fields = new HashSet<>();
        boolean softSeen = false;
        int lastGroup = 0;
        for (QuestionView q : qs) {
            BizException.check(q.stem() != null && !q.stem().isBlank() && q.stem().length() <= 100,
                    ErrorCode.SYS_BAD_REQUEST, "题干不能为空且不超过 100 字");
            BizException.check(known.contains(q.profileField()), ErrorCode.SYS_BAD_REQUEST,
                    "未知的画像字段：" + q.profileField());
            BizException.check(fields.add(q.profileField()), ErrorCode.SYS_BAD_REQUEST, "画像字段重复：" + q.profileField());
            String typeErr = ProfileBuilder.checkQuestion(q.questionType(), q.profileField(), q.options(), q.config());
            BizException.check(typeErr == null, ErrorCode.SYS_BAD_REQUEST, "第 " + q.no() + " 题：" + typeErr);
            boolean hard = "HARD_FILTER".equals(q.matchRole());
            BizException.check(hard || "SOFT_WEIGHT".equals(q.matchRole()), ErrorCode.SYS_BAD_REQUEST, "题目作用不正确");
            if (v3) {
                BizException.check(q.no() >= lastGroup, ErrorCode.SYS_BAD_REQUEST, "同一大题的小题要排在一起，大题号从小到大");
                lastGroup = q.no();
                ProfileBuilder.ShowIf showIf = q.config() == null ? null : q.config().showIf();
                BizException.check(showIf == null || (showIf.field() != null && !showIf.field().equals(q.profileField())
                                && fields.contains(showIf.field())), ErrorCode.SYS_BAD_REQUEST,
                        "第 " + q.no() + " 题：追问依赖的题目必须排在它前面");
                checkWording(q);
                // D-65：年龄只收 18–60
                BizException.check(!ProfileBuilder.F_AGE.equals(q.profileField()) || q.config() == null || q.config().min() == null
                                || q.config().max() == null || (q.config().min() >= 18 && q.config().max() <= 60),
                        ErrorCode.SYS_BAD_REQUEST, "第 " + q.no() + " 题：年龄范围只能在 18–60 岁之间");
            } else {
                BizException.check(!(hard && softSeen), ErrorCode.SYS_BAD_REQUEST, "硬过滤题必须排在前面");
                softSeen |= !hard;
            }
            String type = q.questionType();
            if (ProfileBuilder.NUMBER.equals(type) || ProfileBuilder.AREA.equals(type)) {
                continue;
            }
            // 动态选项的多选题库里只存固定选项（其他 / 都没做过 / 没有），1 个也可以
            int minOptions = ProfileBuilder.MULTI.equals(type) && q.config() != null && q.config().dynamic() != null ? 1 : 2;
            BizException.check(q.options() != null && q.options().size() >= minOptions && q.options().size() <= 8,
                    ErrorCode.SYS_BAD_REQUEST, "每题 " + minOptions + "–8 个选项");
            Set<String> codes = new HashSet<>();
            q.options().forEach(o -> BizException.check(o.code() != null && codes.add(o.code()) && o.label() != null,
                    ErrorCode.SYS_BAD_REQUEST, "选项编码重复或缺少文字"));
            Set<String> labels = new HashSet<>();
            for (ProfileBuilder.OptionDef o : q.options()) {
                BizException.check(labels.add(o.label().trim()), ErrorCode.SYS_BAD_REQUEST, "选项文字重复：" + o.label());
                String err = ProfileBuilder.checkOption(q.profileField(), o);
                BizException.check(err == null, ErrorCode.SYS_BAD_REQUEST, "第 " + q.no() + " 题：" + err);
            }
        }
        if (v3) {
            for (String f : ProfileBuilder.V3_REQUIRED) {
                BizException.check(fields.contains(f), ErrorCode.SYS_BAD_REQUEST, "缺少必须的题目：" + f);
            }
        } else {
            BizException.check(fields.contains("accept_factory") && fields.contains("locked_region"),
                    ErrorCode.SYS_BAD_REQUEST, "必须包含「进厂意愿」与「地域锁定」两道硬过滤题");
        }
    }

    /** 题库 v3：题干、提示、选项、追问里不得出现禁用词（原文第一部分第 5 节）。 */
    private static void checkWording(QuestionView q) {
        StringBuilder text = new StringBuilder(q.stem());
        if (q.hint() != null) {
            text.append(' ').append(q.hint());
        }
        if (q.options() != null) {
            q.options().forEach(o -> text.append(' ').append(o.label()).append(' ').append(o.sub() == null ? "" : o.sub()));
        }
        if (q.config() != null) {
            text.append(' ').append(q.config().followUp() == null ? "" : q.config().followUp());
            if (q.config().followUpOptions() != null) {
                q.config().followUpOptions().forEach(o -> text.append(' ').append(o.label()));
            }
        }
        for (String w : com.shitu.matching.domain.ReasonText.BANNED) {
            BizException.check(text.indexOf(w) < 0, ErrorCode.SYS_BAD_REQUEST,
                    "第 " + q.no() + " 题：题干或选项里不能出现「" + w + "」");
        }
    }

    private void insertQuestion(int versionId, QuestionView q) {
        QuizQuestion e = new QuizQuestion();
        e.setVersionId(versionId);
        e.setSeq(q.seq());
        e.setGroupNo(q.no());
        e.setQuestionType(q.questionType() == null ? "CHOICE" : q.questionType());
        e.setStem(q.stem().trim());
        e.setHint(q.hint());
        e.setProfileField(q.profileField());
        e.setMatchRole(q.matchRole());
        boolean noOptions = ProfileBuilder.NUMBER.equals(e.getQuestionType()) || ProfileBuilder.AREA.equals(e.getQuestionType());
        e.setOptions(noOptions || q.options() == null ? List.of() : q.options());
        e.setConfig(q.config());
        questions.insert(e);
    }

    private QuizView view(QuizVersion v) {
        return new QuizView(v.getVersionId(), v.getName(), v.getStatus(), v.getPublishedAt(),
                questionsOf(v.getVersionId()).stream().map(QuestionView::of).toList());
    }
}
