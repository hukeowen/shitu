package com.shitu.app.tenant;

import com.shitu.common.Constants;
import com.shitu.common.enums.ActorRole;
import com.shitu.common.exception.BizException;
import com.shitu.common.exception.ErrorCode;
import com.shitu.common.util.Masks;
import com.shitu.framework.audit.AuditLogger;
import com.shitu.framework.crypto.FieldCipher;
import com.shitu.framework.id.BizIdGenerator;
import com.shitu.framework.outbox.OutboxWriter;
import com.shitu.framework.param.SysParams;
import com.shitu.framework.security.AuthPrincipal;
import com.shitu.tenant.scope.DataScope;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Date;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 驻场的两件批量事（产品约束指令 §三.2 / §三.3）：
 * <ul>
 *   <li>D-67 每周在岗确认：一键确认「这一周除了已标请假 / 旷工的，其余人都在岗」。只留痕，不改在岗日算法（D-27）。</li>
 *   <li>D-68 日结发放登记：多选员工、填金额、一次提交。平台不代发（D-28），只把线下已发的工钱记一笔，本人可查。
 *       当天旷工、请假、不在职的人不让登记，防止把钱记给已经不在岗的人。</li>
 * </ul>
 */
@Service
public class DutyDeskService {

    public static final int DAILY_PAY_MAX_PEOPLE = 100;
    /** 最多补登记几天前的工钱 */
    public static final int DAILY_PAY_BACK_DAYS = 7;

    // ------------------------------------------------------------------ 每周在岗确认

    public record WeekAbsence(LocalDate date, String type) {
    }

    public record WeekException(String employmentId, String name, String employeeNo, String projectName, List<WeekAbsence> days) {
    }

    public record WeekProject(String projectId, String projectName, int headcount, LocalDateTime confirmedAt, String confirmedByName) {
    }

    /** confirmed：这一周所有有人在职的项目都确认过了；headcount = 0 时没什么可确认 */
    public record Week(LocalDate weekStart, LocalDate weekEnd, boolean current, int headcount, int absenceDays,
                       boolean confirmed, List<WeekProject> projects, List<WeekException> exceptions) {
    }

    public record WeekConfirmResult(int projects, int headcount) {
    }

    // ------------------------------------------------------------------ 日结发放

    /** 这一天的状态：ON_DUTY 在岗 / LEAVE 请假 / ABSENT 旷工；warning 是要提醒驻场留意的异常（离职申请、已离职、本月请假旷工多） */
    public record PayRow(String employmentId, String name, String employeeNo, String projectId, String projectName,
                         String jobTitle, boolean dailyJob, LocalDate startDate, LocalDate endDate, String state,
                         String blockReason, List<String> warnings, int absenceDaysThisMonth, String payId,
                         BigDecimal paidAmount, String paidByName, LocalDateTime paidAt, boolean canVoid) {
    }

    public record PayRoster(LocalDate date, LocalDate minDate, int maxAmount, List<PayRow> rows) {
    }

    public record PayItem(String employmentId, BigDecimal amount) {
    }

    public record PaySkip(String employmentId, String reason) {
    }

    public record PayBatchResult(int paid, BigDecimal total, List<PaySkip> skipped) {
    }

    /** 日结台账里的一笔（电脑端后台查询、导出、汇总用） */
    public record PayRecord(String payId, LocalDate workDate, String employmentId, String name, String employeeNo, String projectId,
                            String projectName, String jobTitle, BigDecimal amount, String remark, String status,
                            String createdByName, LocalDateTime createdAt, String voidedByName, LocalDateTime voidedAt,
                            String voidReason, boolean canVoid) {
    }

    /** 求职者看到的日结记录 */
    public record MyPay(String payId, LocalDate workDate, BigDecimal amount, String companyName, String projectName,
                        String status, LocalDateTime createdAt) {
    }

    private final JdbcTemplate jdbc;
    private final DataScope scope;
    private final FieldCipher cipher;
    private final BizIdGenerator ids;
    private final OutboxWriter outbox;
    private final AuditLogger audit;
    private final SysParams params;
    private final Clock clock;

