-- 家庭成员邀请码
CREATE TABLE IF NOT EXISTS `app_family_invite` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `tenant_id` bigint NOT NULL DEFAULT 1 COMMENT '租户ID',
  `family_id` bigint NOT NULL COMMENT '家庭ID',
  `code` varchar(16) NOT NULL COMMENT '邀请码',
  `inviter_user_id` bigint NOT NULL COMMENT '邀请人',
  `expire_date` datetime NOT NULL COMMENT '过期时间',
  `create_date` datetime DEFAULT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_tenant_code` (`tenant_id`, `code`),
  KEY `idx_family_id` (`family_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='家庭邀请码';
