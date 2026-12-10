-- 固件升级失败原因与真实进度上报
ALTER TABLE `ai_device`
  ADD COLUMN `ota_error` varchar(255) DEFAULT NULL COMMENT '升级失败原因';

ALTER TABLE `ai_device_ota_history`
  ADD COLUMN `error_message` varchar(255) DEFAULT NULL COMMENT '失败原因';
