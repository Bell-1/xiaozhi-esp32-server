-- 声纹归属用户，设备可关联多个声纹

ALTER TABLE `ai_agent_voice_print`
  ADD COLUMN `owner_app_user_id` bigint DEFAULT NULL COMMENT '归属家长用户ID',
  ADD KEY `idx_voice_print_owner` (`owner_app_user_id`);

-- 历史数据回填：通过智能体归属推导声纹归属
UPDATE `ai_agent_voice_print` v
JOIN `ai_agent` a ON v.`agent_id` = a.`id`
SET v.`owner_app_user_id` = a.`owner_app_user_id`
WHERE a.`owner_app_user_id` IS NOT NULL;

CREATE TABLE IF NOT EXISTS `app_device_voiceprint` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键',
  `tenant_id` bigint NOT NULL DEFAULT 1 COMMENT '租户ID',
  `device_id` varchar(64) NOT NULL COMMENT '设备MAC',
  `voiceprint_id` varchar(32) NOT NULL COMMENT '声纹ID',
  `create_date` datetime DEFAULT NULL COMMENT '创建时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_device_voiceprint` (`tenant_id`, `device_id`, `voiceprint_id`),
  KEY `idx_voiceprint_id` (`voiceprint_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='设备与声纹关联';
