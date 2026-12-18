package com.shitu.matching.session;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.shitu.common.enums.CompanyStatus;
import com.shitu.common.enums.JobStatus;
import com.shitu.common.enums.MatchScope;
import com.shitu.common.exception.BizException;
import com.shitu.common.exception.ErrorCode;
import com.shitu.framework.id.BizIdGenerator;
import com.shitu.framework.tenant.TenantContext;
import com.shitu.job.Job;
import com.shitu.job.mapper.JobMapper;
import com.shitu.matching.domain.EngineConfig;
import com.shitu.matching.domain.JobCandidate;
import com.shitu.matching.domain.MatchProfile;
import com.shitu.matching.domain.MatchScorer;
import com.shitu.matching.domain.NoMatchDiagnosis;
import com.shitu.matching.domain.ProfileBuilder;
import com.shitu.matching.domain.ReasonText;
import com.shitu.common.Constants;
import com.shitu.common.enums.SalaryPart;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import com.shitu.matching.mapper.MatchResultMapper;
import com.shitu.matching.mapper.MatchSessionMapper;
import com.shitu.matching.quiz.QuizQuestion;
import com.shitu.matching.quiz.QuizService;
import com.shitu.tenant.company.Company;
import com.shitu.tenant.mapper.CompanyMapper;
import com.shitu.tenant.mapper.ProjectMapper;
import com.shitu.tenant.project.Project;
import com.shitu.framework.param.SysParams;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * AI 问薪（C-301~C-306）：答案 → 画像 → 范围内候选岗位 → 打分排序 → 落快照。
 * 「能不能开始匹配」「匹配次数」由生命周期模块判断与记录，这里只负责匹配本身。
 * <p>岗位只出现在匹配结果中（R-01）：岗位详情与报名都要求岗位在用户<b>最近一次</b>匹配的展示结果里。
 */
@Service
public class MatchService {

    private static final Set<CompanyStatus> MATCHABLE = EnumSet.of(CompanyStatus.NORMAL, CompanyStatus.THROTTLED);

    /**
     * 岗位事实标签（D-65 结构化标签，只描述事实、不带金额）：结果卡片与预览卡片共用。取值都是字典里的枚举编码。
     *
     * @param shiftType        班次（ShiftType）
     * @param standType        站坐（StandType）
     * @param physicalLevel    体力强度（PhysicalLevel）
     * @param overtimeReq      加班要求（OvertimeReq）
     * @param dormType         住宿条件（DormType）
     * @param mealType         餐饮条件（MealType）
     * @param payFrequency     发薪方式（PayFrequency）
     * @param newbieFriendly   是否新手友好
     * @param trainingProvided 是否提供培训
     */
    public record JobFacts(String shiftType, String standType, String physicalLevel, String overtimeReq, String dormType,
                           String mealType, String payFrequency, Boolean newbieFriendly, Boolean trainingProvided) {
        public static JobFacts of(Job j) {
            return new JobFacts(name(j.getShiftType()), name(j.getStandType()), name(j.getPhysicalLevel()),
                    name(j.getOvertimeReq()), name(j.getDormType()), name(j.getMealType()), name(j.getPayFrequency()),
                    j.getNewbieFriendly(), j.getTrainingProvided());
        }

        private static String name(Enum<?> e) {
            return e == null ? null : e.name();
        }
    }

    /**
     * 结果卡片（C-304）：不含平台权重（R-14）。<b>求职者接口不返回数字匹配分</b>，只给三档匹配度（D-65）。
     *
     * @param matchLevel   HIGH 匹配度较高 / MEDIUM 匹配度中等 / LOW 匹配度一般
     * @param facts        岗位事实标签
     * @param reason       为什么推荐（一句话）
     * @param risks        风险提示（至少一句）
     * @param defaultNotes 这条结果涉及的默认策略说明（可能为空数组）
     */
    public record ResultCard(int rank, String jobId, String title, String companyName, String city, String district,
                             String address, String matchLevel, BigDecimal salaryMin, BigDecimal salaryMax,
                             JobFacts facts, boolean dormProvided, Integer dormRoomSize, Boolean dormAircon,
                             boolean mealProvided, int quotaRemaining, String reason, List<String> risks,
                             List<String> defaultNotes) {
    }