    public DutyDeskService(JdbcTemplate jdbc, DataScope scope, FieldCipher cipher, BizIdGenerator ids, OutboxWriter outbox,
                           AuditLogger audit, SysParams params, Clock clock) {
        this.jdbc = jdbc;
        this.scope = scope;
        this.cipher = cipher;
        this.ids = ids;
        this.outbox = outbox;
        this.audit = audit;
        this.params = params;
        this.clock = clock;
    }

    // ================================================================== 每周在岗确认

    /** 上周和本周（上周在前）。 */
    public List<Week> weeks(AuthPrincipal p) {
        LocalDate today = today();
        LocalDate thisMonday = today.with(DayOfWeek.MONDAY);
        return List.of(week(p, thisMonday.minusWeeks(1), today), week(p, thisMonday, today));
    }

    @Transactional
    public WeekConfirmResult confirmWeek(AuthPrincipal p, LocalDate weekStart) {
        requireStaff(p);
        LocalDate today = today();
        LocalDate thisMonday = today.with(DayOfWeek.MONDAY);
        BizException.check(weekStart != null && (weekStart.equals(thisMonday) || weekStart.equals(thisMonday.minusWeeks(1))),
                ErrorCode.SYS_BAD_REQUEST, "只能确认本周或上周");
        Week w = week(p, weekStart, today);
        BizException.check(w.headcount() > 0, ErrorCode.SYS_BAD_REQUEST, "这一周没有在职的人，不用确认");
        LocalDateTime now = LocalDateTime.now(clock);
        Map<String, int[]> abs = new LinkedHashMap<>();
        for (WeekException x : w.exceptions()) {
            String pid = jdbc.queryForObject("SELECT project_id FROM employment WHERE employment_id = ?", String.class, x.employmentId());
            int[] a = abs.computeIfAbsent(pid, k -> new int[2]);
            a[0]++;
            a[1] += x.days().size();
        }
        int done = 0;
        for (WeekProject pr : w.projects()) {
            if (pr.headcount() == 0) {
                continue;
            }
            int[] a = abs.getOrDefault(pr.projectId(), new int[2]);
            jdbc.update("INSERT INTO duty_week_confirm (company_id, project_id, week_start, headcount, absence_people, absence_days, "
                            + "confirmed_by, confirmed_at) VALUES (?,?,?,?,?,?,?,?) ON DUPLICATE KEY UPDATE headcount = VALUES(headcount), "
                            + "absence_people = VALUES(absence_people), absence_days = VALUES(absence_days), "
                            + "confirmed_by = VALUES(confirmed_by), confirmed_at = VALUES(confirmed_at)",
                    p.companyId(), pr.projectId(), weekStart, pr.headcount(), a[0], a[1], p.subjectId(), now);
            audit.log("DUTY_WEEK_CONFIRM", "PROJECT", pr.projectId(), Map.of("weekStart", weekStart.toString(),
                    "headcount", pr.headcount(), "absenceDays", a[1]));
            done++;
        }
        return new WeekConfirmResult(done, w.headcount());
    }

