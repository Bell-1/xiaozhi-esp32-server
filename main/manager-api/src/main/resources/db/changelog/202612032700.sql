-- M4：系统智能体模板、用户智能体、设备绑定与声纹

ALTER TABLE `ai_agent`
  ADD COLUMN `owner_app_user_id` bigint DEFAULT NULL COMMENT '家长端用户ID，空表示系统/运营创建',
  ADD COLUMN `template_id` varchar(32) DEFAULT NULL COMMENT '来源模板ID',
  ADD COLUMN `is_system` tinyint NOT NULL DEFAULT 0 COMMENT '是否系统智能体（1是）',
  ADD COLUMN `is_enabled` tinyint NOT NULL DEFAULT 1 COMMENT '是否启用',
  ADD COLUMN `persona_prompt` varchar(1000) DEFAULT NULL COMMENT '用户人设补充（非系统提示词）',
  ADD COLUMN `avatar` varchar(255) DEFAULT NULL COMMENT '头像/图标',
  ADD COLUMN `age_range` varchar(32) DEFAULT NULL COMMENT '适用年龄',
  ADD COLUMN `intro` varchar(255) DEFAULT NULL COMMENT '简介',
  ADD KEY `idx_ai_agent_owner_app_user_id` (`owner_app_user_id`);

ALTER TABLE `ai_agent_template`
  ADD COLUMN `intro` varchar(255) DEFAULT NULL COMMENT '简介',
  ADD COLUMN `age_range` varchar(32) DEFAULT NULL COMMENT '适用年龄',
  ADD COLUMN `avatar` varchar(255) DEFAULT NULL COMMENT '头像/图标',
  ADD COLUMN `is_enabled` tinyint NOT NULL DEFAULT 1 COMMENT '是否启用';

ALTER TABLE `app_user`
  ADD COLUMN `default_agent_id` varchar(32) DEFAULT NULL COMMENT '我的默认智能体ID';

INSERT INTO `sys_params` (id, param_code, param_value, value_type, param_type, remark)
VALUES (700, 'default_agent_id', '2350856df1f94e9f88ad830bde99cc86', 'string', 1, '全局默认智能体ID，新绑定设备未指定智能体时使用');

UPDATE `ai_agent` SET `is_system` = 1, `is_enabled` = 1
WHERE `id` = '2350856df1f94e9f88ad830bde99cc86';
