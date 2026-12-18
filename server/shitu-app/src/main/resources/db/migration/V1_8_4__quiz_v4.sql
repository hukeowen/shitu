-- D-79（依据《12.16 最新待优化长提示词》）：题库 v4 + 没匹配到岗位时的原因诊断。
-- 题库 v3 归档保留：旧匹配会话的答案 / 画像照常读取（画像结构没变，只多了一个可空的 health）。

-- ---------------------------------------------------------------- 1. 没匹配到的原因诊断
ALTER TABLE match_session
    ADD COLUMN diagnosis JSON NULL COMMENT '没匹配到岗位时的原因诊断（NoMatchDiagnosis：cause / relaxField / 各过滤原因数量）；匹配到了为 NULL。只给平台看';

-- ---------------------------------------------------------------- 2. 题库 v4
SET @v4 = (SELECT COALESCE(MAX(version_id), 0) + 1 FROM quiz_version);

UPDATE quiz_version SET status = 'ARCHIVED' WHERE status = 'ACTIVE';

INSERT INTO quiz_version (version_id, name, status, published_by, published_at) VALUES
(@v4, 'v4.0 每题最多四个选项', 'ACTIVE', 'SYSTEM', CURRENT_TIMESTAMP(3));

-- 说明（行号与 v3 保持一致，仍是 7 个大题）：
-- · 第 1 题不再按在招岗位动态列十几个工种，改成三个互不交叉的大类（GRP_LINE / GRP_SKILLED / GRP_OTHER，
--   服务端展开成具体工种后照旧打分）+「都没做过」；追问「绝对不想做的」同样三类 +「没有」。
-- · 工资两题压成三档 +「不确定」。min / max 是该档的到手区间（元 / 月），只用于匹配。
-- · 第 3 题通勤去掉「30分钟内」；区域只选省 / 市 / 区县，页面不再让填镇街。
-- · 第 4 题改问出生年月（config.input = BIRTH_YM），页面换算成年龄提交，库里只留年龄。
-- · 第 5 题只留四行：两班倒 / 站班 / 加班 / 体力活。
-- · 第 6 题由「上班后住哪儿」换成「身体情况」：只问能不能正常干活，不问病名；不参与过滤和打分。
-- · 第 7 题「随时可以」改叫「三天内」（编码不变）。
INSERT INTO quiz_question (version_id, seq, group_no, question_type, stem, hint, profile_field, match_role, options, config) VALUES
(@v4, 1, 1, 'MULTI', '你最近做过哪些工作？', '可以多选', 'job_history', 'SOFT_WEIGHT',
 '[{"code":"GRP_LINE","label":"流水线普工","sub":"电子厂、食品厂、服装厂、包装等","value":"GRP_LINE"},{"code":"GRP_SKILLED","label":"带一点技术的工种","sub":"机械操作、质检、叉车、装修等","value":"GRP_SKILLED"},{"code":"GRP_OTHER","label":"其他","sub":"物流分拣、餐饮、保洁、保安等","value":"GRP_OTHER"},{"code":"NONE_DONE","label":"都没做过","value":"NONE_DONE"}]',
 '{"exclusive":["NONE_DONE"]}'),
(@v4, 2, 1, 'MULTI', '有没有你绝对不想做的工作？', '可以多选', 'job_reject', 'HARD_FILTER',
 '[{"code":"GRP_LINE","label":"流水线普工","sub":"电子厂、食品厂、服装厂、包装等","value":"GRP_LINE"},{"code":"GRP_SKILLED","label":"带一点技术的工种","sub":"机械操作、质检、叉车、装修等","value":"GRP_SKILLED"},{"code":"GRP_OTHER","label":"其他","sub":"物流分拣、餐饮、保洁、保安等","value":"GRP_OTHER"},{"code":"NONE","label":"没有","value":"NONE"}]',
 '{"exclusive":["NONE"],"showIf":{"field":"job_history","notCodes":["NONE_DONE"]}}'),
(@v4, 3, 2, 'CHOICE', '你上一份工作每月到手大概多少？', NULL, 'last_salary', 'SOFT_WEIGHT',
 '[{"code":"BELOW_5000","label":"5000以下","value":"BELOW_5000","min":0,"max":4999},{"code":"R5000_7000","label":"5000—7000","value":"R5000_7000","min":5000,"max":7000},{"code":"ABOVE_7000","label":"7000以上","value":"ABOVE_7000","min":7001,"max":99999},{"code":"UNKNOWN","label":"没做过/不确定","value":"UNKNOWN"}]',
 NULL),