    /**
     * @param matched      有没有达到展示线的岗位；false 时 results 为空（不展示虚假推荐）
     * @param dismissed    这次结果里被本人点了「不合适」的岗位数（D-72；这些岗位不在 results 里）
     * @param defaultNotes 本次匹配用到的默认策略说明（整次匹配级别，结果为空时也可能有；结果页统一展示一次即可）
     * @param relaxField   没匹配到时：先放宽哪道题最有用（画像字段名，如 commute / salary_floor）；说不出来或匹配到了为 null（D-79）
     */
    public record MatchOutcome(String sessionId, MatchScope scope, boolean matched, List<ResultCard> results,
                               int engineVersion, int quizVersion, List<String> defaultNotes, int dismissed,
                               String relaxField) {
    }

    /**
     * 游客预览卡片（D-62 先答题后登录）：只给看得懂「有没有合适的活」的信息，
     * 不含岗位编号、公司名称、地址、联系方式——想看完整岗位或报名必须登录（R-01 仍然成立：报名只认登录后的匹配结果）。
     *
     * @param matchLevel  HIGH / MEDIUM / LOW
     * @param companyHint 打码后的公司提示，如「昆山一家劳务公司」
     */
    public record PreviewCard(int rank, String title, BigDecimal salaryMin, BigDecimal salaryMax, String city,
                              String district, String matchLevel, JobFacts facts, boolean mealProvided,
                              boolean dormProvided, String reason, List<String> risks, List<String> defaultNotes,
                              String companyHint) {
    }

    /**
     * @param privateScope 按渠道码所属公司的岗位预览（否则全平台）
     * @param defaultNotes 本次匹配用到的默认策略说明
     * @param relaxField   没匹配到时：先放宽哪道题最有用；说不出来或匹配到了为 null
     */
    public record PreviewOutcome(boolean matched, boolean privateScope, List<PreviewCard> results, int quizVersion,
                                 List<String> defaultNotes, String relaxField) {
    }

    private final QuizService quiz;
    private final MatchSessionMapper sessions;
    private final MatchResultMapper results;
    private final JobMapper jobs;
    private final ProjectMapper projects;
    private final CompanyMapper companies;
    private final BizIdGenerator ids;
    private final ObjectMapper json;
    private final Clock clock;
    private final JdbcTemplate jdbc;
    private final SysParams params;

    /** D-72 「不合适」的原因 */
    public static final Set<String> FEEDBACK_REASONS = Set.of("SALARY_LOW", "TOO_FAR", "JOB_TYPE", "SHIFT", "PHYSICAL", "DORM", "ARRIVAL", "OTHER");

    public MatchService(QuizService quiz, MatchSessionMapper sessions, MatchResultMapper results, JobMapper jobs,
                        ProjectMapper projects, CompanyMapper companies, BizIdGenerator ids, ObjectMapper json, Clock clock,
                        JdbcTemplate jdbc, SysParams params) {
        this.jdbc = jdbc;
        this.params = params;
        this.quiz = quiz;
        this.sessions = sessions;
        this.results = results;
        this.jobs = jobs;
        this.projects = projects;
        this.companies = companies;
        this.ids = ids;
        this.json = json;
        this.clock = clock;
    }

