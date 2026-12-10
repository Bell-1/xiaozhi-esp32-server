package xiaozhi.modules.app.dao;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Update;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;

import xiaozhi.modules.app.entity.AppReminderEntity;

@Mapper
public interface AppReminderMapper extends BaseMapper<AppReminderEntity> {

    /**
     * 原子认领到期任务：更新成功即代表当前实例拿到这批任务的播报权。
     */
    @Update("<script>"
            + "UPDATE app_reminder SET claimed_until = DATE_ADD(NOW(), INTERVAL 60 SECOND), claim_token = #{claimToken}, update_date = NOW() "
            + "WHERE tenant_id = #{tenantId} AND enabled = 1 AND due_at &lt;= NOW() "
            + "AND (claimed_until IS NULL OR claimed_until &lt; NOW()) "
            + "<if test='deviceId != null and deviceId != \"\"'>AND device_id = #{deviceId} </if>"
            + "ORDER BY due_at LIMIT #{limit}"
            + "</script>")
    int claimDue(@Param("tenantId") Long tenantId,
                 @Param("deviceId") String deviceId,
                 @Param("limit") int limit,
                 @Param("claimToken") String claimToken);

    /**
     * 释放认领；MyBatis-Plus 默认忽略 null 字段，这里必须显式置空。
     */
    @Update("UPDATE app_reminder SET claimed_until = NULL, claim_token = NULL, missed = #{missed}, update_date = NOW() "
            + "WHERE id = #{id} AND tenant_id = #{tenantId}")
    int clearClaim(@Param("id") Long id, @Param("tenantId") Long tenantId, @Param("missed") int missed);

    @Update("UPDATE app_reminder SET enabled = 0, missed = 0, claimed_until = NULL, claim_token = NULL, "
            + "last_fired_at = NOW(), update_date = NOW() WHERE id = #{id} AND tenant_id = #{tenantId}")
    int completeOneShot(@Param("id") Long id, @Param("tenantId") Long tenantId);

    @Update("UPDATE app_reminder SET missed = 0, claimed_until = NULL, claim_token = NULL, last_fired_at = NOW(), update_date = NOW(), "
            + "due_at = DATE_ADD(due_at, INTERVAL (FLOOR(TIMESTAMPDIFF(SECOND, due_at, NOW()) / 86400) + 1) DAY) "
            + "WHERE id = #{id} AND tenant_id = #{tenantId}")
    int completeDaily(@Param("id") Long id, @Param("tenantId") Long tenantId);

    @Update("UPDATE app_reminder SET missed = 0, claimed_until = NULL, claim_token = NULL, last_fired_at = NOW(), update_date = NOW(), "
            + "due_at = DATE_ADD(due_at, INTERVAL (FLOOR(TIMESTAMPDIFF(SECOND, due_at, NOW()) / 604800) + 1) WEEK) "
            + "WHERE id = #{id} AND tenant_id = #{tenantId}")
    int completeWeekly(@Param("id") Long id, @Param("tenantId") Long tenantId);
}
