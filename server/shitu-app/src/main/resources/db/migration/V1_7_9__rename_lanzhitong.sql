-- D-66 平台改名「蓝职通」：面向用户的通知文案换名；告知书正文里的平台名也换了，版本升到 1.1（用户下次报名时重新确认一次）
UPDATE notify_template SET content = REPLACE(content, '仕兔', '蓝职通') WHERE content LIKE '%仕兔%';
UPDATE notify_template SET title = REPLACE(title, '仕兔', '蓝职通') WHERE title LIKE '%仕兔%';
UPDATE sys_param SET param_value = '1.1' WHERE param_key = 'disclaimer.version' AND param_value = '1.0';