    /**
     * @param scope          OWN_COMPANY（私域，仅本公司岗位）或 ALL_PLATFORM（公域）
     * @param scopeCompanyId 私域时为当前归属公司
     * @param age            已实名的年龄，未实名为 null
     */
    @Transactional
    public MatchOutcome match(String userId, MatchScope scope, String scopeCompanyId, List<ProfileBuilder.Answer> answers,
                              Integer age, BigDecimal lng, BigDecimal lat) {
        BizException.check(scope == MatchScope.OWN_COMPANY || scope == MatchScope.ALL_PLATFORM, ErrorCode.LC_MATCH_LOCKED);
        return TenantContext.runAsSystem(() -> {
            QuizService.QuizView q = quiz.active();
            QuizService.ActiveEngine engine = quiz.activeEngine();
            List<ProfileBuilder.QuestionDef> defs = quiz.questionsOf(q.versionId()).stream().map(QuizQuestion::toDef).toList();
            MatchProfile profile;
            try {
                profile = ProfileBuilder.build(defs, answers, age, lng, lat);
            } catch (ProfileBuilder.InvalidAnswerException e) {
                throw new BizException(ErrorCode.SYS_BAD_REQUEST, e.getMessage());
            }
            Candidates c = candidates(scope == MatchScope.OWN_COMPANY ? scopeCompanyId : null);
            // D-72：本人近期说过「不合适」的岗位不再推
            Set<String> skip = recentlyDismissed(userId);
            List<JobCandidate> pool = skip.isEmpty() ? c.list() : c.list().stream().filter(j -> !skip.contains(j.jobId())).toList();
            MatchScorer.Feedback fb = feedbackOf(userId);
            MatchScorer.Outcome outcome = MatchScorer.match(profile, pool, engine.config(), scope == MatchScope.ALL_PLATFORM, fb);
            // D-79：没匹配到时记下原因（供平台看是缺岗位还是规则太严），并告诉求职者先放宽哪一条最有用
            NoMatchDiagnosis diagnosis = outcome.anyDisplayed() ? null
                    : NoMatchDiagnosis.of(profile, pool, engine.config(), scope == MatchScope.ALL_PLATFORM, fb, outcome);

            LocalDateTime now = LocalDateTime.now(clock);
            MatchSession s = new MatchSession();
            s.setSessionId(ids.dated("MS", 5));
            s.setUserId(userId);
            s.setQuizVersionId(q.versionId());
            s.setEngineVersionId(engine.versionId());
            s.setScope(scope.name());
            s.setScopeCompanyId(scope == MatchScope.OWN_COMPANY ? scopeCompanyId : null);
            s.setAnswers(write(answers));
            s.setProfile(write(profile));
            s.setProfileVersion(profile.legacy() == null ? MatchProfile.VERSION : null);
            s.setDefaultFlags(write(profile.defaultFlags()));
            s.setConsistencyChecks(write(com.shitu.matching.domain.Consistency.checks(profile)));
            s.setDiagnosis(diagnosis == null ? null : write(diagnosis));
            s.setStatus(outcome.anyDisplayed() ? "MATCHED" : "NO_MATCH");
            s.setStartedAt(now);
            s.setFinishedAt(now);
            sessions.insert(s);
            int rank = 1;
            for (MatchScorer.Scored r : outcome.results()) {
                MatchResult mr = new MatchResult();
                mr.setSessionId(s.getSessionId());
                mr.setRankNo(rank++);
                mr.setJobId(r.job().jobId());
                mr.setMatchScore(r.matchScore());
                mr.setMatchLevel(r.level().name());
                mr.setJobWeight(r.job().jobWeight());
                mr.setSortScore(r.sortScore());
                mr.setFactorScores(write(r.factors()));
                mr.setReasonText(r.reason());
                mr.setRisks(write(r.risks()));
                mr.setDefaultNotes(write(r.defaultNotes()));
                mr.setDisplayed(r.displayed());
                results.insert(mr);
            }
            return new MatchOutcome(s.getSessionId(), scope, outcome.anyDisplayed(),
                    cards(outcome.displayed(), c), engine.versionId(), q.versionId(), outcome.defaultNotes(), 0,
                    diagnosis == null ? null : diagnosis.relaxField());
        });
    }

