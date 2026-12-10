package xiaozhi.modules.app.service;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;

import lombok.AllArgsConstructor;
import xiaozhi.common.tenant.TenantContext;
import xiaozhi.modules.app.dao.AppDeviceBindingMapper;
import xiaozhi.modules.app.dao.AppReminderMapper;
import xiaozhi.modules.app.entity.AppDeviceBindingEntity;
import xiaozhi.modules.app.entity.AppReminderEntity;

/**
 * 提醒/闹钟：数据库统一存储，Python 语音端通过内部接口认领与回执。
 */
@Service
@AllArgsConstructor
public class AppReminderService {

    private static final String DATE_PATTERN = "yyyy-MM-dd HH:mm:ss";

    private final AppReminderMapper appReminderMapper;
    private final AppDeviceBindingMapper appDeviceBindingMapper;

    @Transactional(rollbackFor = Exception.class)
    public List<Map<String, Object>> fetchDue(String deviceId, int limit) {
        if (limit <= 0) {
            limit = 20;
        }
        String claimToken = UUID.randomUUID().toString().replace("-", "");
        appReminderMapper.claimDue(TenantContext.getTenantId(), deviceId, limit, claimToken);
        List<AppReminderEntity> list = appReminderMapper.selectList(
                new LambdaQueryWrapper<AppReminderEntity>()
                        .eq(AppReminderEntity::getClaimToken, claimToken)
                        .orderByAsc(AppReminderEntity::getDueAt));
        List<Map<String, Object>> result = new ArrayList<>();
        for (AppReminderEntity entity : list) {
            result.add(toLegacyMap(entity));
        }
        return result;
    }

    public AppReminderEntity create(String deviceId, String content, String dueAt,
                                    String kind, String repeat, String source,
                                    Long creatorUserId, String externalId) {
        if (StringUtils.isBlank(deviceId) || StringUtils.isBlank(content)) {
            return null;
        }
        Date due = parseDate(dueAt);
        if (due == null) {
            return null;
        }
        if (externalId != null) {
            Long exists = appReminderMapper.selectCount(new LambdaQueryWrapper<AppReminderEntity>()
                    .eq(AppReminderEntity::getExternalId, externalId));
            if (exists != null && exists > 0) {
                return appReminderMapper.selectOne(new LambdaQueryWrapper<AppReminderEntity>()
                        .eq(AppReminderEntity::getExternalId, externalId).last("limit 1"));
            }
        }
        AppReminderEntity entity = new AppReminderEntity();
        entity.setTenantId(TenantContext.getTenantId());
        entity.setDeviceId(deviceId);
        entity.setContent(StringUtils.left(content.trim(), 255));
        entity.setDueAt(due);
        entity.setKind("alarm".equals(kind) ? "alarm" : "reminder");
        entity.setRepeatType(normalizeRepeat(repeat));
        entity.setSource(StringUtils.isBlank(source) ? "voice" : source);
        entity.setCreatorUserId(creatorUserId);
        entity.setExternalId(externalId);
        entity.setEnabled(1);
        entity.setMissed(0);
        entity.setCreateDate(new Date());
        entity.setUpdateDate(new Date());
        AppDeviceBindingEntity binding = appDeviceBindingMapper.selectOne(
                new LambdaQueryWrapper<AppDeviceBindingEntity>()
                        .eq(AppDeviceBindingEntity::getDeviceId, deviceId).last("limit 1"));
        if (binding != null) {
            entity.setFamilyId(binding.getFamilyId());
        }
        appReminderMapper.insert(entity);
        return entity;
    }

    public AppReminderEntity update(Long id, String content, String dueAt, String kind, String repeat) {
        AppReminderEntity entity = id == null ? null : appReminderMapper.selectById(id);
        if (entity == null) {
            return null;
        }
        if (StringUtils.isBlank(content)) {
            return null;
        }
        Date due = parseDate(dueAt);
        if (due == null) {
            return null;
        }
        entity.setContent(StringUtils.left(content.trim(), 255));
        entity.setDueAt(due);
        entity.setKind("alarm".equals(kind) ? "alarm" : "reminder");
        entity.setRepeatType(normalizeRepeat(repeat));
        entity.setEnabled(1);
        entity.setMissed(0);
        // 修改后释放旧的认领状态，避免语音端继续使用旧任务
        entity.setClaimToken(null);
        entity.setClaimedUntil(null);
        entity.setUpdateDate(new Date());
        appReminderMapper.updateById(entity);
        return entity;
    }

    public boolean complete(Long id) {
        AppReminderEntity entity = appReminderMapper.selectById(id);
        if (entity == null) {
            return false;
        }
        Long tenantId = TenantContext.getTenantId();
        if ("daily".equals(entity.getRepeatType())) {
            appReminderMapper.completeDaily(id, tenantId);
        } else if ("weekly".equals(entity.getRepeatType())) {
            appReminderMapper.completeWeekly(id, tenantId);
        } else {
            appReminderMapper.completeOneShot(id, tenantId);
        }
        return true;
    }

