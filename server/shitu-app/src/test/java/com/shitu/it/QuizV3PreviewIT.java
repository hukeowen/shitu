package com.shitu.it;

import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * D-62 先答题后登录 + D-65 题库 v3（问事实不问福利）：游客读题库、匿名预览（打码、不落库、按 IP 限流），
 * 登录后用同一份 v3 答案正式匹配，渠道归属照常在注册时绑定；默认策略、三档匹配度、理由与风险提示随结果下发。
 */
@EnabledIfEnvironmentVariable(named = "SHITU_IT", matches = "true")
@SpringBootTest(properties = {
        FlowItSupport.IT_DB,
        "shitu.sms.expose-code-in-mock=true",
        "shitu.sms.captcha-after-per-ip=100000",
        "shitu.sms.ip-hourly-limit=100000",
        "shitu.ops.init-password=ItSuper2026",
        "shitu.scheduling.enabled=false",
        "shitu.storage.local-dir=./target/it-uploads"
})
@AutoConfigureMockMvc
class QuizV3PreviewIT extends FlowItSupport {

    /** 每次运行不同的来源 IP，限流计数不会串到上一次运行。 */
    static String ip() {
        return "10." + RND.nextInt(250) + "." + RND.nextInt(250) + "." + (1 + RND.nextInt(250));
    }

    JsonNode preview(String ip, Object payload) throws Exception {
        return call(post("/api/v1/seeker/public/match/preview").header("X-Forwarded-For", ip), null, payload);
    }

    Map<String, Object> previewReq(String channelCode) {
        Map<String, Object> m = new HashMap<>(matchReq());
        if (channelCode != null) {
            m.put("channelCode", channelCode);
        }
        return m;
    }

    static List<String> codes(JsonNode options) {
        List<String> out = new ArrayList<>();
        options.forEach(o -> out.add(o.get("code").asText()));
        return out;
    }

