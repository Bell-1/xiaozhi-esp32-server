-- 设备归属用户，家庭改为可选分组
ALTER TABLE `app_device_binding`
  MODIFY COLUMN `family_id` bigint DEFAULT NULL COMMENT '所属家庭，NULL表示仅归绑定人个人所有';

ALTER TABLE `app_device_binding`
  ADD KEY `idx_binder_user_id` (`binder_user_id`);