    /**
     * 游客预览（D-62）：用当前题库与引擎参数打分，但<b>不落任何数据</b>（不建会话、不记匹配次数、不进漏斗），
     * 只返回打码后的前几张卡片。登录后由前端用同一份答案调用 {@link #match} 得到正式结果。
     *
     * @param companyId 渠道码所属公司（私域预览）；null = 全平台
     */
    public PreviewOutcome preview(String companyId, List<ProfileBuilder.Answer> answers, BigDecimal lng, BigDecimal lat) {
        return TenantContext.runAsSystem(() -> {
            QuizService.QuizView q = quiz.active();
            QuizService.ActiveEngine engine = quiz.activeEngine();
            List<ProfileBuilder.QuestionDef> defs = quiz.questionsOf(q.versionId()).stream().map(QuizQuestion::toDef).toList();
            MatchProfile profile;
            try {
                profile = ProfileBuilder.build(defs, answers, null, lng, lat);
            } catch (ProfileBuilder.InvalidAnswerException e) {
                throw new BizException(ErrorCode.SYS_BAD_REQUEST, e.getMessage());
            }
            Candidates c = candidates(companyId);
            MatchScorer.Outcome outcome = MatchScorer.match(profile, c.list(), engine.config(), companyId == null);
            List<PreviewCard> out = new java.util.ArrayList<>();
            int rank = 1;
            for (MatchScorer.Scored s : outcome.displayed()) {
                Job j = c.jobs().get(s.job().jobId());
                Project p = c.projects().get(j.getProjectId());
                String city = p == null ? null : p.getCity();
                out.add(new PreviewCard(rank++, j.getTitle(), j.getSalaryMin(), j.getSalaryMax(), city,
                        p == null ? null : p.getDistrict(), s.level().name(), JobFacts.of(j),
                        Boolean.TRUE.equals(j.getMealProvided()), Boolean.TRUE.equals(j.getDormProvided()), s.reason(),
                        s.risks(), s.defaultNotes(), companyHint(city)));
            }
            String relaxField = outcome.anyDisplayed() ? null : NoMatchDiagnosis.of(profile, c.list(), engine.config(),
                    companyId == null, MatchScorer.Feedback.NONE, outcome).relaxField();
            return new PreviewOutcome(outcome.anyDisplayed(), companyId != null, out, q.versionId(), outcome.defaultNotes(),
                    relaxField);
        });
    }

    /** 「昆山一家劳务公司」：只说城市，不说是哪家。 */
    static String companyHint(String city) {
        if (city == null || city.isBlank()) {
            return "一家劳务公司";
        }
        String c = city.trim();
        if (c.length() > 2 && c.endsWith("市")) {
            c = c.substring(0, c.length() - 1);
        }
        return c + "一家劳务公司";
    }

    /** 最近一次匹配（结果页刷新、返回时恢复）。 */
    public Optional<MatchOutcome> latest(String userId) {
        return TenantContext.runAsSystem(() -> {
            MatchSession s = latestSession(userId);
            if (s == null) {
                return Optional.<MatchOutcome>empty();
            }
            Set<String> gone = dismissedIn(s.getSessionId());
            List<MatchResult> rs = displayedResults(s.getSessionId()).stream().filter(r -> !gone.contains(r.getJobId())).toList();
            List<String> jobIds = rs.stream().map(MatchResult::getJobId).toList();
            Map<String, Job> byId = jobIds.isEmpty() ? Map.of()
                    : jobs.selectBatchIds(jobIds).stream().collect(Collectors.toMap(Job::getJobId, Function.identity()));
            Map<String, Project> pr = projectsOf(byId.values());
            Map<String, String> cn = companyNames(byId.values().stream().map(Job::getCompanyId).collect(Collectors.toSet()));
            List<ResultCard> cards = rs.stream().filter(r -> byId.containsKey(r.getJobId()))
                    .map(r -> card(r.getRankNo(), byId.get(r.getJobId()), pr, cn, levelOf(r), r.getReasonText(),
                            risksOf(r), strings(r.getDefaultNotes())))
                    .toList();
            return Optional.of(new MatchOutcome(s.getSessionId(), MatchScope.valueOf(s.getScope()),
                    "MATCHED".equals(s.getStatus()), cards, s.getEngineVersionId(), s.getQuizVersionId(),
                    outcomeNotes(s, cards), gone.size(), relaxFieldOf(s)));
        });
    }

    /**
     * 岗位是否在用户最近一次匹配的展示结果里（R-01：详情与报名的唯一入口）。
     *
     * @return 匹配会话 ID
     */
    public Optional<String> latestSessionContaining(String userId, String jobId) {
        return TenantContext.runAsSystem(() -> {
            MatchSession s = latestSession(userId);
            if (s == null) {
                return Optional.<String>empty();
            }
            boolean in = displayedResults(s.getSessionId()).stream().anyMatch(r -> r.getJobId().equals(jobId))
                    && !dismissedIn(s.getSessionId()).contains(jobId);
            return in ? Optional.of(s.getSessionId()) : Optional.<String>empty();
        });
    }