    private Week week(AuthPrincipal p, LocalDate weekStart, LocalDate today) {
        requireStaff(p);
        LocalDate weekEnd = weekStart.plusDays(6);
        boolean current = !today.isAfter(weekEnd);
        LocalDate upTo = current ? today : weekEnd;
        List<Object> args = new ArrayList<>(List.of(p.companyId(), upTo, weekStart));
        String in = projectFilter(p, "e.project_id", args);
        if (in == null) {
            return new Week(weekStart, weekEnd, current, 0, 0, false, List.of(), List.of());
        }
        List<Map<String, Object>> emps = jdbc.queryForList("SELECT e.employment_id, e.project_id, e.employee_no, pr.name project_name, "
                + "u.real_name_enc FROM employment e JOIN project pr ON pr.project_id = e.project_id "
                + "JOIN `user` u ON u.user_id = e.user_id WHERE e.company_id = ? AND e.start_date <= ? "
                + "AND (e.end_date IS NULL OR e.end_date >= ?)" + in + " ORDER BY pr.name, e.start_date", args.toArray());
        Map<String, String> projectNames = new LinkedHashMap<>();
        Map<String, Integer> heads = new LinkedHashMap<>();
        Map<String, Map<String, Object>> byEmp = new LinkedHashMap<>();
        for (Map<String, Object> e : emps) {
            String pid = (String) e.get("project_id");
            projectNames.put(pid, (String) e.get("project_name"));
            heads.merge(pid, 1, Integer::sum);
            byEmp.put((String) e.get("employment_id"), e);
        }
        Map<String, List<WeekAbsence>> absences = new LinkedHashMap<>();
        if (!byEmp.isEmpty()) {
            List<Object> a = new ArrayList<>(List.of(p.companyId(), weekStart, upTo));
            a.addAll(byEmp.keySet());
            jdbc.query("SELECT employment_id, absence_date, absence_type FROM duty_absence WHERE company_id = ? AND absence_date BETWEEN ? AND ? "
                            + "AND employment_id IN (" + marks(byEmp.size()) + ") ORDER BY absence_date",
                    rs -> {
                        absences.computeIfAbsent(rs.getString(1), k -> new ArrayList<>())
                                .add(new WeekAbsence(rs.getDate(2).toLocalDate(), rs.getString(3)));
                    }, a.toArray());
        }
        boolean site = p.hasRole(ActorRole.SITE.name());
        List<WeekException> exceptions = absences.entrySet().stream().map(en -> {
            Map<String, Object> e = byEmp.get(en.getKey());
            return new WeekException(en.getKey(), name(e.get("real_name_enc"), site), (String) e.get("employee_no"),
                    (String) e.get("project_name"), en.getValue());
        }).toList();
        Map<String, Object[]> confirms = new LinkedHashMap<>();
        if (!heads.isEmpty()) {
            List<Object> a = new ArrayList<>(List.of(p.companyId(), weekStart));
            a.addAll(heads.keySet());
            jdbc.query("SELECT c.project_id, c.confirmed_at, m.name FROM duty_week_confirm c LEFT JOIN member m ON m.member_id = c.confirmed_by "
                            + "WHERE c.company_id = ? AND c.week_start = ? AND c.project_id IN (" + marks(heads.size()) + ")",
                    rs -> {
                        confirms.put(rs.getString(1), new Object[]{rs.getTimestamp(2).toLocalDateTime(), rs.getString(3)});
                    }, a.toArray());
        }
        List<WeekProject> projects = heads.entrySet().stream().map(en -> {
            Object[] c = confirms.get(en.getKey());
            return new WeekProject(en.getKey(), projectNames.get(en.getKey()), en.getValue(),
                    c == null ? null : (LocalDateTime) c[0], c == null ? null : (String) c[1]);
        }).toList();
        int absenceDays = absences.values().stream().mapToInt(List::size).sum();
        return new Week(weekStart, weekEnd, current, emps.size(), absenceDays,
                !projects.isEmpty() && projects.stream().allMatch(x -> x.confirmedAt() != null), projects, exceptions);
    }

    // ================================================================== 日结发放登记

