-- D-72：匹配结果页「这个不合适」反馈。求职者对某个推荐岗位说不合适并选原因；
-- 这次结果里不再显示它，之后一段时间内重新匹配也不再推它。原因汇总给运营看题库和岗位标签准不准。
CREATE TABLE match_feedback (
    id          BIGINT      NOT NULL AUTO_INCREMENT PRIMARY KEY,
    user_id     VARCHAR(32) NOT NULL,
    session_id  VARCHAR(32) NOT NULL COMMENT '在哪次匹配结果里点的',
    job_id      VARCHAR(32) NOT NULL,
    company_id  VARCHAR(32) NOT NULL COMMENT '岗位所属公司（统计用）',
    reason      VARCHAR(16) NOT NULL COMMENT 'SALARY_LOW 工资低 / TOO_FAR 太远 / JOB_TYPE 不想干这个活 / SHIFT 班次不合适 / OTHER 其他',
    created_at  DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    UNIQUE KEY uk_mf_session_job (session_id, job_id),
    KEY idx_mf_user (user_id, created_at),
    KEY idx_mf_job (job_id, created_at)
) COMMENT 'D-72：求职者对推荐岗位的「不合适」反馈';

INSERT INTO sys_param (param_key, param_value, value_type, description) VALUES
('matching.feedback_exclude_days', '30', 'INT', 'D-72 求职者说不合适的岗位，多少天内重新匹配不再推给他');