    /**
     * 「这个不合适」（D-72）：只能对最近一次匹配结果里展示的岗位说。记下原因后这次结果里不再显示它，
     * 之后 matching.feedback_exclude_days 天内重新匹配也不再推它。重复点同一个岗位不报错。
     */
    @Transactional
    public void dismiss(String userId, String jobId, String reason) {
        BizException.check(reason != null && FEEDBACK_REASONS.contains(reason), ErrorCode.SYS_BAD_REQUEST, "请选一个原因");
        TenantContext.runAsSystem(() -> {
            MatchSession s = latestSession(userId);
            BizException.check(s != null && displayedResults(s.getSessionId()).stream().anyMatch(r -> r.getJobId().equals(jobId)),
                    ErrorCode.SYS_NOT_FOUND, "这个岗位不在你最近一次的匹配结果里");
            Job j = jobs.selectById(jobId);
            jdbc.update("INSERT IGNORE INTO match_feedback (user_id, session_id, job_id, company_id, reason) VALUES (?, ?, ?, ?, ?)",
                    userId, s.getSessionId(), jobId, j == null ? "" : j.getCompanyId(), reason);
            return null;
        });
    }

    /**
     * 本人近期的「不合适」反馈，给打分用（D-73）：「不想干这个活」按那个岗位的工种累计次数，
     * 「太远」「工资低」只看有没有说过。岗位已经删掉的反馈查不到工种，就不计入。
     */
    private MatchScorer.Feedback feedbackOf(String userId) {
        int days = params.getInt("matching.feedback_memory_days", 90);
        if (days <= 0) {
            return MatchScorer.Feedback.NONE;
        }
        List<Map<String, Object>> rows = jdbc.queryForList("SELECT job_id, reason FROM match_feedback WHERE user_id = ? AND created_at >= ?",
                userId, LocalDateTime.now(clock).minusDays(days));
        if (rows.isEmpty()) {
            return MatchScorer.Feedback.NONE;
        }
        boolean tooFar = false;
        boolean salaryLow = false;
        List<String> disliked = new java.util.ArrayList<>();
        for (Map<String, Object> r : rows) {
            String reason = String.valueOf(r.get("reason"));
            tooFar |= "TOO_FAR".equals(reason);
            salaryLow |= "SALARY_LOW".equals(reason);
            if ("JOB_TYPE".equals(reason)) {
                disliked.add(String.valueOf(r.get("job_id")));
            }
        }
        Map<com.shitu.common.enums.JobType, Integer> counts = new HashMap<>();
        if (!disliked.isEmpty()) {
            Map<String, Job> byId = jobs.selectBatchIds(new java.util.HashSet<>(disliked)).stream()
                    .collect(Collectors.toMap(Job::getJobId, Function.identity()));
            for (String id : disliked) {
                Job j = byId.get(id);
                if (j != null) {
                    j.tags().forEach(t -> counts.merge(t, 1, Integer::sum));
                }
            }
        }
        return new MatchScorer.Feedback(counts, tooFar, salaryLow);
    }

    private Set<String> dismissedIn(String sessionId) {
        return new java.util.HashSet<>(jdbc.queryForList("SELECT job_id FROM match_feedback WHERE session_id = ?", String.class, sessionId));
    }

    private Set<String> recentlyDismissed(String userId) {
        int days = params.getInt("matching.feedback_exclude_days", 30);
        if (days <= 0) {
            return Set.of();
        }
        return new java.util.HashSet<>(jdbc.queryForList("SELECT DISTINCT job_id FROM match_feedback WHERE user_id = ? AND created_at >= ?",
                String.class, userId, LocalDateTime.now(clock).minusDays(days)));
    }

    /** 会话快照（回放 / 解释）：答案、画像、所用版本、各岗位因子得分。 */
    public record Snapshot(MatchSession session, List<MatchResult> results) {
    }