    public PayRoster payRoster(AuthPrincipal p, LocalDate date) {
        requireStaff(p);
        LocalDate today = today();
        LocalDate d = date == null ? today : date;
        checkPayDate(d, today);
        int max = params.getInt("daily_pay.max_amount", 2000);
        List<Object> args = new ArrayList<>(List.of(d, d, p.companyId(), d, d));
        String in = projectFilter(p, "e.project_id", args);
        if (in == null) {
            return new PayRoster(d, today.minusDays(DAILY_PAY_BACK_DAYS), max, List.of());
        }
        boolean site = p.hasRole(ActorRole.SITE.name());
        LocalDate monthStart = today.withDayOfMonth(1);
        LocalDateTime now = LocalDateTime.now(clock);
        List<PayRow> rows = jdbc.query("SELECT e.employment_id, e.employee_no, e.project_id, pr.name project_name, j.title, j.pay_frequency, "
                + "e.start_date, e.end_date, u.real_name_enc, a.absence_type, dp.pay_id, dp.amount, dp.created_at, dp.created_by, m.name paid_by, "
                + "(SELECT COUNT(*) FROM duty_absence x WHERE x.employment_id = e.employment_id AND x.absence_date >= '" + monthStart + "') abs_month, "
                + "(SELECT MAX(r.resign_date) FROM resign_request r WHERE r.employment_id = e.employment_id AND r.status = 'PENDING') resign_pending "
                + "FROM employment e JOIN project pr ON pr.project_id = e.project_id JOIN `user` u ON u.user_id = e.user_id "
                + "LEFT JOIN job j ON j.job_id = e.job_id "
                + "LEFT JOIN duty_absence a ON a.employment_id = e.employment_id AND a.absence_date = ? "
                + "LEFT JOIN daily_pay dp ON dp.employment_id = e.employment_id AND dp.work_date = ? AND dp.active_flag = 1 "
                + "LEFT JOIN member m ON m.member_id = dp.created_by "
                + "WHERE e.company_id = ? AND e.start_date <= ? AND (e.end_date IS NULL OR e.end_date >= ?)" + in
                + " ORDER BY (j.pay_frequency = 'DAILY') DESC, pr.name, e.employee_no, e.start_date", (rs, i) -> {
            String abs = rs.getString("absence_type");
            Date end = rs.getDate("end_date");
            Date resign = rs.getDate("resign_pending");
            int absMonth = rs.getInt("abs_month");
            List<String> warnings = new ArrayList<>();
            if (end != null) {
                warnings.add("已于 " + md(end.toLocalDate()) + " 离职");
            } else if (resign != null) {
                warnings.add("已申请离职（" + md(resign.toLocalDate()) + " 走）");
            }
            if (absMonth >= 3) {
                warnings.add("本月请假 / 旷工 " + absMonth + " 天");
            }
            String state = abs == null ? "ON_DUTY" : abs;
            String block = "ABSENT".equals(abs) ? "这天标了旷工" : "LEAVE".equals(abs) ? "这天标了请假" : null;
            Timestamp paidAt = rs.getTimestamp("created_at");
            String payId = rs.getString("pay_id");
            return new PayRow(rs.getString("employment_id"), name(rs.getString("real_name_enc"), site), rs.getString("employee_no"),
                    rs.getString("project_id"), rs.getString("project_name"), rs.getString("title"),
                    "DAILY".equals(rs.getString("pay_frequency")), rs.getDate("start_date").toLocalDate(),
                    end == null ? null : end.toLocalDate(), state, block, warnings, absMonth, payId, rs.getBigDecimal("amount"),
                    rs.getString("paid_by"), paidAt == null ? null : paidAt.toLocalDateTime(),
                    payId != null && canVoid(paidAt.toLocalDateTime(), now));
        }, args.toArray());
        return new PayRoster(d, today.minusDays(DAILY_PAY_BACK_DAYS), max, rows);
    }