    @Test
    void 游客读到的是v4题库_七道大题_每题最多四个选项() throws Exception {
        Company c = company();
        job(c, c.projectId(), "题库动态选项岗位", 5);
        JsonNode quiz = data(call(get("/api/v1/seeker/public/quiz"), null, null));
        assertThat(quiz.get("name").asText()).contains("每题最多四个选项");
        JsonNode qs = quiz.get("questions");
        assertThat(qs).hasSize(12);
        List<String> fields = new ArrayList<>();
        List<Integer> groups = new ArrayList<>();
        qs.forEach(q -> {
            fields.add(q.get("profileField").asText());
            groups.add(q.get("groupNo").asInt());
        });
        assertThat(fields).containsExactly("job_history", "job_reject", "last_salary", "salary_floor", "current_area", "commute",
                "commute_cond", "relocate", "age", "work_conditions", "health", "available_time");
        assertThat(groups).as("七道大题").containsExactly(1, 1, 2, 2, 3, 3, 3, 3, 4, 5, 6, 7);

        // 每道选择题最多 4 个选项（矩阵题是 4 行），没有靠展开才看得到的选项
        qs.forEach(q -> assertThat(q.get("options").size()).as(q.get("profileField").asText()).isLessThanOrEqualTo(4));
        // 第 1 题：多选，三个互不交叉的大类 +「都没做过」（不再按在招岗位列十几个工种）
        JsonNode history = qs.get(0);
        assertThat(history.get("questionType").asText()).isEqualTo("MULTI");
        assertThat(history.get("config").get("exclusive").toString()).isEqualTo("[\"NONE_DONE\"]");
        assertThat(history.get("config").has("dynamic")).isFalse();
        assertThat(codes(history.get("options"))).containsExactly("GRP_LINE", "GRP_SKILLED", "GRP_OTHER", "NONE_DONE");
        assertThat(find(history.get("options"), "code", "GRP_LINE").get("label").asText()).isEqualTo("流水线普工");
        JsonNode reject = qs.get(1);
        assertThat(codes(reject.get("options"))).containsExactly("GRP_LINE", "GRP_SKILLED", "GRP_OTHER", "NONE");
        assertThat(reject.get("config").get("showIf").get("field").asText()).isEqualTo("job_history");
        assertThat(reject.get("config").get("showIf").get("notCodes").toString()).isEqualTo("[\"NONE_DONE\"]");

        // 第 2 题：两个工资小题都是到手档位
        assertThat(codes(qs.get(2).get("options"))).containsExactly("BELOW_5000", "R5000_7000", "ABOVE_7000", "UNKNOWN");
        assertThat(codes(qs.get(3).get("options"))).hasSize(4).endsWith("UNKNOWN");
        // 第 3 题：区域 + 通勤 + 两级追问
        assertThat(qs.get(4).get("questionType").asText()).isEqualTo("AREA");
        assertThat(codes(qs.get(5).get("options"))).containsExactly("WITHIN_60MIN", "DORM", "FLEXIBLE");
        assertThat(qs.get(6).get("config").get("showIf").toString()).contains("\"field\":\"commute\"").contains("FLEXIBLE");
        assertThat(qs.get(7).get("config").get("showIf").toString()).contains("\"field\":\"commute_cond\"").contains("RELOCATE");
        // 第 4 题：选出生年月，页面换算成年龄（18–60）提交
        JsonNode age = qs.get(8);
        assertThat(age.get("questionType").asText()).isEqualTo("NUMBER");
        assertThat(age.get("config").get("min").asInt()).isEqualTo(18);
        assertThat(age.get("config").get("max").asInt()).isEqualTo(60);
        assertThat(age.get("config").get("input").asText()).isEqualTo("BIRTH_YM");
        assertThat(age.get("stem").asText()).contains("生日");
        // 第 5 题：四行矩阵，「看情况」的追问是四个固定选项
        JsonNode cond = qs.get(9);
        assertThat(cond.get("questionType").asText()).isEqualTo("MATRIX");
        assertThat(codes(cond.get("options"))).containsExactly("NIGHT", "STAND", "OVERTIME", "PHYSICAL");
        assertThat(codes(cond.get("config").get("followUpOptions"))).containsExactly("SUBSIDY_BETTER", "OCCASIONALLY_OK", "COMP_TIME", "UNCLEAR");
        assertThat(codes(qs.get(10).get("options"))).as("身体情况：只问能不能干活").containsExactly("GOOD", "MINOR", "LIMITED", "TALK");
        assertThat(qs.get(10).toString()).doesNotContain("传染").doesNotContain("残疾").doesNotContain("社保");
        assertThat(qs.get(11).get("options").get(0).get("label").asText()).isEqualTo("三天内");
        assertThat(codes(qs.get(11).get("options"))).containsExactly("ANYTIME", "WITHIN_WEEK", "WITHIN_MONTH", "UNSURE");
        // 禁用词不出现在题目里
        assertThat(quiz.toString()).doesNotContain("期望薪资").doesNotContain("房补").doesNotContain("夫妻房").doesNotContain("餐补")
                .doesNotContain("包吃").doesNotContain("包住").doesNotContain("今天就能到").doesNotContain("马上到岗");
        // 登录后的题库接口内容一致
        String s = seekerLogin(phone(), null);
        assertThat(data(call(get("/api/v1/seeker/quiz"), s, null)).get("questions")).isEqualTo(qs);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM quiz_version WHERE name LIKE 'v1.0%' AND status = 'ARCHIVED'", Integer.class))
                .as("v1 归档保留").isGreaterThanOrEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM quiz_version WHERE name LIKE '%不问期望工资%' AND status = 'ARCHIVED'", Integer.class))
                .as("v2 归档保留").isGreaterThanOrEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM quiz_version WHERE name LIKE '%问事实不问福利%' AND status = 'ARCHIVED'", Integer.class))
                .as("v3 归档保留").isGreaterThanOrEqualTo(1);
        // 字典里有新枚举和画像取值
        JsonNode dict = data(call(get("/api/v1/dict"), null, null));
        for (String name : List.of("JobType", "StandType", "PhysicalLevel", "OvertimeReq", "DormType", "MealType", "LatestArrival",
                "PayFrequency", "SalaryPart", "MatchLevel", "SalaryRange", "CommuteAccept", "LivingPlan", "AvailableTime", "Health",
                "NoMatchCause")) {
            assertThat(dict.has(name)).as(name).isTrue();
        }
        assertThat(dict.get("JobType").toString()).contains("CLEANING_SECURITY").contains("TEXTILE").contains("CONSTRUCTION");
    }

