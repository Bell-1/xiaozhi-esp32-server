-- 家长端可定制设备唤醒词
ALTER TABLE `app_device_binding`
  ADD COLUMN `wakeup_word` varchar(32) DEFAULT NULL COMMENT '自定义唤醒词，NULL=使用平台默认唤醒词' AFTER `user_rules`;