    /**
     * 批量登记：没有权限的项目整单拒绝；这天不在职、旷工、请假、已经登记过的人只跳过并说明原因，其余照常记上。
     */
    @Transactional
    public PayBatchResult payBatch(AuthPrincipal p, LocalDate date, List<PayItem> items, String remark) {
        requireStaff(p);
        LocalDate today = today();
        BizException.check(date != null, ErrorCode.SYS_BAD_REQUEST, "请选择日期");
        checkPayDate(date, today);
        BizException.check(items != null && !items.isEmpty(), ErrorCode.SYS_BAD_REQUEST, "请选择要发放的人");
        BizException.check(items.size() <= DAILY_PAY_MAX_PEOPLE, ErrorCode.SYS_BAD_REQUEST, "一次最多登记 " + DAILY_PAY_MAX_PEOPLE + " 人");
        BigDecimal max = BigDecimal.valueOf(params.getInt("daily_pay.max_amount", 2000));
        Set<String> seen = new HashSet<>();
        for (PayItem it : items) {
            BizException.check(it != null && it.employmentId() != null && seen.add(it.employmentId()), ErrorCode.SYS_BAD_REQUEST, "名单里有重复或空的人");
            BizException.check(it.amount() != null && it.amount().signum() > 0 && it.amount().compareTo(max) <= 0
                            && it.amount().stripTrailingZeros().scale() <= 2,
                    ErrorCode.SYS_BAD_REQUEST, "金额要大于 0、不超过 " + max.toPlainString() + " 元，最多两位小数");
        }
        String note = remark == null || remark.isBlank() ? null : remark.trim();
        BizException.check(note == null || note.length() <= 100, ErrorCode.SYS_BAD_REQUEST, "备注不超过 100 字");
        LocalDateTime now = LocalDateTime.now(clock);
        String batchNo = ids.dated("DB", 5);
        String companyName = jdbc.queryForObject("SELECT COALESCE(NULLIF(short_name, ''), name) FROM company WHERE company_id = ?",
                String.class, p.companyId());
        int paid = 0;
        BigDecimal total = BigDecimal.ZERO;
        List<PaySkip> skipped = new ArrayList<>();
        for (PayItem it : items) {
            List<Map<String, Object>> es = jdbc.queryForList("SELECT project_id, user_id, start_date, end_date FROM employment "
                    + "WHERE employment_id = ? AND company_id = ? FOR UPDATE", it.employmentId(), p.companyId());
            BizException.check(!es.isEmpty(), ErrorCode.SYS_NOT_FOUND);
            Map<String, Object> e = es.get(0);
            scope.checkProject(p, (String) e.get("project_id"));
            LocalDate start = ((Date) e.get("start_date")).toLocalDate();
            LocalDate end = e.get("end_date") == null ? null : ((Date) e.get("end_date")).toLocalDate();
            String reason = null;
            if (date.isBefore(start)) {
                reason = "这天还没入职";
            } else if (end != null && date.isAfter(end)) {
                reason = "这天已经离职";
            } else {
                List<String> abs = jdbc.queryForList("SELECT absence_type FROM duty_absence WHERE employment_id = ? AND absence_date = ?",
                        String.class, it.employmentId(), date);
                if (!abs.isEmpty()) {
                    reason = "ABSENT".equals(abs.get(0)) ? "这天标了旷工" : "这天标了请假";
                } else if (jdbc.queryForObject("SELECT COUNT(*) FROM daily_pay WHERE employment_id = ? AND work_date = ? AND active_flag = 1",
                        Integer.class, it.employmentId(), date) > 0) {
                    reason = "这天已经登记过";
                }
            }
            if (reason != null) {
                skipped.add(new PaySkip(it.employmentId(), reason));
                continue;
            }
            BigDecimal amount = it.amount().setScale(2, RoundingMode.UNNECESSARY);
            String payId = ids.dated("DP", 6);
            jdbc.update("INSERT INTO daily_pay (pay_id, company_id, project_id, employment_id, user_id, work_date, amount, remark, status, "
                            + "active_flag, batch_no, created_by, created_at) VALUES (?,?,?,?,?,?,?,?,'PAID',1,?,?,?)",
                    payId, p.companyId(), e.get("project_id"), it.employmentId(), e.get("user_id"), date, amount, note, batchNo,
                    p.subjectId(), now);
            outbox.publish("SEEKER_NOTICE", "DAILY_PAY", payId, Map.of("userId", e.get("user_id"),
                    "content", companyName + "登记了你 " + md(date) + " 的日结工钱 " + amount.stripTrailingZeros().toPlainString()
                            + " 元。没收到钱或金额不对，请尽快找驻场老师核对。",
                    "link", "/payslips"));
            paid++;
            total = total.add(amount);
        }
        if (paid > 0) {
            audit.log("DAILY_PAY_BATCH", "DAILY_PAY", batchNo, Map.of("date", date.toString(), "people", paid,
                    "total", total.toPlainString(), "skipped", skipped.size()));
        }
        return new PayBatchResult(paid, total, skipped);
    }

