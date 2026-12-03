-- D-65 AI 问薪整改（依据《AI问薪板块整改意见 1.1》）：题库 v3「问事实不问福利」+ 打分规则 v2 + 岗位结构化标签。
-- 题库 v1 / v2 归档保留：旧匹配会话的答案 / 画像按旧结构照常读取（MatchProfile 带 profileVersion，旧结构走兼容记录）。

-- ---------------------------------------------------------------- 1. 题库表结构
-- 一个大题可以拆成几行小题（group_no 相同）；追问是否出现由 config.showIf 决定。
ALTER TABLE quiz_question
    ADD COLUMN group_no TINYINT NOT NULL DEFAULT 0 COMMENT '大题号（1–7）；同一大题下可以有多行小题' AFTER seq,
    MODIFY COLUMN question_type VARCHAR(16) NOT NULL
        COMMENT 'JUDGE 判断题 / CHOICE 单选 / NUMBER 数字 / MATRIX 矩阵 / MULTI 多选 / AREA 省市区选择',
    MODIFY COLUMN config JSON NULL
        COMMENT '题型参数：NUMBER {min,max,unit} / MATRIX {followUp,followUpOptions[{code,label}]} / MULTI {maxPick,exclusive[],dynamic} / 通用 showIf {field,codes[],notCodes[]}';

-- 旧版本每行就是一个大题
UPDATE quiz_question SET group_no = seq;

-- ---------------------------------------------------------------- 2. 题库 v3
-- 版本号取当前最大值 + 1（平台可能已经建过草稿，避免主键冲突）
SET @v3 = (SELECT COALESCE(MAX(version_id), 0) + 1 FROM quiz_version);

-- 同一时间只能有一个生效版本（uk_quiz_one_active）：先归档，再插入新的生效版本
UPDATE quiz_version SET status = 'ARCHIVED' WHERE status = 'ACTIVE';

INSERT INTO quiz_version (version_id, name, status, published_by, published_at) VALUES
(@v3, 'v3.0 问事实不问福利', 'ACTIVE', 'SYSTEM', CURRENT_TIMESTAMP(3));

-- 说明：
-- · 第 1 题两个小题的工种选项由服务端按「当前有在招岗位的工种」动态生成（config.dynamic = JOB_TAGS），
--   库里只存排在最后的固定选项（其他 / 都没做过 / 没有）。
-- · 工资两题选项的 min / max 是该档的到手区间（元 / 月），只用于匹配，不向企业侧展示底线金额。
-- · 第 5 题六行固定为 DAY / NIGHT / STAND / SIT / OVERTIME / PHYSICAL，「看情况」的追问是四个固定选项，不让用户打字。
INSERT INTO quiz_question (version_id, seq, group_no, question_type, stem, hint, profile_field, match_role, options, config) VALUES
(@v3, 1, 1, 'MULTI', '你最近做过哪些工作？最多选3个。', NULL, 'job_history', 'SOFT_WEIGHT',
 '[{"code":"OTHER","label":"其他","value":"OTHER"},{"code":"NONE_DONE","label":"都没做过","value":"NONE_DONE"}]',
 '{"maxPick":3,"exclusive":["NONE_DONE"],"dynamic":"JOB_TAGS"}'),
(@v3, 2, 1, 'MULTI', '有没有你绝对不想做的工作？', NULL, 'job_reject', 'HARD_FILTER',
 '[{"code":"OTHER","label":"其他","value":"OTHER"},{"code":"NONE","label":"没有","value":"NONE"}]',
 '{"exclusive":["NONE"],"dynamic":"JOB_TAGS","showIf":{"field":"job_history","notCodes":["NONE_DONE"]}}'),