    public Snapshot snapshot(String sessionId) {
        return TenantContext.runAsSystem(() -> {
            MatchSession s = sessions.selectById(sessionId);
            BizException.check(s != null, ErrorCode.SYS_NOT_FOUND);
            return new Snapshot(s, results.selectList(new LambdaQueryWrapper<MatchResult>()
                    .eq(MatchResult::getSessionId, sessionId).orderByAsc(MatchResult::getRankNo)));
        });
    }

    /** 答题里问「最低工资要求」的题对应的画像字段（v3 salary_floor，旧题库 expect_salary） */
    private static final Set<String> FLOOR_FIELDS = Set.of("salary_floor", "expect_salary");
    public static final String HIDDEN = "已隐藏";

    /**
     * 给平台中台看的快照：求职者的工资底线只用于匹配，任何后台都不显示金额（D-65）。
     * 在服务端就把答案里那一题、画像里的底线金额盖掉，不靠页面去藏。解析不了时整段不给，宁可少给也不漏。
     */
    public Snapshot snapshotForOps(String sessionId) {
        Snapshot raw = snapshot(sessionId);
        MatchSession s = raw.session();
        Set<Integer> floorSeqs = TenantContext.runAsSystem(() -> quiz.questionsOf(s.getQuizVersionId()).stream()
                .filter(q -> q.getProfileField() != null && FLOOR_FIELDS.contains(q.getProfileField()))
                .map(QuizQuestion::getSeq).collect(Collectors.toSet()));
        s.setAnswers(redactAnswers(s.getAnswers(), floorSeqs));
        s.setProfile(redactProfile(s.getProfile()));
        return raw;
    }

    private String redactAnswers(String rawJson, Set<Integer> floorSeqs) {
        if (rawJson == null) {
            return null;
        }
        try {
            com.fasterxml.jackson.databind.JsonNode root = json.readTree(rawJson);
            if (!root.isArray()) {
                return null;
            }
            com.fasterxml.jackson.databind.node.ArrayNode out = json.createArrayNode();
            for (com.fasterxml.jackson.databind.JsonNode a : root) {
                if (a.has("seq") && floorSeqs.contains(a.get("seq").asInt())) {
                    out.add(json.createObjectNode().put("seq", a.get("seq").asInt()).put("code", HIDDEN));
                } else {
                    out.add(a);
                }
            }
            return json.writeValueAsString(out);
        } catch (JsonProcessingException e) {
            return null;
        }
    }

    private String redactProfile(String rawJson) {
        if (rawJson == null) {
            return null;
        }
        try {
            com.fasterxml.jackson.databind.JsonNode root = json.readTree(rawJson);
            if (!(root instanceof com.fasterxml.jackson.databind.node.ObjectNode p)) {
                return null;
            }
            for (String k : List.of("salaryFloorMin", "salaryFloorMax", "salaryMin", "salaryMax")) {
                if (p.hasNonNull(k)) {
                    p.put(k, HIDDEN);
                }
            }
            if (p.get("legacy") instanceof com.fasterxml.jackson.databind.node.ObjectNode l) {
                for (String k : List.of("salaryMin", "salaryMax")) {
                    if (l.hasNonNull(k)) {
                        l.put(k, HIDDEN);
                    }
                }
            }
            return json.writeValueAsString(p);
        } catch (JsonProcessingException e) {
            return null;
        }
    }

    private String relaxFieldOf(MatchSession s) {
        if (s.getDiagnosis() == null || s.getDiagnosis().isBlank()) {
            return null;
        }
        try {
            return json.readValue(s.getDiagnosis(), NoMatchDiagnosis.class).relaxField();
        } catch (JsonProcessingException e) {
            return null;
        }
    }

    /** 会话里的画像：v3 直接读；旧会话（题库 v1 / v2）转换成 v3 结构，原始内容在 {@link MatchProfile#legacy()}。 */
    public MatchProfile profileOf(MatchSession s) {
        return MatchProfile.read(json, s.getProfile());
    }