    public static final int PAY_RECORDS_MAX_DAYS = 92;

    /** 日结台账：按工钱日期查一段时间内的全部登记（含已撤销），最长 92 天。 */
    public List<PayRecord> payRecords(AuthPrincipal p, LocalDate from, LocalDate to) {
        requireStaff(p);
        LocalDate today = today();
        LocalDate t = to == null ? today : to;
        LocalDate f = from == null ? t.withDayOfMonth(1) : from;
        BizException.check(!f.isAfter(t) && java.time.temporal.ChronoUnit.DAYS.between(f, t) < PAY_RECORDS_MAX_DAYS,
                ErrorCode.SYS_BAD_REQUEST, "查询时间段最长 " + PAY_RECORDS_MAX_DAYS + " 天");
        List<Object> args = new ArrayList<>(List.of(p.companyId(), f, t));
        String in = projectFilter(p, "dp.project_id", args);
        if (in == null) {
            return List.of();
        }
        boolean site = p.hasRole(ActorRole.SITE.name());
        LocalDateTime now = LocalDateTime.now(clock);
        return jdbc.query("SELECT dp.pay_id, dp.work_date, dp.employment_id, u.real_name_enc, e.employee_no, dp.project_id, pr.name, j.title, "
                + "dp.amount, dp.remark, dp.status, m.name, dp.created_at, v.name, dp.voided_at, dp.void_reason "
                + "FROM daily_pay dp JOIN employment e ON e.employment_id = dp.employment_id JOIN `user` u ON u.user_id = dp.user_id "
                + "JOIN project pr ON pr.project_id = dp.project_id LEFT JOIN job j ON j.job_id = e.job_id "
                + "LEFT JOIN member m ON m.member_id = dp.created_by LEFT JOIN member v ON v.member_id = dp.voided_by "
                + "WHERE dp.company_id = ? AND dp.work_date BETWEEN ? AND ?" + in
                + " ORDER BY dp.work_date DESC, pr.name, e.employee_no, dp.created_at DESC LIMIT 5000", (rs, i) -> {
            LocalDateTime created = rs.getTimestamp(13).toLocalDateTime();
            Timestamp voided = rs.getTimestamp(15);
            String status = rs.getString(11);
            return new PayRecord(rs.getString(1), rs.getDate(2).toLocalDate(), rs.getString(3), name(rs.getString(4), site),
                    rs.getString(5), rs.getString(6), rs.getString(7), rs.getString(8), rs.getBigDecimal(9), rs.getString(10), status,
                    rs.getString(12), created, rs.getString(14), voided == null ? null : voided.toLocalDateTime(), rs.getString(16),
                    "PAID".equals(status) && canVoid(created, now));
        }, args.toArray());
    }

