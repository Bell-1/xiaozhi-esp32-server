package xiaozhi.modules.app.controller;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.apache.commons.lang3.StringUtils;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.AllArgsConstructor;
import xiaozhi.common.exception.RenException;
import xiaozhi.common.utils.Result;
import xiaozhi.modules.app.context.AppUserContext;
import xiaozhi.modules.app.dao.AppDeviceBindingMapper;
import xiaozhi.modules.app.dao.AppFamilyMemberMapper;
import xiaozhi.modules.app.dao.AppReminderMapper;
import xiaozhi.modules.app.entity.AppDeviceBindingEntity;
import xiaozhi.modules.app.entity.AppFamilyMemberEntity;
import xiaozhi.modules.app.entity.AppReminderEntity;
import xiaozhi.modules.app.service.AppReminderService;

/**
 * 家长端-提醒/闹钟
 */
@RestController
@RequestMapping("app/reminder")
@Tag(name = "家长端-提醒")
@AllArgsConstructor
public class AppReminderController {

    private final AppReminderService appReminderService;
    private final AppReminderMapper appReminderMapper;
    private final AppDeviceBindingMapper appDeviceBindingMapper;
    private final AppFamilyMemberMapper appFamilyMemberMapper;

    @GetMapping("list")
    @Operation(summary = "设备提醒列表")
    public Result<List<Map<String, Object>>> list(@RequestParam String deviceId) {
        assertDeviceMember(deviceId);
        List<AppReminderEntity> list = appReminderService.list(deviceId, true);
        List<Map<String, Object>> result = new ArrayList<>();
        for (AppReminderEntity entity : list) {
            result.add(appReminderService.toAppMap(entity));
        }
        return new Result<List<Map<String, Object>>>().ok(result);
    }

    @PostMapping("create")
    @Operation(summary = "创建提醒/闹钟")
    public Result<Map<String, Object>> create(@RequestBody Map<String, Object> body) {
        String deviceId = str(body.get("deviceId"));
        assertDeviceMember(deviceId);
        AppReminderEntity entity = appReminderService.create(
                deviceId,
                str(body.get("content")),
                str(body.get("dueAt")),
                str(body.get("kind")),
                str(body.get("repeat")),
                "app",
                AppUserContext.getUserId(),
                null);
        if (entity == null) {
            throw new RenException("时间或内容格式不正确");
        }
        return new Result<Map<String, Object>>().ok(appReminderService.toAppMap(entity));
    }

    @PutMapping("{id}")
    @Operation(summary = "修改提醒/闹钟")
    public Result<Map<String, Object>> update(@PathVariable Long id, @RequestBody Map<String, Object> body) {
        AppReminderEntity existing = appReminderMapper.selectById(id);
        if (existing == null) {
            throw new RenException("提醒不存在");
        }
        assertDeviceMember(existing.getDeviceId());
        AppReminderEntity entity = appReminderService.update(
                id,
                str(body.get("content")),
                str(body.get("dueAt")),
                str(body.get("kind")),
                str(body.get("repeat")));
        if (entity == null) {
            throw new RenException("时间或内容格式不正确");
        }
        return new Result<Map<String, Object>>().ok(appReminderService.toAppMap(entity));
    }

    @DeleteMapping("{id}")
    @Operation(summary = "取消提醒")
    public Result<Void> cancel(@PathVariable Long id) {
        AppReminderEntity entity = appReminderMapper.selectById(id);
        if (entity == null) {
            return new Result<>();
        }
        assertDeviceMember(entity.getDeviceId());
        appReminderMapper.deleteById(id);
        return new Result<>();
    }

    private void assertDeviceMember(String deviceId) {
        if (StringUtils.isBlank(deviceId)) {
            throw new RenException("设备ID不能为空");
        }
        AppDeviceBindingEntity binding = appDeviceBindingMapper.selectOne(
                new LambdaQueryWrapper<AppDeviceBindingEntity>()
                        .eq(AppDeviceBindingEntity::getDeviceId, deviceId).last("limit 1"));
        if (binding == null) {
            throw new RenException("设备未绑定");
        }
        Long userId = AppUserContext.getUserId();
        // 设备所有者可直接操作；未加入家庭时也允许所有者管理
        if (binding.getBinderUserId() != null && binding.getBinderUserId().equals(userId)) {
            return;
        }
        if (binding.getFamilyId() == null) {
            throw new RenException("无权操作该设备");
        }
        Long count = appFamilyMemberMapper.selectCount(new LambdaQueryWrapper<AppFamilyMemberEntity>()
                .eq(AppFamilyMemberEntity::getFamilyId, binding.getFamilyId())
                .eq(AppFamilyMemberEntity::getUserId, userId));
        if (count == null || count == 0) {
            throw new RenException("无权操作该设备");
        }
    }

    private String str(Object value) {
        return value == null ? null : String.valueOf(value);
    }
}