    @Test
    void 匿名预览_打码_不落库_渠道码决定范围_按IP限流() throws Exception {
        Company c = company();
        job(c, c.projectId(), "预览岗位一", 5);
        job(c, c.projectId2(), "预览岗位二", 5);
        String code = data(call(post("/api/v1/tenant/channel-codes"), c.owner(), Map.of("name", "预览海报"))).get("code").asText();
        String companyName = jdbc.queryForObject("SELECT name FROM company WHERE company_id = ?", String.class, c.companyId());
        long sessions = jdbc.queryForObject("SELECT COUNT(*) FROM match_session", Long.class);
        long visits = jdbc.queryForObject("SELECT COUNT(*) FROM channel_visit WHERE code = ?", Long.class, code);

        String ip = ip();
        JsonNode p = data(preview(ip, previewReq(code)));
        assertThat(p.get("privateScope").asBoolean()).as("公司渠道码 → 只看该公司岗位").isTrue();
        assertThat(p.get("matched").asBoolean()).isTrue();
        assertThat(p.has("salaryByRank")).isFalse();
        assertThat(p.get("defaultNotes").isArray()).isTrue();
        JsonNode results = p.get("results");
        assertThat(results.size()).isBetween(1, 3);
        for (JsonNode r : results) {
            assertThat(r.has("jobId")).isFalse();
            assertThat(r.has("companyName")).isFalse();
            assertThat(r.has("address")).isFalse();
            assertThat(r.has("matchScore")).isFalse();
            assertThat(r.get("matchLevel").asText()).isIn("HIGH", "MEDIUM", "LOW");
            assertThat(r.get("title").asText()).startsWith("预览岗位");
            assertThat(r.get("companyHint").asText()).isEqualTo(city.substring(0, city.length() - 1) + "一家劳务公司");
            assertThat(r.get("salaryMax").asInt()).isEqualTo(6800);
            assertThat(r.get("dormProvided").asBoolean()).isTrue();
            assertThat(r.get("facts").get("dormType").asText()).isEqualTo("PROVIDED_FREE");
            assertThat(r.get("facts").get("shiftType").asText()).isEqualTo("LONG_DAY");
            assertThat(r.get("reason").asText()).isNotBlank();
            assertThat(r.get("risks").size()).isGreaterThanOrEqualTo(1);
        }
        assertThat(p.toString()).doesNotContain(companyName).doesNotContain("工业园").doesNotContain(c.companyId())
                .doesNotContain("matchScore");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM match_session", Long.class)).as("预览不落会话").isEqualTo(sessions);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM channel_visit WHERE code = ?", Long.class, code))
                .as("预览不计渠道访问").isEqualTo(visits);

        // 没有渠道码 / 无效码 → 全平台
        assertThat(data(preview(ip, previewReq(null))).get("privateScope").asBoolean()).isFalse();
        assertThat(data(preview(ip, previewReq("NOPE0000"))).get("privateScope").asBoolean()).isFalse();

        // 答案校验同正式匹配
        JsonNode err = preview(ip, Map.of("answers", v3Answers(city, 9, Map.of("seq", 9, "number", 12))));
        assertThat(code(err)).isEqualTo("SYS_4000");
        assertThat(err.get("message").asText()).contains("18–60");
        JsonNode both = preview(ip, Map.of("answers", v3Answers(city, 1,
                Map.of("seq", 1, "codes", List.of("GRP_LINE", "NONE_DONE")))));
        assertThat(both.get("message").asText()).contains("就不能再选别的");

        // 每个 IP 每小时 120 次（上面已用 5 次）
        for (int i = 0; i < 115; i++) {
            assertThat(code(preview(ip, previewReq(null)))).isEqualTo("0");
        }
        JsonNode limited = preview(ip, previewReq(null));
        assertThat(code(limited)).isEqualTo("SYS_4290");
        assertThat(limited.get("message").asText()).contains("一小时");
        assertThat(code(preview(ip(), previewReq(null)))).as("别的 IP 不受影响").isEqualTo("0");
    }

    @Test
    void 登录后用同一份答案正式匹配_渠道归属照常绑定() throws Exception {
        Company c = company();
        String j1 = job(c, c.projectId(), "正式匹配岗位", 5);
        String code = data(call(post("/api/v1/tenant/channel-codes"), c.owner(), Map.of("name", "先答题海报"))).get("code").asText();
        assertThat(code(preview(ip(), previewReq(code)))).isEqualTo("0");

        // 游客答完题后登录（渠道码随登录提交），再用同一份答案匹配
        String s = seekerLogin(phone(), code);
        String uid = userId(s);
        assertThat(user(uid).get("bound_company_id")).as("渠道归属在注册时绑定").isEqualTo(c.companyId());
        JsonNode m = data(call(post("/api/v1/seeker/match"), s, matchReq()));
        assertThat(m.get("matched").asBoolean()).isTrue();
        assertThat(m.get("scope").asText()).isEqualTo("OWN_COMPANY");
        assertThat(jobIds(m)).contains(j1);
        assertThat(m.get("results").get(0).get("matchLevel").asText()).isEqualTo("HIGH");
        Map<String, Object> row = jdbc.queryForMap("SELECT answers, profile, profile_version, default_flags FROM match_session "
                + "WHERE user_id = ? ORDER BY started_at DESC LIMIT 1", uid);
        assertThat((String) row.get("answers")).contains("\"matrix\"").contains("\"number\"").contains("\"codes\"").contains("\"area\"");
        JsonNode profile = json.readTree((String) row.get("profile"));
        assertThat(profile.get("profileVersion").asInt()).isEqualTo(3);
        assertThat(profile.get("jobHistory").get(0).asText()).isEqualTo("ELECTRONICS");
        assertThat(profile.get("jobHistory").toString()).as("大类展开成具体工种").contains("GENERAL").contains("FOOD").contains("TEXTILE").doesNotContain("QC");
        assertThat(profile.get("salaryFloorMin").asInt()).isEqualTo(5000);
        assertThat(profile.has("livingPlan")).as("v4 不再问住哪儿").isFalse();
        assertThat(profile.get("health").asText()).isEqualTo("GOOD");
        assertThat(m.has("relaxField") && !m.get("relaxField").isNull()).as("匹配到了就没有放宽建议").isFalse();
        assertThat(profile.get("currentArea").get("city").asText()).isEqualTo(city);
        assertThat(((Number) row.get("profile_version")).intValue()).isEqualTo(3);
        assertThat(json.readTree((String) row.get("default_flags")).size()).isZero();
        JsonNode latest = data(call(get("/api/v1/seeker/match/latest"), s, null));
        assertThat(latest.get("results")).as("恢复最近一次匹配：三档、理由、风险提示与当时一致").isEqualTo(m.get("results"));
        assertThat(latest.toString()).doesNotContain("matchScore");
        assertThat(latest.get("dismissed").asInt()).isZero();

        // 平台中台的匹配快照：工资底线只用于匹配，接口返回里就不带金额（不靠页面去藏）
        JsonNode snap = data(call(get("/api/v1/ops/match-sessions/" + m.get("sessionId").asText()), ops, null)).get("session");
        JsonNode snapProfile = json.readTree(snap.get("profile").asText());
        assertThat(snapProfile.get("salaryFloorMin").asText()).isEqualTo("已隐藏");
        assertThat(snapProfile.get("salaryFloorMax").asText()).isEqualTo("已隐藏");
        assertThat(snapProfile.get("jobHistory").get(0).asText()).as("其余画像照常返回").isEqualTo("ELECTRONICS");
        assertThat(snap.get("profile").asText()).doesNotContainPattern("\"salaryFloorMin\":\\s*5000");
        assertThat(snap.get("answers").asText()).contains("已隐藏").contains("\"matrix\"");
        long hiddenAnswers = java.util.stream.StreamSupport.stream(json.readTree(snap.get("answers").asText()).spliterator(), false)
                .filter(x -> "已隐藏".equals(x.path("code").asText())).count();
        assertThat(hiddenAnswers).as("只盖掉最低工资要求那一题").isEqualTo(1);
        assertThat((String) jdbc.queryForObject("SELECT profile FROM match_session WHERE session_id = ?", String.class, m.get("sessionId").asText()))
                .as("库里的原始画像不受影响").containsPattern("\"salaryFloorMin\":\\s*5000");

        // D-72 「这个不合适」：原因必须是规定的几种；只能点最近一次结果里的岗位
        assertThat(code(call(post("/api/v1/seeker/match/feedback"), s, Map.of("jobId", j1, "reason", "WHATEVER")))).isEqualTo("SYS_4000");
        assertThat(code(call(post("/api/v1/seeker/match/feedback"), s, Map.of("jobId", "J_NOT_EXISTS", "reason", "TOO_FAR")))).isEqualTo("SYS_4040");
        int shown = latest.get("results").size();
        JsonNode after = data(call(post("/api/v1/seeker/match/feedback"), s, Map.of("jobId", j1, "reason", "SALARY_LOW")));
        assertThat(jobIds(after)).as("点了不合适，这次结果里不再显示").doesNotContain(j1);
        assertThat(after.get("results").size()).isEqualTo(shown - 1);
        assertThat(after.get("dismissed").asInt()).isEqualTo(1);
        data(call(post("/api/v1/seeker/match/feedback"), s, Map.of("jobId", j1, "reason", "PHYSICAL")));
        assertThat(jdbc.queryForObject("SELECT CONCAT(reason, '|', company_id) FROM match_feedback WHERE user_id = ? AND job_id = ?",
                String.class, uid, j1)).as("重复点不报错，原因以第一次为准").isEqualTo("SALARY_LOW|" + c.companyId());
        assertThat(code(call(get("/api/v1/seeker/jobs/" + j1), s, null))).as("说过不合适的岗位不能再进详情报名").isEqualTo("APP_4004");
        assertThat(jobIds(data(call(post("/api/v1/seeker/match"), s, matchReq())))).as("重新匹配也不再推它").doesNotContain(j1);
        // 运营中台能看到「不合适」的原因统计
        JsonNode dz = data(call(get("/api/v1/ops/reports/quiz-funnel?days=7"), ops, null)).get("dismiss");
        assertThat(dz.get("total").asInt()).isGreaterThanOrEqualTo(1);
        assertThat(dz.get("byReason").toString()).contains("SALARY_LOW");
        boolean listed = false;
        for (JsonNode tj : dz.get("topJobs")) {
            if (j1.equals(tj.get("jobId").asText())) {
                listed = true;
                assertThat(tj.get("title").asText()).isEqualTo("正式匹配岗位");
                assertThat(tj.get("salaryLow").asInt()).isEqualTo(1);
                assertThat(tj.get("cnt").asInt()).isEqualTo(1);
            }
        }
        // 本地库里别的测试可能留下更多反馈，把这个岗位挤出前 10；只有总数不超过 10 个岗位时才要求一定列出
        if (dz.get("topJobs").size() < 10) {
            assertThat(listed).isTrue();
        }
        // 超过排除天数后恢复推荐
        jdbc.update("UPDATE match_feedback SET created_at = created_at - INTERVAL 31 DAY WHERE user_id = ?", uid);
        assertThat(jobIds(data(call(post("/api/v1/seeker/match"), s, matchReq())))).contains(j1);

        // D-73 反馈参与排序：同工种说过 1、2 次「不想干这个活」只降分，仍然推荐；满 3 次这个工种不再推
        String adjustSql = "SELECT CAST(JSON_EXTRACT(r.factor_scores, '$.adjust') AS SIGNED) FROM match_result r "
                + "JOIN match_session ms ON ms.session_id = r.session_id WHERE ms.user_id = ? AND r.job_id = ? ORDER BY ms.started_at DESC, ms.session_id DESC LIMIT 1";
        int baseAdjust = jdbc.queryForObject(adjustSql, Integer.class, uid, j1);
        for (int i = 1; i <= 3; i++) {
            jdbc.update("INSERT INTO match_feedback (user_id, session_id, job_id, company_id, reason, created_at) "
                    + "VALUES (?, ?, ?, ?, 'JOB_TYPE', NOW(3) - INTERVAL 31 DAY)", uid, "MS_IT_FB_" + uid + i, j1, c.companyId());
            JsonNode again = data(call(post("/api/v1/seeker/match"), s, matchReq()));
            if (i < 3) {
                assertThat(jobIds(again)).as("说过 %d 次：降分但还推", i).contains(j1);
                assertThat(jdbc.queryForObject(adjustSql, Integer.class, uid, j1)).as("微调分里扣掉了反馈的分（1 次 2 分、2 次 5 分）")
                        .isEqualTo(Math.max(-5, baseAdjust - (i == 1 ? 2 : 5)));
            } else {
                assertThat(jobIds(again)).as("说过 3 次：同工种不再推").doesNotContain(j1);
            }
        }
        jdbc.update("DELETE FROM match_feedback WHERE user_id = ?", uid);
        assertThat(jobIds(data(call(post("/api/v1/seeker/match"), s, matchReq())))).contains(j1);

        // D-74 一致性校验：正常答案不触发；底线比上一份高两档 → 记一条，结果里说明按什么匹配
        String checksSql = "SELECT CAST(consistency_checks AS CHAR) FROM match_session WHERE user_id = ? ORDER BY started_at DESC, session_id DESC LIMIT 1";
        assertThat(jdbc.queryForObject(checksSql, String.class, uid)).isEqualTo("[]");
        List<Map<String, Object>> gapAnswers = v3Answers(city, 4, Map.of("seq", 4, "code", "ABOVE_7000"));
        gapAnswers.replaceAll(x -> ((Integer) x.get("seq")) == 3 ? Map.of("seq", 3, "code", "BELOW_5000") : x);
        JsonNode gap = data(call(post("/api/v1/seeker/match"), s, Map.of("answers", gapAnswers)));
        assertThat(jdbc.queryForObject(checksSql, String.class, uid)).contains("SALARY_GAP_LARGE");
        assertThat(gap.get("defaultNotes").toString()).contains("按你填写的最低要求匹配，实际岗位工资以岗位详情为准");
        JsonNode fn = data(call(get("/api/v1/ops/reports/quiz-funnel?days=7"), ops, null));
        assertThat(fn.get("sessionsInconsistent").asInt()).isGreaterThanOrEqualTo(1);
        assertThat(fn.get("sessionsChecked").asInt()).isGreaterThanOrEqualTo(fn.get("sessionsInconsistent").asInt());
        // D-79：没匹配到（绝对不做流水线普工，而这家公司只有电子厂岗位）→ 不给空结果了事：告诉他先放宽哪一条，原因记给平台
        List<Map<String, Object>> rejectAnswers = v3Answers(city, 1, Map.of("seq", 1, "codes", List.of("GRP_SKILLED")));
        rejectAnswers.replaceAll(x -> ((Integer) x.get("seq")) == 2 ? Map.of("seq", 2, "codes", List.of("GRP_LINE")) : x);
        JsonNode none = data(call(post("/api/v1/seeker/match"), s, Map.of("answers", rejectAnswers)));
        assertThat(none.get("matched").asBoolean()).isFalse();
        assertThat(none.get("relaxField").asText()).isEqualTo("job_reject");
        assertThat(none.toString()).as("原因编码和数量不给求职者").doesNotContain("HARD_FILTER").doesNotContain("filtered");
        assertThat(data(call(get("/api/v1/seeker/match/latest"), s, null)).get("relaxField").asText()).isEqualTo("job_reject");
        JsonNode diag = json.readTree(jdbc.queryForObject("SELECT CAST(diagnosis AS CHAR) FROM match_session WHERE session_id = ?",
                String.class, none.get("sessionId").asText()));
        assertThat(diag.get("cause").asText()).isEqualTo("HARD_FILTER");
        assertThat(diag.get("filtered").get("JOB_REJECT").asInt()).isGreaterThanOrEqualTo(1);
        assertThat(diag.get("relaxed").get("job_reject").asInt()).isGreaterThanOrEqualTo(1);
        assertThat(diag.get("relaxed").get("salary_floor").asInt()).isZero();
        fn = data(call(get("/api/v1/ops/reports/quiz-funnel?days=7"), ops, null));
        assertThat(fn.get("sessions").asInt()).isGreaterThanOrEqualTo(fn.get("sessionsChecked").asInt());
        assertThat(fn.get("sessionsNoMatch").asInt()).isGreaterThanOrEqualTo(1);
        assertThat(fn.get("noMatchCauses").get("HARD_FILTER").asInt()).isGreaterThanOrEqualTo(1);
        assertThat(fn.get("noMatchCauses").size()).isEqualTo(5);

        // 年龄超出岗位年龄要求（默认 18–45）→ 被过滤
        JsonNode m2 = data(call(post("/api/v1/seeker/match"), s, Map.of("answers", v3Answers(city, 9, Map.of("seq", 9, "number", 50)))));
        assertThat(jobIds(m2)).doesNotContain(j1);
        assertThat(jdbc.queryForObject("SELECT JSON_UNQUOTE(JSON_EXTRACT(diagnosis, '$.cause')) FROM match_session WHERE session_id = ?",
                String.class, m2.get("sessionId").asText())).as("年龄不符：放宽哪条都没用").isEqualTo("HARD_FILTER");
        assertThat(m2.has("relaxField") && !m2.get("relaxField").isNull()).isFalse();
    }

    @Test
    void 默认策略_新手_工资不确定_通勤看情况_身体情况想当面说() throws Exception {
        Company c = company();
        String j1 = job(c, c.projectId(), "默认策略岗位", 5);
        String code = data(call(post("/api/v1/tenant/channel-codes"), c.owner(), Map.of("name", "默认策略海报"))).get("code").asText();
        String s = seekerLogin(phone(), code);

        List<Map<String, Object>> a = new ArrayList<>();
        a.add(Map.of("seq", 1, "codes", List.of("NONE_DONE")));
        a.add(Map.of("seq", 3, "code", "UNKNOWN"));
        a.add(Map.of("seq", 4, "code", "UNKNOWN"));
        a.add(Map.of("seq", 5, "area", Map.of("province", "验收省", "city", city, "district", "验收区", "town", "验收镇")));
        a.add(Map.of("seq", 6, "code", "FLEXIBLE"));
        a.add(Map.of("seq", 7, "code", "UNCLEAR"));
        a.add(Map.of("seq", 9, "number", 22));
        a.add(Map.of("seq", 10, "matrix", Map.of("DAY", "ACCEPT", "NIGHT", "REJECT", "STAND", "ACCEPT", "SIT", "ACCEPT",
                "OVERTIME", "DEPENDS", "PHYSICAL", "ACCEPT"), "notes", Map.of("OVERTIME", "COMP_TIME")));
        a.add(Map.of("seq", 11, "code", "TALK"));
        a.add(Map.of("seq", 12, "code", "ANYTIME"));
        JsonNode m = data(call(post("/api/v1/seeker/match"), s, Map.of("answers", a)));
        assertThat(jobIds(m)).contains(j1);
        JsonNode r = m.get("results").get(0);
        // 工资中间分 15 + 新手配新手友好 20 + 看情况同区 12 + 加班看情况 8 + 看情况有宿舍 6 + 三天内急招 10 = 71，微调后 70 上下
        assertThat(r.get("matchLevel").asText()).isIn("MEDIUM", "LOW");
        assertThat(r.get("reason").asText()).contains("你表示没做过这类工作").contains("你未确定最低到手工资");
        assertThat(r.get("risks").toString()).contains("加班").contains("以岗位详情和驻场确认为准");
        assertThat(m.get("defaultNotes").toString()).contains("先按新手友好岗位推荐").contains("按平台同类岗位默认工资区间推荐")
                .contains("先按通勤可协商的岗位推荐").contains("招聘老师对接时会先和你确认身体情况").doesNotContain("先按有住宿条件的岗位推荐");
        String flags = jdbc.queryForObject("SELECT default_flags FROM match_session WHERE user_id = ? ORDER BY started_at DESC LIMIT 1",
                String.class, userId(s));
        assertThat(flags).contains("NEWBIE_DEFAULT", "SALARY_DEFAULT", "COMMUTE_DEFAULT", "CONDITION_DEFAULT")
                .doesNotContain("ARRIVAL_DEFAULT").doesNotContain("LIVING_DEFAULT");
        assertThat(data(call(get("/api/v1/seeker/match/latest"), s, null)).get("defaultNotes")).isEqualTo(m.get("defaultNotes"));

        // 到岗「一个月内」：不推急招岗位（硬过滤）→ 没有结果，不展示虚假推荐
        a.set(9, Map.of("seq", 12, "code", "WITHIN_MONTH"));
        JsonNode none = data(call(post("/api/v1/seeker/match"), s, Map.of("answers", a)));
        assertThat(none.get("matched").asBoolean()).isFalse();
        assertThat(none.get("results")).isEmpty();
    }
}