    /** 登记错了撤销：登记后 24 小时内，驻场 / 项目经理都可以撤；撤销后这天可以重新登记。 */
    @Transactional
    public void voidPay(AuthPrincipal p, String payId, String reason) {
        requireStaff(p);
        BizException.check(reason != null && !reason.isBlank() && reason.trim().length() <= 100, ErrorCode.SYS_BAD_REQUEST,
                "请写明撤销原因（100 字以内）");
        List<Map<String, Object>> rows = jdbc.queryForList("SELECT project_id, user_id, work_date, amount, status, created_at FROM daily_pay "
                + "WHERE pay_id = ? AND company_id = ? FOR UPDATE", payId, p.companyId());
        BizException.check(!rows.isEmpty(), ErrorCode.SYS_NOT_FOUND);
        Map<String, Object> r = rows.get(0);
        scope.checkProject(p, (String) r.get("project_id"));
        BizException.check("PAID".equals(r.get("status")), ErrorCode.SYS_CONFLICT, "这笔已经撤销过了");
        LocalDateTime now = LocalDateTime.now(clock);
        BizException.check(canVoid(toTime(r.get("created_at")), now), ErrorCode.SYS_BAD_REQUEST,
                "登记超过 24 小时不能撤销，金额有问题请联系项目经理线下处理");
        jdbc.update("UPDATE daily_pay SET status = 'VOIDED', active_flag = NULL, voided_by = ?, voided_at = ?, void_reason = ? WHERE pay_id = ?",
                p.subjectId(), now, reason.trim(), payId);
        LocalDate workDate = ((Date) r.get("work_date")).toLocalDate();
        outbox.publish("SEEKER_NOTICE", "DAILY_PAY", payId, Map.of("userId", r.get("user_id"),
                "content", md(workDate) + " 的日结工钱登记（" + ((BigDecimal) r.get("amount")).stripTrailingZeros().toPlainString()
                        + " 元）已撤销，原因：" + reason.trim() + "。有疑问请找驻场老师。",
                "link", "/payslips"));
        audit.log("DAILY_PAY_VOID", "DAILY_PAY", payId, Map.of("reason", reason.trim()));
    }

    /** 求职者：最近 90 天的日结记录（含已撤销的，方便对账）。 */
    public List<MyPay> mine(String userId) {
        return jdbc.query("SELECT dp.pay_id, dp.work_date, dp.amount, COALESCE(NULLIF(c.short_name, ''), c.name), pr.name, dp.status, dp.created_at "
                + "FROM daily_pay dp JOIN company c ON c.company_id = dp.company_id JOIN project pr ON pr.project_id = dp.project_id "
                + "WHERE dp.user_id = ? AND dp.work_date >= ? ORDER BY dp.work_date DESC, dp.created_at DESC LIMIT 200",
                (rs, i) -> new MyPay(rs.getString(1), rs.getDate(2).toLocalDate(), rs.getBigDecimal(3), rs.getString(4), rs.getString(5),
                        rs.getString(6), rs.getTimestamp(7).toLocalDateTime()), userId, today().minusDays(90));
    }

    // ------------------------------------------------------------------ 内部

    private static void requireStaff(AuthPrincipal p) {
        BizException.check(p.hasAnyRole(ActorRole.SITE.name(), ActorRole.PM.name()), ErrorCode.LC_ACTOR_NOT_ALLOWED);
    }

    private void checkPayDate(LocalDate d, LocalDate today) {
        BizException.check(!d.isAfter(today) && !d.isBefore(today.minusDays(DAILY_PAY_BACK_DAYS)), ErrorCode.SYS_BAD_REQUEST,
                "只能登记今天和前 " + DAILY_PAY_BACK_DAYS + " 天的工钱");
    }

    private static boolean canVoid(LocalDateTime createdAt, LocalDateTime now) {
        return !createdAt.isBefore(now.minusHours(24));
    }

    /** 追加「只看我负责的项目」条件；一个项目都没有时返回 null */
    private String projectFilter(AuthPrincipal p, String column, List<Object> args) {
        DataScope.Scope s = scope.of(p);
        if (s.all()) {
            return "";
        }
        if (s.projectIds().isEmpty()) {
            return null;
        }
        args.addAll(s.projectIds());
        return " AND " + column + " IN (" + marks(s.projectIds().size()) + ")";
    }

    private static String marks(int n) {
        return String.join(",", Collections.nCopies(n, "?"));
    }

    private String name(Object enc, boolean full) {
        if (enc == null) {
            return "未实名";
        }
        String n = cipher.decrypt((String) enc);
        return full ? n : Masks.name(n);
    }

    private static LocalDateTime toTime(Object v) {
        return v instanceof LocalDateTime t ? t : ((Timestamp) v).toLocalDateTime();
    }

    private static String md(LocalDate d) {
        return d.getMonthValue() + " 月 " + d.getDayOfMonth() + " 日";
    }

    private LocalDate today() {
        return LocalDate.now(clock.withZone(Constants.ZONE));
    }
}