(@v4, 4, 2, 'CHOICE', '下一份工作每月至少到手多少你才考虑？', NULL, 'salary_floor', 'SOFT_WEIGHT',
 '[{"code":"BELOW_5000","label":"5000以下也可以","value":"BELOW_5000","min":0,"max":4999},{"code":"R5000_7000","label":"至少5000","value":"R5000_7000","min":5000,"max":7000},{"code":"ABOVE_7000","label":"至少7000","value":"ABOVE_7000","min":7001,"max":99999},{"code":"UNKNOWN","label":"不确定","value":"UNKNOWN"}]',
 NULL),
(@v4, 5, 3, 'AREA', '你现在住在哪里？', '选到区 / 县，比如四川省成都市成华区', 'current_area', 'SOFT_WEIGHT',
 '[]', NULL),
(@v4, 6, 3, 'CHOICE', '上班最远能接受多久？', NULL, 'commute', 'SOFT_WEIGHT',
 '[{"code":"WITHIN_60MIN","label":"60分钟内","value":"WITHIN_60MIN"},{"code":"DORM","label":"能住宿舍","value":"DORM"},{"code":"FLEXIBLE","label":"看情况/不确定","value":"FLEXIBLE"}]',
 NULL),
(@v4, 7, 3, 'CHOICE', '什么情况下可以？', NULL, 'commute_cond', 'SOFT_WEIGHT',
 '[{"code":"FARTHER","label":"路程再远一点","value":"FARTHER"},{"code":"DORM","label":"可以住宿舍","value":"DORM"},{"code":"RELOCATE","label":"可以去外地","value":"RELOCATE"},{"code":"UNCLEAR","label":"说不清","value":"UNCLEAR"}]',
 '{"showIf":{"field":"commute","codes":["FLEXIBLE"]}}'),
(@v4, 8, 3, 'CHOICE', '最远能到哪？', NULL, 'relocate', 'HARD_FILTER',
 '[{"code":"SAME_CITY","label":"同市","value":"SAME_CITY"},{"code":"SAME_PROVINCE","label":"省内","value":"SAME_PROVINCE"},{"code":"OTHER_PROVINCE","label":"外省","value":"OTHER_PROVINCE"},{"code":"UNSURE","label":"说不清","value":"UNSURE"}]',
 '{"showIf":{"field":"commute_cond","codes":["RELOCATE"]}}'),
(@v4, 9, 4, 'NUMBER', '你的生日是什么时候？', '选出生的年和月', 'age', 'HARD_FILTER',
 '[]', '{"min":18,"max":60,"unit":"岁","input":"BIRTH_YM"}'),
(@v4, 10, 5, 'MATRIX', '下面这些工作条件你能接受吗？', '每一行选一个', 'work_conditions', 'HARD_FILTER',
 '[{"code":"NIGHT","label":"两班倒","value":"NIGHT"},{"code":"STAND","label":"站班","value":"STAND"},{"code":"OVERTIME","label":"平时加班或周末加班","value":"OVERTIME"},{"code":"PHYSICAL","label":"体力活或搬重物","value":"PHYSICAL"}]',
 '{"followUp":"什么情况下可以？","followUpOptions":[{"code":"SUBSIDY_BETTER","label":"补贴高一点"},{"code":"OCCASIONALLY_OK","label":"偶尔可以"},{"code":"COMP_TIME","label":"有调休"},{"code":"UNCLEAR","label":"说不清"}]}'),
(@v4, 11, 6, 'CHOICE', '你现在的身体情况，能正常上班吗？', '只用来帮你避开干不了的活，对接你的招聘老师能看到这一条', 'health', 'SOFT_WEIGHT',
 '[{"code":"GOOD","label":"身体好，能正常上班","value":"GOOD"},{"code":"MINOR","label":"有点小毛病，不影响干活","value":"MINOR"},{"code":"LIMITED","label":"有旧伤或慢性病，有些活干不了","value":"LIMITED"},{"code":"TALK","label":"不方便在这里说，想和招聘老师聊","value":"TALK"}]',
 NULL),
(@v4, 12, 7, 'CHOICE', '你最快什么时候能到岗？', NULL, 'available_time', 'HARD_FILTER',
 '[{"code":"ANYTIME","label":"三天内","value":"ANYTIME"},{"code":"WITHIN_WEEK","label":"一周内","value":"WITHIN_WEEK"},{"code":"WITHIN_MONTH","label":"一个月内","value":"WITHIN_MONTH"},{"code":"UNSURE","label":"还不确定","value":"UNSURE"}]',
 NULL);
