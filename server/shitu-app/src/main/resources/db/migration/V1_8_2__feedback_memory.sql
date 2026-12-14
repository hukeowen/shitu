-- D-73：求职者「不合适」反馈参与后续排序（同工种降分、太远 / 工资低对应岗位降分）的有效天数
INSERT INTO sys_param (param_key, param_value, value_type, description) VALUES
('matching.feedback_memory_days', '90', 'INT', 'D-73 求职者「不合适」反馈在多少天内参与排序降分；填 0 关闭');