    /** 旧记录没有存三档匹配度：按分数现算（85 / 70）。 */
    private static String levelOf(MatchResult r) {
        if (r.getMatchLevel() != null) {
            return r.getMatchLevel();
        }
        int score = r.getMatchScore() == null ? 0 : r.getMatchScore().intValue();
        return (score >= 85 ? MatchScorer.Level.HIGH : score >= 70 ? MatchScorer.Level.MEDIUM : MatchScorer.Level.LOW).name();
    }

    /** 旧记录没有风险提示：给一句「以岗位详情和驻场确认为准」。 */
    private List<String> risksOf(MatchResult r) {
        List<String> risks = strings(r.getRisks());
        return risks.isEmpty() ? List.of(ReasonText.FALLBACK_RISK) : risks;
    }

    private List<String> strings(String raw) {
        if (raw == null || raw.isBlank()) {
            return List.of();
        }
        try {
            return json.readValue(raw, new TypeReference<List<String>>() {
            });
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }

    /** 恢复最近一次匹配时重新生成整次匹配级别的默认策略说明（旧版画像没有）。 */
    private List<String> outcomeNotes(MatchSession s, List<ResultCard> cards) {
        if (s.getProfile() == null || s.getProfileVersion() == null) {
            return List.of();
        }
        MatchProfile p = profileOf(s);
        List<String> notes = new java.util.ArrayList<>(ReasonText.defaultNotes(p));
        boolean newbieJob = cards.stream().anyMatch(c -> Boolean.TRUE.equals(c.facts().newbieFriendly())
                || Boolean.TRUE.equals(c.facts().trainingProvided()));
        if (p.jobNewbie() && !newbieJob) {
            notes.add(ReasonText.NO_NEWBIE_JOB);
        }
        return notes;
    }

    public List<ProfileBuilder.Answer> answersOf(MatchSession s) {
        try {
            return json.readValue(s.getAnswers(), new TypeReference<>() {
            });
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }

    // ------------------------------------------------------------------ 候选岗位

    /** 候选岗位 + 其项目 / 公司信息。 */
    public record Candidates(List<JobCandidate> list, Map<String, Job> jobs, Map<String, Project> projects,
                             Map<String, String> companyNames) {
    }

    /** @param companyId 私域时限定本公司；null = 全平台 */
    public Candidates candidates(String companyId) {
        List<Job> list = jobs.selectList(new LambdaQueryWrapper<Job>()
                .eq(Job::getJobStatus, JobStatus.RECRUITING)
                .gt(Job::getQuotaRemaining, 0)
                .eq(companyId != null, Job::getCompanyId, companyId));
        Map<String, Project> pr = projectsOf(list);
        Set<String> companyIds = list.stream().map(Job::getCompanyId).collect(Collectors.toSet());
        Map<String, Company> co = companyIds.isEmpty() ? Map.of()
                : companies.selectBatchIds(companyIds).stream().collect(Collectors.toMap(Company::getCompanyId, Function.identity()));
        Map<String, String> names = new HashMap<>();
        co.values().forEach(c -> names.put(c.getCompanyId(), display(c)));
        LocalDate today = LocalDate.now(clock.withZone(Constants.ZONE));
        List<JobCandidate> cands = list.stream().map(j -> {
            Project p = pr.get(j.getProjectId());
            Company c = co.get(j.getCompanyId());
            boolean blocked = c == null || !MATCHABLE.contains(c.getCompanyStatus()) || Boolean.TRUE.equals(c.getFeeRightsRevoked());
            JobCandidate.Builder b = JobCandidate.builder(j.getJobId(), j.getCompanyId());
            b.projectId = j.getProjectId();
            b.title = j.getTitle();
            if (p != null) {
                b.province = p.getProvince();
                b.city = p.getCity();
                b.district = p.getDistrict();
                b.lng = p.getLng();
                b.lat = p.getLat();
            }
            b.jobTags = j.tags();
            b.factoryJob = Boolean.TRUE.equals(j.getFactoryJob());
            b.salaryMin = j.getSalaryMin();
            b.salaryMax = j.getSalaryMax();
            b.shift = j.getShiftType();
            b.standType = j.getStandType();
            b.physicalLevel = j.getPhysicalLevel();
            b.overtimeReq = j.getOvertimeReq();
            b.dormType = j.getDormType();
            b.mealType = j.getMealType();
            b.latestArrival = j.getLatestArrival();
            b.newbieFriendly = Boolean.TRUE.equals(j.getNewbieFriendly());
            b.trainingProvided = Boolean.TRUE.equals(j.getTrainingProvided());
            b.nightAllowance = j.getSalaryStructure() != null && j.getSalaryStructure().contains(SalaryPart.NIGHT_ALLOWANCE.name());
            b.tagsComplete = j.tagsComplete();
            b.ageMin = j.getAgeMin();
            b.ageMax = j.getAgeMax();
            b.quotaRemaining = j.getQuotaRemaining();
            b.recruiting = j.getJobStatus() == JobStatus.RECRUITING;
            b.companyBlocked = blocked;
            b.jobWeight = j.getMatchWeight() == null ? BigDecimal.ONE : j.getMatchWeight();
            b.companyCreditScore = c == null || c.getCreditScore() == null ? 100 : c.getCreditScore();
            b.postedDays = j.getPostedAt() == null ? 0
                    : (int) Math.max(0, ChronoUnit.DAYS.between(j.getPostedAt().toLocalDate(), today));
            b.complaintVerified = j.getComplaintVerified() == null ? 0 : j.getComplaintVerified();
            return b.build();
        }).toList();
        return new Candidates(cands, list.stream().collect(Collectors.toMap(Job::getJobId, Function.identity())), pr, names);
    }

    // ------------------------------------------------------------------

    private MatchSession latestSession(String userId) {
        return sessions.selectOne(new LambdaQueryWrapper<MatchSession>().eq(MatchSession::getUserId, userId)
                .orderByDesc(MatchSession::getStartedAt).orderByDesc(MatchSession::getSessionId).last("LIMIT 1"));
    }

    private List<MatchResult> displayedResults(String sessionId) {
        return results.selectList(new LambdaQueryWrapper<MatchResult>()
                .eq(MatchResult::getSessionId, sessionId).eq(MatchResult::getDisplayed, true)
                .orderByAsc(MatchResult::getRankNo));
    }

    private Map<String, Project> projectsOf(java.util.Collection<Job> list) {
        Set<String> pids = list.stream().map(Job::getProjectId).collect(Collectors.toSet());
        return pids.isEmpty() ? Map.of()
                : projects.selectBatchIds(pids).stream().collect(Collectors.toMap(Project::getProjectId, Function.identity()));
    }

    private Map<String, String> companyNames(Set<String> ids) {
        Map<String, String> m = new HashMap<>();
        if (!ids.isEmpty()) {
            companies.selectBatchIds(ids).forEach(c -> m.put(c.getCompanyId(), display(c)));
        }
        return m;
    }

    private static String display(Company c) {
        return c.getShortName() != null && !c.getShortName().isBlank() ? c.getShortName() : c.getName();
    }

    private List<ResultCard> cards(List<MatchScorer.Scored> displayed, Candidates c) {
        List<ResultCard> out = new java.util.ArrayList<>();
        int rank = 1;
        for (MatchScorer.Scored s : displayed) {
            out.add(card(rank++, c.jobs().get(s.job().jobId()), c.projects(), c.companyNames(), s.level().name(), s.reason(),
                    s.risks(), s.defaultNotes()));
        }
        return out;
    }

    private static ResultCard card(int rank, Job j, Map<String, Project> pr, Map<String, String> cn, String level,
                                   String reason, List<String> risks, List<String> defaultNotes) {
        Project p = pr.get(j.getProjectId());
        return new ResultCard(rank, j.getJobId(), j.getTitle(), cn.get(j.getCompanyId()), p == null ? null : p.getCity(),
                p == null ? null : p.getDistrict(), p == null ? null : p.getAddress(), level, j.getSalaryMin(),
                j.getSalaryMax(), JobFacts.of(j), Boolean.TRUE.equals(j.getDormProvided()), j.getDormRoomSize(),
                j.getDormAircon(), Boolean.TRUE.equals(j.getMealProvided()), j.getQuotaRemaining(), reason, risks,
                defaultNotes);
    }

    private String write(Object o) {
        try {
            return json.writeValueAsString(o);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }
}
