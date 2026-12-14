-- D-67：每周在岗确认（驻场一键确认本周全部在岗）；D-68：日结发放登记（批量选人、填金额、提交）。
-- 依据《求职端与驻场端开发约束指令》§三.2 / §三.3。两项都只做登记留痕：不改在岗日算法（D-27），平台不代发工资（D-28）。

CREATE TABLE duty_week_confirm (
    id             BIGINT      NOT NULL AUTO_INCREMENT PRIMARY KEY,
    company_id     VARCHAR(32) NOT NULL,
    project_id     VARCHAR(32) NOT NULL,
    week_start     DATE        NOT NULL COMMENT '周一',
    headcount      INT         NOT NULL COMMENT '确认时这一周在职的人数',
    absence_people INT         NOT NULL DEFAULT 0 COMMENT '其中这一周有请假 / 旷工的人数',
    absence_days   INT         NOT NULL DEFAULT 0 COMMENT '这一周请假 / 旷工合计人天',
    confirmed_by   VARCHAR(32) NOT NULL,
    confirmed_at   DATETIME(3) NOT NULL,
    UNIQUE KEY uk_week_project (project_id, week_start),
    KEY idx_dwc_company_week (company_id, week_start)
) COMMENT 'D-67：每周在岗确认。确认 = 除了已标请假 / 旷工的，这一周其余人都在岗';

CREATE TABLE daily_pay (
    pay_id        VARCHAR(32)   NOT NULL PRIMARY KEY,
    company_id    VARCHAR(32)   NOT NULL,
    project_id    VARCHAR(32)   NOT NULL,
    employment_id VARCHAR(32)   NOT NULL,
    user_id       VARCHAR(32)   NOT NULL,
    work_date     DATE          NOT NULL COMMENT '这笔钱是哪一天的工钱',
    amount        DECIMAL(10,2) NOT NULL,
    remark        VARCHAR(100)  NULL,
    status        VARCHAR(16)   NOT NULL DEFAULT 'PAID' COMMENT 'PAID 已登记发放 / VOIDED 已撤销',
    active_flag   TINYINT       NULL DEFAULT 1 COMMENT '有效记录 = 1，撤销后置空；同一人同一天只能有一条有效记录',
    batch_no      VARCHAR(32)   NOT NULL,
    created_by    VARCHAR(32)   NOT NULL,
    created_at    DATETIME(3)   NOT NULL,
    voided_by     VARCHAR(32)   NULL,
    voided_at     DATETIME(3)   NULL,
    void_reason   VARCHAR(100)  NULL,
    UNIQUE KEY uk_daily_pay_day (employment_id, work_date, active_flag),
    KEY idx_dp_company_date (company_id, work_date),
    KEY idx_dp_user (user_id, work_date)
) COMMENT 'D-68：日结发放登记（线下已发的工钱记一笔，本人可查）';

INSERT INTO sys_param (param_key, param_value, value_type, description) VALUES
('daily_pay.max_amount', '2000', 'INT', '日结发放登记：单人单日金额上限（元）');