(@v3, 3, 2, 'CHOICE', '你上一份工作每月到手大概多少？', NULL, 'last_salary', 'SOFT_WEIGHT',
 '[{"code":"BELOW_4000","label":"4000以下","value":"BELOW_4000","min":0,"max":3999},{"code":"R4000_5000","label":"4000—5000","value":"R4000_5000","min":4000,"max":5000},{"code":"R5000_6000","label":"5000—6000","value":"R5000_6000","min":5001,"max":6000},{"code":"R6000_8000","label":"6000—8000","value":"R6000_8000","min":6001,"max":8000},{"code":"R8000_10000","label":"8000—10000","value":"R8000_10000","min":8001,"max":10000},{"code":"ABOVE_10000","label":"10000以上","value":"ABOVE_10000","min":10001,"max":99999},{"code":"UNKNOWN","label":"没做过/不确定","value":"UNKNOWN"}]',
 NULL),
(@v3, 4, 2, 'CHOICE', '下一份工作每月至少到手多少你才考虑？', NULL, 'salary_floor', 'SOFT_WEIGHT',
 '[{"code":"BELOW_4000","label":"4000以下","value":"BELOW_4000","min":0,"max":3999},{"code":"R4000_5000","label":"4000—5000","value":"R4000_5000","min":4000,"max":5000},{"code":"R5000_6000","label":"5000—6000","value":"R5000_6000","min":5001,"max":6000},{"code":"R6000_8000","label":"6000—8000","value":"R6000_8000","min":6001,"max":8000},{"code":"R8000_10000","label":"8000—10000","value":"R8000_10000","min":8001,"max":10000},{"code":"ABOVE_10000","label":"10000以上","value":"ABOVE_10000","min":10001,"max":99999},{"code":"UNKNOWN","label":"不确定","value":"UNKNOWN"}]',
 NULL),
(@v3, 5, 3, 'AREA', '你现在住哪个区/镇？', '选到区县；镇、街道可以不填', 'current_area', 'SOFT_WEIGHT',
 '[]', NULL),
(@v3, 6, 3, 'CHOICE', '上班最远能接受多久？', NULL, 'commute', 'SOFT_WEIGHT',
 '[{"code":"WITHIN_30MIN","label":"30分钟内","value":"WITHIN_30MIN"},{"code":"WITHIN_60MIN","label":"60分钟内","value":"WITHIN_60MIN"},{"code":"DORM","label":"能住宿舍","value":"DORM"},{"code":"FLEXIBLE","label":"看情况/不确定","value":"FLEXIBLE"}]',
 NULL),
(@v3, 7, 3, 'CHOICE', '什么情况下可以？', NULL, 'commute_cond', 'SOFT_WEIGHT',
 '[{"code":"FARTHER","label":"通勤再远一点","value":"FARTHER"},{"code":"DORM","label":"可以住宿舍","value":"DORM"},{"code":"RELOCATE","label":"可以外派","value":"RELOCATE"},{"code":"UNCLEAR","label":"说不清","value":"UNCLEAR"}]',
 '{"showIf":{"field":"commute","codes":["FLEXIBLE"]}}'),
(@v3, 8, 3, 'CHOICE', '最远能到哪？', NULL, 'relocate', 'HARD_FILTER',
 '[{"code":"SAME_CITY","label":"同市","value":"SAME_CITY"},{"code":"SAME_PROVINCE","label":"省内","value":"SAME_PROVINCE"},{"code":"OTHER_PROVINCE","label":"外省","value":"OTHER_PROVINCE"},{"code":"UNSURE","label":"说不清","value":"UNSURE"}]',
 '{"showIf":{"field":"commute_cond","codes":["RELOCATE"]}}'),
(@v3, 9, 4, 'NUMBER', '你今年多大？', NULL, 'age', 'HARD_FILTER',
 '[]', '{"min":18,"max":60,"unit":"岁"}'),
(@v3, 10, 5, 'MATRIX', '下面这些工作条件你能接受吗？', '每一行选一个', 'work_conditions', 'HARD_FILTER',
 '[{"code":"DAY","label":"白班","value":"DAY"},{"code":"NIGHT","label":"夜班/两班倒","value":"NIGHT"},{"code":"STAND","label":"站班","value":"STAND"},{"code":"SIT","label":"坐班","value":"SIT"},{"code":"OVERTIME","label":"每天加班2小时/周末加班","value":"OVERTIME"},{"code":"PHYSICAL","label":"体力活/搬重物","value":"PHYSICAL"}]',
 '{"followUp":"什么情况下可以？","followUpOptions":[{"code":"SUBSIDY_BETTER","label":"补贴高一点"},{"code":"OCCASIONALLY_OK","label":"偶尔可以"},{"code":"COMP_TIME","label":"有调休"},{"code":"UNCLEAR","label":"说不清"}]}'),
