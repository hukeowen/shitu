-- D-74：一致性校验。答案之间对不上的地方（工资底线比上一份高太多、选了 30 分钟内通勤又选住宿舍）答题时提示一次，
-- 本人确认后照常匹配；这里记下触发了哪几条，供「一致性校验触发率」统计。
ALTER TABLE match_session
    ADD COLUMN consistency_checks JSON NULL COMMENT 'JSON 字符串数组：SALARY_GAP_LARGE / COMMUTE_LIVING_CONFLICT；NULL = 这次匹配早于 D-74';
