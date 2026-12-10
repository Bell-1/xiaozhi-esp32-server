ALTER TABLE `app_device_binding`
  ADD COLUMN `user_rules` text DEFAULT NULL COMMENT '用户自定义对话规则（不进入系统提示词）' AFTER `tts_voice_id`;