(@v3, 11, 6, 'CHOICE', '上班后你打算住哪儿？', NULL, 'living_plan', 'SOFT_WEIGHT',
 '[{"code":"HOME","label":"住家里/亲戚家，每天通勤","value":"HOME"},{"code":"DORM","label":"住厂里宿舍","value":"DORM"},{"code":"RENT","label":"自己租房","value":"RENT"},{"code":"UNSURE","label":"还没想好/看岗位","value":"UNSURE"}]',
 NULL),
(@v3, 12, 7, 'CHOICE', '你最快什么时候能到岗？', NULL, 'available_time', 'HARD_FILTER',
 '[{"code":"ANYTIME","label":"随时可以","value":"ANYTIME"},{"code":"WITHIN_WEEK","label":"一周内","value":"WITHIN_WEEK"},{"code":"WITHIN_MONTH","label":"一个月内","value":"WITHIN_MONTH"},{"code":"UNSURE","label":"还不确定","value":"UNSURE"}]',
 NULL);

-- ---------------------------------------------------------------- 3. 岗位结构化标签
-- 建岗 / 编辑时由 JobService 校验必填（缺一项不能提交审核）；列本身可空，便于给出明确的中文提示。
ALTER TABLE job
    ADD COLUMN job_tags          JSON        NULL COMMENT '工种标签数组（JobType 编码，至少 1 个；第一个同时写入 job_type）' AFTER job_type,
    ADD COLUMN stand_type        VARCHAR(16) NULL COMMENT 'STAND / SIT / MIXED' AFTER shift_type,
    ADD COLUMN physical_level    VARCHAR(16) NULL COMMENT 'LOW / MEDIUM / HIGH' AFTER stand_type,
    ADD COLUMN overtime_req      VARCHAR(16) NULL COMMENT 'NONE / OCCASIONAL / DAILY_2H / WEEKEND / HIGH' AFTER physical_level,
    ADD COLUMN dorm_type         VARCHAR(16) NULL COMMENT 'NONE / PROVIDED_FREE / PROVIDED_PAID / SUBSIDY / UNKNOWN；dorm_provided 由它推出' AFTER dorm_provided,
    ADD COLUMN meal_type         VARCHAR(16) NULL COMMENT 'NONE / FREE_MEAL / MEAL_SUBSIDY / CANTEEN / UNKNOWN；meal_provided 由它推出' AFTER meal_provided,
    ADD COLUMN latest_arrival    VARCHAR(16) NULL COMMENT '最晚到岗要求：ANYTIME / WITHIN_WEEK / WITHIN_MONTH / FLEXIBLE' AFTER age_max,
    ADD COLUMN newbie_friendly   TINYINT(1)  NULL COMMENT '是否新手友好' AFTER latest_arrival,
    ADD COLUMN training_provided TINYINT(1)  NULL COMMENT '是否提供培训' AFTER newbie_friendly,
    ADD COLUMN pay_frequency     VARCHAR(16) NULL COMMENT '发薪方式：DAILY / WEEKLY / MONTHLY / MIXED' AFTER salary_max,
    ADD COLUMN salary_structure  JSON        NULL COMMENT '薪资结构数组：BASE / PIECE / OVERTIME / NIGHT_ALLOWANCE / PERFORMANCE / ATTENDANCE' AFTER pay_frequency;

