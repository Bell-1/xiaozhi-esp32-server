-- ============================================================
-- V1 商业化底座：租户模型 + 家长端基础表
-- 1. 所有业务表增加 tenant_id，默认归属自营租户(1)
-- 2. 新增租户表 tenant
-- 3. 新增家长端账号/家庭/设备绑定表
-- ============================================================

-- 租户表
CREATE TABLE IF NOT EXISTS `tenant` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '租户ID',
  `name` varchar(100) NOT NULL COMMENT '租户名称',
  `type` varchar(32) NOT NULL DEFAULT 'self' COMMENT '类型：self自营/brand品牌/channel渠道',
  `status` tinyint NOT NULL DEFAULT 1 COMMENT '状态 0停用 1正常',
  `remark` varchar(255) DEFAULT NULL COMMENT '备注',
  `creator` bigint DEFAULT NULL,
  `create_date` datetime DEFAULT NULL,
  `updater` bigint DEFAULT NULL,
  `update_date` datetime DEFAULT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_tenant_name` (`name`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='租户';

INSERT INTO `tenant` (`id`, `name`, `type`, `status`, `remark`, `create_date`, `update_date`)
VALUES (1, '自营平台', 'self', 1, '默认租户，存量数据全部归属此租户', NOW(), NOW())
ON DUPLICATE KEY UPDATE `name` = VALUES(`name`);

-- 业务表统一增加 tenant_id（默认 1，存量数据自动归属自营租户）
ALTER TABLE `ai_agent` ADD COLUMN `tenant_id` bigint NOT NULL DEFAULT 1 COMMENT '租户ID', ADD INDEX `idx_tenant_id` (`tenant_id`);
ALTER TABLE `ai_agent_chat_audio` ADD COLUMN `tenant_id` bigint NOT NULL DEFAULT 1 COMMENT '租户ID', ADD INDEX `idx_tenant_id` (`tenant_id`);
ALTER TABLE `ai_agent_chat_history` ADD COLUMN `tenant_id` bigint NOT NULL DEFAULT 1 COMMENT '租户ID', ADD INDEX `idx_tenant_id` (`tenant_id`);
ALTER TABLE `ai_agent_chat_title` ADD COLUMN `tenant_id` bigint NOT NULL DEFAULT 1 COMMENT '租户ID', ADD INDEX `idx_tenant_id` (`tenant_id`);
ALTER TABLE `ai_agent_context_provider` ADD COLUMN `tenant_id` bigint NOT NULL DEFAULT 1 COMMENT '租户ID', ADD INDEX `idx_tenant_id` (`tenant_id`);
ALTER TABLE `ai_agent_correct_word_file` ADD COLUMN `tenant_id` bigint NOT NULL DEFAULT 1 COMMENT '租户ID', ADD INDEX `idx_tenant_id` (`tenant_id`);
ALTER TABLE `ai_agent_correct_word_item` ADD COLUMN `tenant_id` bigint NOT NULL DEFAULT 1 COMMENT '租户ID', ADD INDEX `idx_tenant_id` (`tenant_id`);
ALTER TABLE `ai_agent_correct_word_mapping` ADD COLUMN `tenant_id` bigint NOT NULL DEFAULT 1 COMMENT '租户ID', ADD INDEX `idx_tenant_id` (`tenant_id`);
ALTER TABLE `ai_agent_plugin_mapping` ADD COLUMN `tenant_id` bigint NOT NULL DEFAULT 1 COMMENT '租户ID', ADD INDEX `idx_tenant_id` (`tenant_id`);
ALTER TABLE `ai_agent_snapshot` ADD COLUMN `tenant_id` bigint NOT NULL DEFAULT 1 COMMENT '租户ID', ADD INDEX `idx_tenant_id` (`tenant_id`);
ALTER TABLE `ai_agent_tag` ADD COLUMN `tenant_id` bigint NOT NULL DEFAULT 1 COMMENT '租户ID', ADD INDEX `idx_tenant_id` (`tenant_id`);
ALTER TABLE `ai_agent_tag_relation` ADD COLUMN `tenant_id` bigint NOT NULL DEFAULT 1 COMMENT '租户ID', ADD INDEX `idx_tenant_id` (`tenant_id`);
ALTER TABLE `ai_agent_template` ADD COLUMN `tenant_id` bigint NOT NULL DEFAULT 1 COMMENT '租户ID', ADD INDEX `idx_tenant_id` (`tenant_id`);
ALTER TABLE `ai_agent_voice_print` ADD COLUMN `tenant_id` bigint NOT NULL DEFAULT 1 COMMENT '租户ID', ADD INDEX `idx_tenant_id` (`tenant_id`);
ALTER TABLE `ai_device` ADD COLUMN `tenant_id` bigint NOT NULL DEFAULT 1 COMMENT '租户ID', ADD INDEX `idx_tenant_id` (`tenant_id`);
ALTER TABLE `ai_device_address_book` ADD COLUMN `tenant_id` bigint NOT NULL DEFAULT 1 COMMENT '租户ID', ADD INDEX `idx_tenant_id` (`tenant_id`);
ALTER TABLE `ai_ota` ADD COLUMN `tenant_id` bigint NOT NULL DEFAULT 1 COMMENT '租户ID', ADD INDEX `idx_tenant_id` (`tenant_id`);
-- ai_rag_dataset 已有历史遗留的 varchar(32) 类型 tenant_id 字段，这里只补索引和默认值
UPDATE `ai_rag_dataset` SET `tenant_id` = '1' WHERE `tenant_id` IS NULL OR `tenant_id` = '';
ALTER TABLE `ai_rag_dataset` ADD INDEX `idx_tenant_id` (`tenant_id`);
ALTER TABLE `ai_rag_knowledge_document` ADD COLUMN `tenant_id` bigint NOT NULL DEFAULT 1 COMMENT '租户ID', ADD INDEX `idx_tenant_id` (`tenant_id`);
ALTER TABLE `ai_tts_voice` ADD COLUMN `tenant_id` bigint NOT NULL DEFAULT 1 COMMENT '租户ID', ADD INDEX `idx_tenant_id` (`tenant_id`);
ALTER TABLE `ai_voice_clone` ADD COLUMN `tenant_id` bigint NOT NULL DEFAULT 1 COMMENT '租户ID', ADD INDEX `idx_tenant_id` (`tenant_id`);
ALTER TABLE `sys_user` ADD COLUMN `tenant_id` bigint NOT NULL DEFAULT 1 COMMENT '租户ID', ADD INDEX `idx_tenant_id` (`tenant_id`);
ALTER TABLE `sys_user_token` ADD COLUMN `tenant_id` bigint NOT NULL DEFAULT 1 COMMENT '租户ID', ADD INDEX `idx_tenant_id` (`tenant_id`);

-- 兼容：存量系统用户归属自营租户
UPDATE `sys_user` SET `tenant_id` = 1 WHERE `tenant_id` IS NULL OR `tenant_id` = 0;

-- ============================================================
-- 家长端基础表（V1：账号、家庭、设备绑定）
-- ============================================================

CREATE TABLE IF NOT EXISTS `app_user` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `tenant_id` bigint NOT NULL DEFAULT 1 COMMENT '租户ID',
  `phone` varchar(32) NOT NULL COMMENT '手机号',
  `password` varchar(100) DEFAULT NULL COMMENT '密码(BCrypt)',
  `nickname` varchar(64) DEFAULT NULL COMMENT '昵称',
  `avatar` varchar(255) DEFAULT NULL COMMENT '头像',
  `status` tinyint NOT NULL DEFAULT 1 COMMENT '状态 0停用 1正常',
  `create_date` datetime DEFAULT NULL,
  `update_date` datetime DEFAULT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_tenant_phone` (`tenant_id`, `phone`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='家长端账号';

CREATE TABLE IF NOT EXISTS `app_user_token` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `tenant_id` bigint NOT NULL DEFAULT 1 COMMENT '租户ID',
  `user_id` bigint NOT NULL COMMENT '家长账号ID',
  `token` varchar(64) NOT NULL COMMENT '登录令牌',
  `expire_date` datetime NOT NULL COMMENT '过期时间',
  `create_date` datetime DEFAULT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_token` (`token`),
  KEY `idx_user_id` (`user_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='家长端登录令牌';

CREATE TABLE IF NOT EXISTS `app_family` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `tenant_id` bigint NOT NULL DEFAULT 1 COMMENT '租户ID',
  `name` varchar(64) NOT NULL COMMENT '家庭名称',
  `owner_user_id` bigint NOT NULL COMMENT '创建者',
  `create_date` datetime DEFAULT NULL,
  `update_date` datetime DEFAULT NULL,
  PRIMARY KEY (`id`),
  KEY `idx_tenant_owner` (`tenant_id`, `owner_user_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='家庭';

CREATE TABLE IF NOT EXISTS `app_family_member` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `tenant_id` bigint NOT NULL DEFAULT 1 COMMENT '租户ID',
  `family_id` bigint NOT NULL COMMENT '家庭ID',
  `user_id` bigint NOT NULL COMMENT '家长账号ID',
  `role` varchar(32) NOT NULL DEFAULT 'member' COMMENT 'owner/member',
  `nickname` varchar(64) DEFAULT NULL COMMENT '家庭内称呼',
  `create_date` datetime DEFAULT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_family_user` (`family_id`, `user_id`),
  KEY `idx_user_id` (`user_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='家庭成员';

CREATE TABLE IF NOT EXISTS `app_device_binding` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `tenant_id` bigint NOT NULL DEFAULT 1 COMMENT '租户ID',
  `family_id` bigint NOT NULL COMMENT '家庭ID',
  `device_id` varchar(32) NOT NULL COMMENT '设备MAC',
  `binder_user_id` bigint NOT NULL COMMENT '绑定人',
  `alias` varchar(64) DEFAULT NULL COMMENT '设备别名',
  `create_date` datetime DEFAULT NULL,
  `update_date` datetime DEFAULT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_tenant_device` (`tenant_id`, `device_id`),
  KEY `idx_family_id` (`family_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='家长端设备绑定';
