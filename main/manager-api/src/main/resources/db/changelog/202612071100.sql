-- 唤醒词拼音命令词：供固件 MultiNet 本地唤醒使用
ALTER TABLE `app_device_binding`
  ADD COLUMN `wakeup_word_command` varchar(64) DEFAULT NULL COMMENT '唤醒词拼音命令词，如 bei bei xiao zhu shou' AFTER `wakeup_word`;
