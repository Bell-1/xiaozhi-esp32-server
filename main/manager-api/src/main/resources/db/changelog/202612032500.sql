-- 设备固件升级历史
CREATE TABLE IF NOT EXISTS `ai_device_ota_history` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `tenant_id` bigint NOT NULL DEFAULT 1 COMMENT '租户ID',
  `device_id` varchar(64) NOT NULL COMMENT '设备MAC',
  `from_version` varchar(50) DEFAULT NULL COMMENT '升级前版本',
  `to_version` varchar(50) DEFAULT NULL COMMENT '目标版本',
  `status` varchar(32) NOT NULL COMMENT 'pending/downloading/success/failed',
  `progress` tinyint DEFAULT 0 COMMENT '进度 0-100',
  `create_date` datetime DEFAULT NULL,
  `update_date` datetime DEFAULT NULL,
  PRIMARY KEY (`id`),
  KEY `idx_device_id` (`device_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='设备固件升级历史';