    public void release(Long id, boolean missed) {
        AppReminderEntity entity = appReminderMapper.selectById(id);
        if (entity == null) {
            return;
        }
        appReminderMapper.clearClaim(id, TenantContext.getTenantId(), missed ? 1 : 0);
    }

    public List<AppReminderEntity> list(String deviceId, boolean onlyEnabled) {
        LambdaQueryWrapper<AppReminderEntity> wrapper = new LambdaQueryWrapper<AppReminderEntity>()
                .eq(StringUtils.isNotBlank(deviceId), AppReminderEntity::getDeviceId, deviceId)
                .eq(onlyEnabled, AppReminderEntity::getEnabled, 1)
                .orderByAsc(AppReminderEntity::getDueAt);
        return appReminderMapper.selectList(wrapper);
    }

    public List<Map<String, Object>> cancel(String deviceId, String keyword, Long id) {
        LambdaQueryWrapper<AppReminderEntity> wrapper = new LambdaQueryWrapper<AppReminderEntity>()
                .eq(AppReminderEntity::getDeviceId, deviceId)
                .eq(AppReminderEntity::getEnabled, 1);
        if (id != null) {
            wrapper.eq(AppReminderEntity::getId, id);
        } else if (StringUtils.isNotBlank(keyword)) {
            wrapper.like(AppReminderEntity::getContent, keyword);
        }
        List<AppReminderEntity> list = appReminderMapper.selectList(wrapper);
        List<Map<String, Object>> result = new ArrayList<>();
        for (AppReminderEntity entity : list) {
            result.add(toLegacyMap(entity));
            appReminderMapper.deleteById(entity.getId());
        }
        return result;
    }

    public boolean hasPending(String deviceId) {
        if (StringUtils.isBlank(deviceId)) {
            return false;
        }
        Long count = appReminderMapper.selectCount(new LambdaQueryWrapper<AppReminderEntity>()
                .eq(AppReminderEntity::getDeviceId, deviceId)
                .eq(AppReminderEntity::getEnabled, 1));
        return count != null && count > 0;
    }

    public int importTasks(List<Map<String, Object>> tasks) {
        if (tasks == null) {
            return 0;
        }
        int imported = 0;
        for (Map<String, Object> task : tasks) {
            String externalId = task.get("id") == null ? null : String.valueOf(task.get("id"));
            String deviceId = task.get("device_id") == null ? null : String.valueOf(task.get("device_id"));
            String content = task.get("text") == null ? null : String.valueOf(task.get("text"));
            String dueAt = task.get("due_at") == null ? null : String.valueOf(task.get("due_at"));
            if (StringUtils.isBlank(dueAt) && task.get("due_ts") != null) {
                long ts = (long) Double.parseDouble(String.valueOf(task.get("due_ts")));
                dueAt = formatDate(new Date(ts * 1000));
            }
            AppReminderEntity created = create(deviceId, content, dueAt,
                    String.valueOf(task.getOrDefault("kind", "reminder")),
                    String.valueOf(task.getOrDefault("repeat", "none")),
                    "voice", null, externalId);
            if (created != null) {
                imported++;
            }
        }
        return imported;
    }

    public Map<String, Object> toAppMap(AppReminderEntity entity) {
        Map<String, Object> item = new HashMap<>();
        item.put("id", String.valueOf(entity.getId()));
        item.put("deviceId", entity.getDeviceId());
        item.put("familyId", entity.getFamilyId() == null ? null : String.valueOf(entity.getFamilyId()));
        item.put("content", entity.getContent());
        item.put("kind", entity.getKind());
        item.put("dueAt", formatDate(entity.getDueAt()));
        item.put("repeat", entity.getRepeatType());
        item.put("enabled", entity.getEnabled() != null && entity.getEnabled() == 1);
        item.put("missed", entity.getMissed() != null && entity.getMissed() == 1);
        return item;
    }

    private Map<String, Object> toLegacyMap(AppReminderEntity entity) {
        Map<String, Object> item = new HashMap<>();
        item.put("id", String.valueOf(entity.getId()));
        item.put("device_id", entity.getDeviceId());
        item.put("kind", entity.getKind());
        item.put("text", entity.getContent());
        item.put("repeat", entity.getRepeatType());
        item.put("due_ts", entity.getDueAt() == null ? 0D : entity.getDueAt().getTime() / 1000.0);
        item.put("due_at", formatDate(entity.getDueAt()));
        item.put("created_ts", entity.getCreateDate() == null ? 0D : entity.getCreateDate().getTime() / 1000.0);
        item.put("missed", entity.getMissed() != null && entity.getMissed() == 1);
        item.put("enabled", entity.getEnabled() != null && entity.getEnabled() == 1);
        return item;
    }

    private String normalizeRepeat(String repeat) {
        if ("daily".equals(repeat) || "weekly".equals(repeat)) {
            return repeat;
        }
        return "none";
    }

    private Date parseDate(String value) {
        if (StringUtils.isBlank(value)) {
            return null;
        }
        try {
            return new SimpleDateFormat(DATE_PATTERN).parse(value.trim());
        } catch (Exception e) {
            return null;
        }
    }

    private String formatDate(Date date) {
        return date == null ? null : new SimpleDateFormat(DATE_PATTERN).format(date);
    }
}
