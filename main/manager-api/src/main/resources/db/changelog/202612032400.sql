-- 设备运行指标与固件升级状态
ALTER TABLE `ai_device`
  ADD COLUMN `battery_level` tinyint DEFAULT NULL COMMENT '电量百分比',
  ADD COLUMN `battery_charging` tinyint DEFAULT NULL COMMENT '是否充电 0否 1是',
  ADD COLUMN `volume` tinyint DEFAULT NULL COMMENT '音量 0-100',
  ADD COLUMN `wifi_ssid` varchar(64) DEFAULT NULL COMMENT 'Wi-Fi SSID',
  ADD COLUMN `wifi_rssi` int DEFAULT NULL COMMENT 'Wi-Fi 信号强度 dBm',
  ADD COLUMN `wifi_ip` varchar(64) DEFAULT NULL COMMENT '局域网 IP',
  ADD COLUMN `metrics_updated_at` datetime DEFAULT NULL COMMENT '指标上报时间',
  ADD COLUMN `ota_status` varchar(32) DEFAULT NULL COMMENT 'OTA状态 idle/pending/downloading/success/failed',
  ADD COLUMN `ota_progress` tinyint DEFAULT NULL COMMENT 'OTA进度 0-100',
  ADD COLUMN `ota_target_version` varchar(50) DEFAULT NULL COMMENT '目标固件版本',
  ADD COLUMN `ota_updated_at` datetime DEFAULT NULL COMMENT 'OTA状态更新时间';