-- 已有岗位按现有字段补默认值，不下架（长白班按「白班 + 每天加班」处理）；updated_at 保持原值
UPDATE job SET
    job_tags          = JSON_ARRAY(job_type),
    stand_type        = 'MIXED',
    physical_level    = 'MEDIUM',
    overtime_req      = IF(shift_type = 'LONG_DAY', 'DAILY_2H', 'OCCASIONAL'),
    dorm_type         = IF(dorm_provided = 1, 'PROVIDED_FREE', 'NONE'),
    meal_type         = IF(meal_provided = 1, 'FREE_MEAL', 'NONE'),
    latest_arrival    = 'FLEXIBLE',
    newbie_friendly   = IF(min_work_years = 0, 1, 0),
    training_provided = 0,
    pay_frequency     = 'MONTHLY',
    salary_structure  = JSON_ARRAY(),
    updated_at        = updated_at;

-- ---------------------------------------------------------------- 4. 匹配快照
ALTER TABLE match_session
    ADD COLUMN default_flags JSON NULL COMMENT '本次画像用到的默认策略标记数组（D-65）' AFTER profile_version;

ALTER TABLE match_result
    MODIFY COLUMN reason_text VARCHAR(500) NULL COMMENT '推荐理由',
    ADD COLUMN match_level   VARCHAR(8) NULL COMMENT 'HIGH / MEDIUM / LOW：求职者只看到三档，不看数字' AFTER match_score,
    ADD COLUMN risks         JSON       NULL COMMENT '风险提示（字符串数组）' AFTER reason_text,
    ADD COLUMN default_notes JSON       NULL COMMENT '本条结果涉及的默认策略说明（字符串数组）' AFTER risks;

-- ---------------------------------------------------------------- 5. 引擎参数：打分规则 v2
-- 以当前生效版本为底（保留平台调过的挂岗衰减 / 诚信折扣等岗位权重参数，JobWeightTask 仍在用），
-- 换掉六项权重、展示线，新增同项目上限、三档分界、运营微调分值。
SET @e2 = (SELECT COALESCE(MAX(version_id), 0) + 1 FROM engine_config);
SET @base = (SELECT CAST(config AS CHAR) FROM engine_config WHERE status = 'ACTIVE' LIMIT 1);
SET @base = COALESCE(@base, '{
  "distanceScore": [{"maxKm": 10, "score": 100}, {"maxKm": 30, "score": 80}, {"maxKm": 60, "score": 50}, {"maxKm": null, "score": 20}],
  "decay": [{"maxDays": 7, "factor": 1.0}, {"maxDays": 14, "factor": 0.8}, {"maxDays": 30, "factor": 0.5}, {"maxDays": 60, "factor": 0.2}, {"maxDays": null, "factor": 0.0}],
  "lowConversion": {"minPostedDays": 15, "maxConversionRate": 0.10, "factor": 0.5},
  "combineDecayAndConversion": "MIN",
  "resetDecayOnHire": true,
  "credit": [{"minScore": 60, "factor": 1.0}, {"minScore": 30, "factor": 0.2}, {"minScore": 0, "factor": 0.0}],
  "penalty": {"level2": 0.5, "level3": 0.0},
  "quota": {"lowRemaining": 2, "factor": 0.6},
  "newJobBoost": {"maxDays": 3, "factor": 1.15},
  "maxPerCompanyPublic": 2
}');

UPDATE engine_config SET status = 'ARCHIVED' WHERE status = 'ACTIVE';

INSERT INTO engine_config (version_id, status, config, published_by, published_at) VALUES
(@e2, 'ACTIVE', JSON_SET(@base,
    '$.factorWeights', CAST('{"salary": 30, "jobType": 20, "commute": 15, "conditions": 15, "living": 10, "arrival": 10}' AS JSON),
    '$.displayThreshold', 60,
    '$.resultCount', 3,
    '$.maxPerProject', 2,
    '$.levelHigh', 85,
    '$.levelMedium', 70,
    '$.adjust', CAST('{"maxTotal": 5, "lowQuotaMax": 3, "lowQuotaBonus": 2, "longPostDays": 30, "longPostBonus": 1, "highCreditMin": 90, "highCreditBonus": 1, "lowCreditBelow": 60, "lowCreditPenalty": 2, "creditBlockBelow": 30, "noComplaintBonus": 1, "complaintPenalty": 1, "complaintBlockAt": 3}' AS JSON)
 ), 'SYSTEM', CURRENT_TIMESTAMP(3));
