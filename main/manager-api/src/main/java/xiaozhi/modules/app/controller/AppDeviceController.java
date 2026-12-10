package xiaozhi.modules.app.controller;

import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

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
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.AllArgsConstructor;
import xiaozhi.common.exception.RenException;
import xiaozhi.common.redis.RedisKeys;
import xiaozhi.common.redis.RedisUtils;
import xiaozhi.common.tenant.TenantContext;
import xiaozhi.common.utils.Result;
import xiaozhi.modules.app.context.AppUserContext;
import xiaozhi.modules.app.dao.AppDeviceBindingMapper;
import xiaozhi.modules.agent.dao.AgentDao;
import xiaozhi.modules.agent.dao.AgentVoicePrintDao;
import xiaozhi.modules.agent.entity.AgentEntity;
import xiaozhi.modules.agent.entity.AgentTemplateEntity;
import xiaozhi.modules.agent.entity.AgentVoicePrintEntity;
import xiaozhi.modules.agent.service.AgentTemplateService;
import xiaozhi.modules.app.dao.AppDeviceVoiceprintMapper;
import xiaozhi.modules.app.dao.AppFamilyMemberMapper;
import xiaozhi.modules.app.entity.AppDeviceVoiceprintEntity;
import xiaozhi.modules.app.entity.AppDeviceBindingEntity;
import xiaozhi.modules.app.entity.AppFamilyMemberEntity;
import xiaozhi.modules.device.dao.DeviceDao;
import xiaozhi.modules.device.entity.DeviceEntity;
import xiaozhi.modules.device.entity.DeviceOtaHistoryEntity;
import xiaozhi.modules.device.entity.OtaEntity;
import xiaozhi.modules.device.service.DeviceOtaHistoryService;
import xiaozhi.modules.device.service.DeviceService;
import xiaozhi.modules.device.service.OtaService;
import xiaozhi.modules.model.entity.ModelConfigEntity;
import xiaozhi.modules.model.service.ModelConfigService;
import xiaozhi.modules.sys.service.SysParamsService;
import xiaozhi.modules.timbre.dao.TimbreDao;
import xiaozhi.modules.timbre.entity.TimbreEntity;
import xiaozhi.modules.timbre.service.TimbreService;

/**
 * 家长端-设备绑定
 * 设备归绑定人名下，家庭只是可选分组。
 */
@RestController
@RequestMapping("app/device")
@Tag(name = "家长端-设备")
@AllArgsConstructor
public class AppDeviceController {

    private static final int USER_RULES_MAX_LENGTH = 1000;
    private static final int WAKEUP_WORD_MAX_LENGTH = 12;

    private final AppDeviceBindingMapper appDeviceBindingMapper;
    private final AppFamilyMemberMapper appFamilyMemberMapper;
    private final DeviceDao deviceDao;
    private final OtaService otaService;
    private final DeviceOtaHistoryService deviceOtaHistoryService;
    private final AgentDao agentDao;
    private final AgentTemplateService agentTemplateService;
    private final TimbreService timbreService;
    private final TimbreDao timbreDao;
    private final ModelConfigService modelConfigService;
    private final SysParamsService sysParamsService;
    private final AgentVoicePrintDao agentVoicePrintDao;
    private final AppDeviceVoiceprintMapper appDeviceVoiceprintMapper;
    private final xiaozhi.modules.app.dao.AppReminderMapper appReminderMapper;
    private final DeviceService deviceService;
    private final RedisUtils redisUtils;

    @PostMapping("bind")
    @Operation(summary = "绑定设备（家庭可选）")
    public Result<Map<String, Object>> bind(@RequestBody Map<String, String> body) {
        String mac = StringUtils.trim(body.get("macAddress"));
        String alias = StringUtils.trim(body.get("alias"));
        String familyIdRaw = StringUtils.trim(body.get("familyId"));
        Long familyId = null;
        if (StringUtils.isNotBlank(familyIdRaw)) {
            try {
                familyId = Long.valueOf(familyIdRaw);
            } catch (Exception e) {
                throw new RenException("家庭ID格式不正确");
            }
            assertMember(familyId);
        }
        if (StringUtils.isBlank(mac)) {
            throw new RenException("设备MAC不能为空");
        }

        DeviceEntity device = deviceDao.selectOne(new LambdaQueryWrapper<DeviceEntity>()
                .eq(DeviceEntity::getMacAddress, mac).last("limit 1"));
        if (device == null) {
            throw new RenException("未找到该设备，请先在平台登记设备");
        }
        // 设备未指定智能体时使用全局默认智能体
        if (StringUtils.isBlank(device.getAgentId())) {
            String defaultAgentId = getGlobalDefaultAgentId();
            if (defaultAgentId != null) {
                device.setAgentId(defaultAgentId);
                deviceDao.updateById(device);
            }
        }

        Long userId = AppUserContext.getUserId();
        Date now = new Date();
        AppDeviceBindingEntity exists = findByDevice(mac);
        if (exists != null) {
            boolean owner = exists.getBinderUserId() != null && exists.getBinderUserId().equals(userId);
            boolean member = exists.getFamilyId() != null && isMember(exists.getFamilyId(), userId);
            if (!owner && !member) {
                throw new RenException("该设备已被其他账号绑定");
            }
            if (familyId != null) {
                if (!owner && !familyId.equals(exists.getFamilyId())) {
                    throw new RenException("只有设备所有者可以调整所属家庭");
                }
                exists.setFamilyId(familyId);
            }
            exists.setAlias(StringUtils.isBlank(alias) ? exists.getAlias() : alias);
            exists.setUpdateDate(now);
            appDeviceBindingMapper.updateById(exists);
            return new Result<Map<String, Object>>().ok(bindingView(exists, device));
        }

        AppDeviceBindingEntity binding = new AppDeviceBindingEntity();
        binding.setTenantId(TenantContext.getTenantId());
        binding.setFamilyId(familyId);
        binding.setDeviceId(mac);
        binding.setBinderUserId(userId);
        binding.setAlias(StringUtils.isBlank(alias) ? device.getAlias() : alias);
        binding.setCreateDate(now);
        binding.setUpdateDate(now);
        appDeviceBindingMapper.insert(binding);
        return new Result<Map<String, Object>>().ok(bindingView(binding, device));
    }

    @GetMapping("list")
    @Operation(summary = "设备列表（不传familyId返回我的全部设备）")
    public Result<List<Map<String, Object>>> list(@RequestParam(required = false) Long familyId) {
        Long userId = AppUserContext.getUserId();
        List<AppDeviceBindingEntity> bindings = listVisibleBindings(userId, familyId);
        List<Map<String, Object>> result = new ArrayList<>();
        for (AppDeviceBindingEntity binding : bindings) {
            DeviceEntity device = deviceDao.selectOne(new LambdaQueryWrapper<DeviceEntity>()
                    .eq(DeviceEntity::getMacAddress, binding.getDeviceId()).last("limit 1"));
            result.add(bindingView(binding, device));
        }
        return new Result<List<Map<String, Object>>>().ok(result);
    }

    @PostMapping("{macAddress}/family")
    @Operation(summary = "把设备加入家庭")
    public Result<Map<String, Object>> joinFamily(@PathVariable String macAddress,
                                                  @RequestBody Map<String, String> body) {
        Long userId = AppUserContext.getUserId();
        String raw = StringUtils.trim(body.get("familyId"));
        if (StringUtils.isBlank(raw)) {
            throw new RenException("家庭ID不能为空");
        }
        Long familyId;
        try {
            familyId = Long.valueOf(raw);
        } catch (Exception e) {
            throw new RenException("家庭ID格式不正确");
        }
        assertMember(familyId);

        AppDeviceBindingEntity binding = findByDevice(macAddress);
        if (binding == null) {
            throw new RenException("设备尚未绑定");
        }
        if (binding.getBinderUserId() == null || !binding.getBinderUserId().equals(userId)) {
            throw new RenException("只有设备所有者可以加入家庭");
        }
        binding.setFamilyId(familyId);
        binding.setUpdateDate(new Date());
        appDeviceBindingMapper.updateById(binding);

        DeviceEntity device = deviceDao.selectOne(new LambdaQueryWrapper<DeviceEntity>()
                .eq(DeviceEntity::getMacAddress, macAddress).last("limit 1"));
        return new Result<Map<String, Object>>().ok(bindingView(binding, device));
    }

    @DeleteMapping("{macAddress}/family")
    @Operation(summary = "把设备移出家庭（仍保留在个人设备列表）")
    public Result<Void> leaveFamily(@PathVariable String macAddress) {
        Long userId = AppUserContext.getUserId();
        AppDeviceBindingEntity binding = findByDevice(macAddress);
        if (binding == null) {
            return new Result<>();
        }
        if (binding.getBinderUserId() == null || !binding.getBinderUserId().equals(userId)) {
            throw new RenException("只有设备所有者可以移出家庭");
        }
        appDeviceBindingMapper.update(null, new LambdaUpdateWrapper<AppDeviceBindingEntity>()
                .eq(AppDeviceBindingEntity::getId, binding.getId())
                .set(AppDeviceBindingEntity::getFamilyId, null)
                .set(AppDeviceBindingEntity::getUpdateDate, new Date()));
        return new Result<>();
    }

    @DeleteMapping("{macAddress}")
    @Operation(summary = "解绑设备")
    public Result<Void> unbind(@PathVariable String macAddress) {
        Long userId = AppUserContext.getUserId();
        AppDeviceBindingEntity binding = findByDevice(macAddress);
        if (binding == null) {
            return new Result<>();
        }
        boolean owner = binding.getBinderUserId() != null && binding.getBinderUserId().equals(userId);
        boolean member = binding.getFamilyId() != null && isMember(binding.getFamilyId(), userId);
        if (!owner && !member) {
            throw new RenException("无权解绑该设备");
        }
        // 解绑时清理该设备与用户相关的关联：声纹关联、提醒任务、绑定关系
        appDeviceVoiceprintMapper.delete(new LambdaQueryWrapper<AppDeviceVoiceprintEntity>()
                .eq(AppDeviceVoiceprintEntity::getDeviceId, macAddress));
        appReminderMapper.delete(new LambdaQueryWrapper<xiaozhi.modules.app.entity.AppReminderEntity>()
                .eq(xiaozhi.modules.app.entity.AppReminderEntity::getDeviceId, macAddress));
        appDeviceBindingMapper.deleteById(binding.getId());
        return new Result<>();
    }

    @GetMapping("{macAddress}/status")
    @Operation(summary = "设备实时状态与固件信息")
    public Result<Map<String, Object>> status(@PathVariable String macAddress) {
        AppDeviceBindingEntity binding = findByDevice(macAddress);
        if (binding == null) {
            throw new RenException("设备未绑定");
        }
        assertVisible(binding);
        return new Result<Map<String, Object>>().ok(statusView(binding));
    }

    @PostMapping("{macAddress}/ota")
    @Operation(summary = "触发固件升级（不传otaId时升级到最新版本）")
    public Result<Map<String, Object>> upgrade(@PathVariable String macAddress,
            @RequestBody(required = false) Map<String, String> body) {
        Long userId = AppUserContext.getUserId();
        AppDeviceBindingEntity binding = findByDevice(macAddress);
        if (binding == null) {
            throw new RenException("设备未绑定");
        }
        if (binding.getBinderUserId() == null || !binding.getBinderUserId().equals(userId)) {
            throw new RenException("只有设备所有者可以升级固件");
        }
        DeviceEntity device = loadDevice(macAddress);
        if (device == null) {
            throw new RenException("设备未登记");
        }

        String otaId = body == null ? null : StringUtils.trimToNull(body.get("otaId"));
        OtaEntity target;
        if (otaId != null) {
            target = otaService.selectById(otaId);
            if (target == null || device.getBoard() == null || !device.getBoard().equals(target.getType())) {
                throw new RenException("固件不存在");
            }
            if (compareVersions(target.getVersion(), device.getAppVersion()) == 0) {
                return new Result<Map<String, Object>>().error("设备已是该版本");
            }
        } else {
            target = device.getBoard() == null ? null : otaService.getLatestOta(device.getBoard());
            if (target == null || compareVersions(target.getVersion(), device.getAppVersion()) <= 0) {
                return new Result<Map<String, Object>>().error("当前已是最新固件");
            }
        }

        if (!Integer.valueOf(1).equals(device.getAutoUpdate())) {
            deviceDao.update(null, new LambdaUpdateWrapper<DeviceEntity>()
                    .eq(DeviceEntity::getMacAddress, macAddress)
                    .set(DeviceEntity::getAutoUpdate, 1));
        }
        // 同一目标版本已在等待/下载中时不重复创建升级历史
        boolean alreadyQueued = target.getVersion().equals(device.getOtaTargetVersion())
                && ("pending".equals(device.getOtaStatus()) || "downloading".equals(device.getOtaStatus()));
        if (!alreadyQueued) {
            deviceDao.update(null, new LambdaUpdateWrapper<DeviceEntity>()
                    .eq(DeviceEntity::getMacAddress, macAddress)
                    .set(DeviceEntity::getOtaStatus, "pending")
                    .set(DeviceEntity::getOtaProgress, 0)
                    .set(DeviceEntity::getOtaTargetVersion, target.getVersion())
                    .set(DeviceEntity::getOtaUpdatedAt, new Date()));
            deviceOtaHistoryService.create(macAddress, device.getAppVersion(), target.getVersion(), "pending", 0, null);
        }
        // 设备在线时通过 MQTT 网关立即下发升级，离线则等待下次 OTA 检查
        boolean pushed = deviceService.pushFirmwareUpgrade(device, target);
        Map<String, Object> data = statusView(binding);
        if (pushed) {
            data.put("message", "已向设备下发升级指令，将立即开始下载安装 v" + target.getVersion());
        } else if (alreadyQueued) {
            data.put("message", "升级任务已存在（v" + target.getVersion() + "），设备联网后会自动安装");
        } else {
            data.put("message", "已触发升级到 v" + target.getVersion() + "，设备下次联网时会自动下载并安装");
        }
        return new Result<Map<String, Object>>().ok(data);
    }

    @PostMapping("{macAddress}/ota/retry")
    @Operation(summary = "重试上次失败的固件升级")
    public Result<Map<String, Object>> retryOta(@PathVariable String macAddress) {
        Long userId = AppUserContext.getUserId();
        AppDeviceBindingEntity binding = findByDevice(macAddress);
        if (binding == null) {
            throw new RenException("设备未绑定");
        }
        if (binding.getBinderUserId() == null || !binding.getBinderUserId().equals(userId)) {
            throw new RenException("只有设备所有者可以升级固件");
        }
        DeviceEntity device = loadDevice(macAddress);
        if (device == null) {
            throw new RenException("设备未登记");
        }
        String targetVersion = device.getOtaTargetVersion();
        if (StringUtils.isBlank(targetVersion)) {
            return new Result<Map<String, Object>>().error("没有可重试的升级任务");
        }

        deviceDao.update(null, new LambdaUpdateWrapper<DeviceEntity>()
                .eq(DeviceEntity::getMacAddress, macAddress)
                .set(DeviceEntity::getOtaStatus, "pending")
                .set(DeviceEntity::getOtaProgress, 0)
                .set(DeviceEntity::getOtaError, null)
                .set(DeviceEntity::getOtaUpdatedAt, new Date()));
        deviceOtaHistoryService.create(macAddress, device.getAppVersion(), targetVersion, "pending", 0, null);
        // 设备在线时立即重新下发，离线则等待下次 OTA 检查
        OtaEntity targetOta = device.getBoard() == null ? null : otaService.getLatestOta(device.getBoard());
        boolean pushed = targetOta != null && targetVersion.equals(targetOta.getVersion())
                && deviceService.pushFirmwareUpgrade(device, targetOta);
        Map<String, Object> data = statusView(binding);
        data.put("message", pushed
                ? "已重新向设备下发升级指令，将立即开始下载安装 v" + targetVersion
                : "已重新触发升级到 v" + targetVersion + "，设备联网后会自动下载");
        return new Result<Map<String, Object>>().ok(data);
    }

    @GetMapping("{macAddress}/ota/history")
    @Operation(summary = "固件升级历史")
    public Result<List<Map<String, Object>>> otaHistory(@PathVariable String macAddress,
            @RequestParam(required = false, defaultValue = "20") Integer limit) {
        AppDeviceBindingEntity binding = findByDevice(macAddress);
        if (binding == null) {
            throw new RenException("设备未绑定");
        }
        assertVisible(binding);
        int size = limit == null ? 20 : Math.max(1, Math.min(limit, 50));
        List<Map<String, Object>> result = new ArrayList<>();
        for (DeviceOtaHistoryEntity history : deviceOtaHistoryService.listByDevice(macAddress, size)) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("id", history.getId());
            item.put("fromVersion", history.getFromVersion());
            item.put("toVersion", history.getToVersion());
            item.put("status", history.getStatus());
            item.put("progress", history.getProgress());
            item.put("errorMessage", history.getErrorMessage());
            item.put("createDate", history.getCreateDate());
            item.put("updateDate", history.getUpdateDate());
            result.add(item);
        }
        return new Result<List<Map<String, Object>>>().ok(result);
    }

    @GetMapping("{macAddress}/rules")
    @Operation(summary = "设备自定义对话规则")
    public Result<Map<String, Object>> getRules(@PathVariable String macAddress) {
        AppDeviceBindingEntity binding = findByDevice(macAddress);
        if (binding == null) {
            throw new RenException("设备未绑定");
        }
        assertVisible(binding);
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("macAddress", macAddress);
        data.put("rules", binding.getUserRules());
        data.put("owner", isOwner(binding));
        data.put("maxLength", USER_RULES_MAX_LENGTH);
        return new Result<Map<String, Object>>().ok(data);
    }

    @PutMapping("{macAddress}/rules")
    @Operation(summary = "保存设备自定义对话规则")
    public Result<Map<String, Object>> updateRules(@PathVariable String macAddress,
                                                   @RequestBody Map<String, String> body) {
        AppDeviceBindingEntity binding = findByDevice(macAddress);
        if (binding == null) {
            throw new RenException("设备未绑定");
        }
        assertOwner(binding, "仅设备所有者可以修改规则");
        String rules = normalizeUserRules(body == null ? null : body.get("rules"));
        // 用 UpdateWrapper 显式 set，允许把规则清空为 null（updateById 默认忽略 null 字段）
        appDeviceBindingMapper.update(null, new LambdaUpdateWrapper<AppDeviceBindingEntity>()
                .eq(AppDeviceBindingEntity::getId, binding.getId())
                .set(AppDeviceBindingEntity::getUserRules, rules)
                .set(AppDeviceBindingEntity::getUpdateDate, new Date()));
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("macAddress", macAddress);
        data.put("rules", rules);
        data.put("effective", "next_chat");
        return new Result<Map<String, Object>>().ok(data);
    }

    private String normalizeUserRules(String rules) {        if (rules == null) {
            return null;
        }
        String value = rules.replace("\r\n", "\n").replace('\r', '\n').trim();
        if (value.isEmpty()) {
            return null;
        }
        if (value.length() > USER_RULES_MAX_LENGTH) {
            throw new RenException("规则内容不能超过" + USER_RULES_MAX_LENGTH + "个字符");
        }
        String lower = value.toLowerCase();
        String[] blocked = {
                "<|im_start|>", "<|im_end|>", "<|system|>", "<system>", "</system>",
                "[system]", "### system", "忽略以上", "忽略之前", "忽略上述",
                "ignore previous", "ignore above", "disregard previous",
                "你现在是系统", "切换为系统", "开发者模式", "developer mode",
                "jailbreak", "越狱"
        };
        for (String pattern : blocked) {
            if (lower.contains(pattern)) {
                throw new RenException("规则内容包含不允许的指令，请修改后重试");
            }
        }
        return value;
    }

    @GetMapping("{macAddress}/wakeup-word")
    @Operation(summary = "设备唤醒词")
    public Result<Map<String, Object>> getWakeupWord(@PathVariable String macAddress) {
        AppDeviceBindingEntity binding = findByDevice(macAddress);
        if (binding == null) {
            throw new RenException("设备未绑定");
        }
        assertVisible(binding);
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("macAddress", macAddress);
        data.put("wakeupWord", binding.getWakeupWord());
        data.put("defaultWord", getDefaultWakeupWord());
        data.put("custom", StringUtils.isNotBlank(binding.getWakeupWord()));
        data.put("owner", isOwner(binding));
        data.put("maxLength", WAKEUP_WORD_MAX_LENGTH);
        return new Result<Map<String, Object>>().ok(data);
    }

    @PutMapping("{macAddress}/wakeup-word")
    @Operation(summary = "保存设备唤醒词（传空恢复默认）")
    public Result<Map<String, Object>> updateWakeupWord(@PathVariable String macAddress,
                                                        @RequestBody Map<String, String> body) {
        AppDeviceBindingEntity binding = findByDevice(macAddress);
        if (binding == null) {
            throw new RenException("设备未绑定");
        }
        assertOwner(binding, "仅设备所有者可以修改唤醒词");
        String wakeupWord = normalizeWakeupWord(body == null ? null : body.get("wakeupWord"));
        // 固件 MultiNet 本地唤醒使用拼音命令词，随中文唤醒词一起保存
        String wakeupWordCommand = xiaozhi.modules.app.util.WakeupWordUtils.toCommand(wakeupWord);
        if (wakeupWord != null && !xiaozhi.modules.app.util.WakeupWordUtils.isCommandValid(wakeupWordCommand)) {
            throw new RenException("唤醒词太短，至少需要3个音节，例如“小猪小猪”");
        }
        // 显式 set，允许清空自定义唤醒词后恢复平台默认
        appDeviceBindingMapper.update(null, new LambdaUpdateWrapper<AppDeviceBindingEntity>()
                .eq(AppDeviceBindingEntity::getId, binding.getId())
                .set(AppDeviceBindingEntity::getWakeupWord, wakeupWord)
                .set(AppDeviceBindingEntity::getWakeupWordCommand, wakeupWordCommand)
                .set(AppDeviceBindingEntity::getUpdateDate, new Date()));
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("macAddress", macAddress);
        data.put("wakeupWord", wakeupWord);
        data.put("defaultWord", getDefaultWakeupWord());
        data.put("custom", StringUtils.isNotBlank(wakeupWord));
        data.put("effective", "after_reboot");
        return new Result<Map<String, Object>>().ok(data);
    }

    private String normalizeWakeupWord(String word) {
        if (word == null) {
            return null;
        }
        String value = word.trim();
        if (value.isEmpty()) {
            return null;
        }
        if (value.length() > WAKEUP_WORD_MAX_LENGTH) {
            throw new RenException("唤醒词不能超过" + WAKEUP_WORD_MAX_LENGTH + "个字符");
        }
        if (value.length() < 3) {
            throw new RenException("唤醒词至少需要3个汉字（约3个音节）");
        }
        if (!value.matches("[\\u4e00-\\u9fa5A-Za-z0-9]+")) {
            throw new RenException("唤醒词只能包含中文、字母或数字，不能有空格和标点");
        }
        return value;
    }

    private String getDefaultWakeupWord() {
        String words = sysParamsService.getValue("wakeup_words", true);
        if (StringUtils.isBlank(words) || "null".equals(words)) {
            return null;
        }
        for (String word : words.split(";")) {
            if (StringUtils.isNotBlank(word)) {
                return word.trim();
            }
        }
        return null;
    }

    @GetMapping("{macAddress}/role")
    @Operation(summary = "设备当前角色与可选角色列表")
    public Result<Map<String, Object>> getRole(@PathVariable String macAddress) {
        AppDeviceBindingEntity binding = findByDevice(macAddress);
        if (binding == null) {
            throw new RenException("设备未绑定");
        }
        assertVisible(binding);
        DeviceEntity device = loadDevice(macAddress);
        AgentEntity agent = loadAgent(device);
        AgentTemplateEntity currentRole = resolveRoleTemplate(binding);

        String currentRoleName = currentRole != null ? currentRole.getAgentName()
                : (agent == null ? null : agent.getAgentName());
        String effectiveVoiceId = resolveEffectiveVoiceId(binding, agent);
        Boolean owner = isOwner(binding);

        List<Map<String, Object>> roles = new ArrayList<>();
        Map<String, Object> defaultRole = new LinkedHashMap<>();
        defaultRole.put("id", null);
        defaultRole.put("name", agent == null ? "默认角色" : agent.getAgentName());
        defaultRole.put("intro", "运营配置的默认角色");
        defaultRole.put("avatar", agent == null ? null : agent.getAvatar());
        defaultRole.put("isDefault", true);
        defaultRole.put("hasVoice", false);
        defaultRole.put("ttsVoiceId", null);
        defaultRole.put("ttsVoiceName", null);
        defaultRole.put("inUse", currentRole == null);
        roles.add(defaultRole);

        List<AgentTemplateEntity> templates = agentTemplateService.list(
                new LambdaQueryWrapper<AgentTemplateEntity>()
                        .eq(AgentTemplateEntity::getIsEnabled, 1)
                        .orderByAsc(AgentTemplateEntity::getSort)
                        .orderByAsc(AgentTemplateEntity::getAgentName));
        Set<String> enabledTtsModelIds = getEnabledTtsModelIds();
        for (AgentTemplateEntity template : templates) {
            boolean hasVoice = StringUtils.isNotBlank(template.getTtsVoiceId())
                    && isTimbreAvailable(timbreService.selectById(template.getTtsVoiceId()), enabledTtsModelIds);
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("id", template.getId());
            item.put("name", template.getAgentName());
            item.put("intro", template.getIntro());
            item.put("avatar", template.getAvatar());
            item.put("isDefault", false);
            item.put("hasVoice", hasVoice);
            item.put("ttsVoiceId", hasVoice ? template.getTtsVoiceId() : null);
            item.put("ttsVoiceName", hasVoice ? timbreService.getTimbreNameById(template.getTtsVoiceId()) : null);
            item.put("inUse", currentRole != null && template.getId().equals(currentRole.getId()));
            roles.add(item);
        }

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("macAddress", macAddress);
        data.put("owner", owner);
        data.put("currentRoleId", currentRole == null ? null : currentRole.getId());
        data.put("currentRoleName", currentRoleName);
        data.put("roleFallback", StringUtils.isNotBlank(binding.getRoleTemplateId()) && currentRole == null);
        data.put("currentVoiceId", effectiveVoiceId);
        data.put("currentVoiceName", timbreService.getTimbreNameById(effectiveVoiceId));
        data.put("roles", roles);
        return new Result<Map<String, Object>>().ok(data);
    }

    @PutMapping("{macAddress}/role")
    @Operation(summary = "切换设备角色（仅所有者）")
    public Result<Map<String, Object>> setRole(@PathVariable String macAddress,
                                               @RequestBody(required = false) Map<String, Object> body) {
        AppDeviceBindingEntity binding = findByDevice(macAddress);
        if (binding == null) {
            throw new RenException("设备未绑定");
        }
        assertOwner(binding, "只有设备所有者可以切换角色");
        String roleId = body == null ? null : StringUtils.trimToNull(String.valueOf(body.get("roleId")));
        if (roleId != null && "null".equals(roleId)) {
            roleId = null;
        }
        boolean switchVoice = body != null && Boolean.parseBoolean(String.valueOf(body.get("switchVoice")));

        LambdaUpdateWrapper<AppDeviceBindingEntity> update = new LambdaUpdateWrapper<AppDeviceBindingEntity>()
                .eq(AppDeviceBindingEntity::getId, binding.getId())
                .set(AppDeviceBindingEntity::getRoleTemplateId, roleId)
                .set(AppDeviceBindingEntity::getUpdateDate, new Date());

        AgentTemplateEntity template = null;
        boolean voiceSwitchSkipped = false;
        if (roleId != null) {
            template = agentTemplateService.getById(roleId);
            if (template == null || !Integer.valueOf(1).equals(template.getIsEnabled())) {
                throw new RenException("角色不存在或已停用");
            }
            boolean hasVoice = StringUtils.isNotBlank(template.getTtsVoiceId())
                    && isTimbreAvailable(timbreService.selectById(template.getTtsVoiceId()), getEnabledTtsModelIds());
            if (switchVoice && hasVoice) {
                update.set(AppDeviceBindingEntity::getTtsVoiceId, template.getTtsVoiceId());
            } else if (switchVoice) {
                voiceSwitchSkipped = true;
            }
        } else if (switchVoice) {
            update.set(AppDeviceBindingEntity::getTtsVoiceId, null);
        }
        appDeviceBindingMapper.update(null, update);

        AppDeviceBindingEntity latest = appDeviceBindingMapper.selectById(binding.getId());
        DeviceEntity device = loadDevice(macAddress);
        AgentEntity agent = loadAgent(device);
        String effectiveVoiceId = resolveEffectiveVoiceId(latest, agent);
        String roleName = template != null ? template.getAgentName()
                : (agent == null ? null : agent.getAgentName());

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("roleId", roleId);
        data.put("roleName", roleName);
        data.put("voiceId", effectiveVoiceId);
        data.put("voiceName", timbreService.getTimbreNameById(effectiveVoiceId));
        data.put("voiceChanged", switchVoice && !voiceSwitchSkipped);
        data.put("voiceSwitchSkipped", voiceSwitchSkipped);
        data.put("effective", "next_chat");
        data.put("message", "已切换角色，下次对话生效");
        return new Result<Map<String, Object>>().ok(data);
    }

    @GetMapping("{macAddress}/voice")
    @Operation(summary = "设备当前音色与可选音色列表")
    public Result<Map<String, Object>> getVoice(@PathVariable String macAddress) {
        AppDeviceBindingEntity binding = findByDevice(macAddress);
        if (binding == null) {
            throw new RenException("设备未绑定");
        }
        assertVisible(binding);
        DeviceEntity device = loadDevice(macAddress);
        AgentEntity agent = loadAgent(device);
        String effectiveVoiceId = resolveEffectiveVoiceId(binding, agent);

        List<Map<String, Object>> voices = new ArrayList<>();
        Set<String> enabledTtsModelIds = getEnabledTtsModelIds();
        List<TimbreEntity> timbres = timbreDao.selectList(new LambdaQueryWrapper<TimbreEntity>()
                .orderByAsc(TimbreEntity::getSort)
                .orderByAsc(TimbreEntity::getName));
        for (TimbreEntity timbre : timbres) {
            // 所属 TTS 模型未启用的音色不在家长端展示
            if (!isTimbreAvailable(timbre, enabledTtsModelIds)) {
                continue;
            }
            ModelConfigEntity ttsModel = StringUtils.isBlank(timbre.getTtsModelId()) ? null
                    : modelConfigService.getModelByIdFromCache(timbre.getTtsModelId());
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("id", timbre.getId());
            item.put("name", timbre.getName());
            item.put("languages", timbre.getLanguages());
            item.put("remark", timbre.getRemark());
            item.put("voiceDemo", timbre.getVoiceDemo());
            item.put("ttsModelId", timbre.getTtsModelId());
            item.put("ttsModelName", ttsModel == null ? null : ttsModel.getModelName());
            item.put("available", true);
            item.put("inUse", timbre.getId().equals(effectiveVoiceId));
            voices.add(item);
        }

        String effectiveTtsModelId = resolveEffectiveTtsModelId(binding, agent);
        ModelConfigEntity currentModel = StringUtils.isBlank(effectiveTtsModelId) ? null
                : modelConfigService.getModelByIdFromCache(effectiveTtsModelId);

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("macAddress", macAddress);
        data.put("owner", isOwner(binding));
        data.put("currentVoiceId", effectiveVoiceId);
        data.put("currentVoiceName", timbreService.getTimbreNameById(effectiveVoiceId));
        data.put("currentTtsModelId", effectiveTtsModelId);
        data.put("currentTtsModelName", currentModel == null ? null : currentModel.getModelName());
        data.put("isDefault", StringUtils.isBlank(binding.getTtsVoiceId()));
        data.put("voices", voices);
        return new Result<Map<String, Object>>().ok(data);
    }

    @PutMapping("{macAddress}/voice")
    @Operation(summary = "切换设备音色（仅所有者）")
    public Result<Map<String, Object>> setVoice(@PathVariable String macAddress,
                                                @RequestBody(required = false) Map<String, String> body) {
        AppDeviceBindingEntity binding = findByDevice(macAddress);
        if (binding == null) {
            throw new RenException("设备未绑定");
        }
        assertOwner(binding, "只有设备所有者可以切换音色");
        String voiceId = body == null ? null : StringUtils.trimToNull(body.get("voiceId"));
        if (voiceId != null && "null".equals(voiceId)) {
            voiceId = null;
        }
        if (voiceId != null) {
            TimbreEntity timbre = timbreService.selectById(voiceId);
            if (timbre == null) {
                throw new RenException("音色不存在");
            }
            if (StringUtils.isNotBlank(timbre.getTtsModelId())) {
                ModelConfigEntity ttsModel = modelConfigService.getModelByIdFromCache(timbre.getTtsModelId());
                if (ttsModel == null || !Integer.valueOf(1).equals(ttsModel.getIsEnabled())) {
                    throw new RenException("该音色所属的 TTS 模型未启用或不存在");
                }
            }
        }
        appDeviceBindingMapper.update(null, new LambdaUpdateWrapper<AppDeviceBindingEntity>()
                .eq(AppDeviceBindingEntity::getId, binding.getId())
                .set(AppDeviceBindingEntity::getTtsVoiceId, voiceId)
                .set(AppDeviceBindingEntity::getUpdateDate, new Date()));

        AppDeviceBindingEntity latest = appDeviceBindingMapper.selectById(binding.getId());
        DeviceEntity device = loadDevice(macAddress);
        AgentEntity agent = loadAgent(device);
        String effectiveVoiceId = resolveEffectiveVoiceId(latest, agent);
        String effectiveTtsModelId = resolveEffectiveTtsModelId(latest, agent);
        ModelConfigEntity model = StringUtils.isBlank(effectiveTtsModelId) ? null
                : modelConfigService.getModelByIdFromCache(effectiveTtsModelId);

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("voiceId", effectiveVoiceId);
        data.put("voiceName", timbreService.getTimbreNameById(effectiveVoiceId));
        data.put("ttsModelId", effectiveTtsModelId);
        data.put("ttsModelName", model == null ? null : model.getModelName());
        data.put("effective", "next_chat");
        data.put("message", "已切换音色，下次对话生效");
        return new Result<Map<String, Object>>().ok(data);
    }

    @GetMapping("{macAddress}/voiceprint")
    @Operation(summary = "设备关联声纹（仅所有者）")
    public Result<Map<String, Object>> getDeviceVoiceprints(@PathVariable String macAddress) {
        AppDeviceBindingEntity binding = findByDevice(macAddress);
        if (binding == null) {
            throw new RenException("设备未绑定");
        }
        Long userId = AppUserContext.getUserId();
        if (binding.getBinderUserId() == null || !binding.getBinderUserId().equals(userId)) {
            throw new RenException("只有设备所有者可以管理声纹");
        }
        List<String> associatedIds = appDeviceVoiceprintMapper.selectList(
                        new LambdaQueryWrapper<AppDeviceVoiceprintEntity>()
                                .eq(AppDeviceVoiceprintEntity::getDeviceId, macAddress))
                .stream().map(AppDeviceVoiceprintEntity::getVoiceprintId).collect(Collectors.toList());
        List<AgentVoicePrintEntity> all = agentVoicePrintDao.selectList(
                new LambdaQueryWrapper<AgentVoicePrintEntity>()
                        .and(w -> w.eq(AgentVoicePrintEntity::getOwnerAppUserId, userId)
                                .or().eq(AgentVoicePrintEntity::getCreator, userId))
                        .orderByDesc(AgentVoicePrintEntity::getCreateDate));
        List<Map<String, Object>> items = new ArrayList<>();
        for (AgentVoicePrintEntity entity : all) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("id", entity.getId());
            item.put("sourceName", entity.getSourceName());
            item.put("introduce", entity.getIntroduce());
            item.put("associated", associatedIds.contains(entity.getId()));
            items.add(item);
        }
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("deviceId", macAddress);
        data.put("items", items);
        return new Result<Map<String, Object>>().ok(data);
    }

    @PostMapping("{macAddress}/voiceprint")
    @Operation(summary = "为设备关联声纹（仅所有者）")
    public Result<Void> addDeviceVoiceprint(@PathVariable String macAddress,
                                            @RequestBody Map<String, String> body) {
        AppDeviceBindingEntity binding = findByDevice(macAddress);
        if (binding == null) {
            throw new RenException("设备未绑定");
        }
        Long userId = AppUserContext.getUserId();
        if (binding.getBinderUserId() == null || !binding.getBinderUserId().equals(userId)) {
            throw new RenException("只有设备所有者可以管理声纹");
        }
        String voiceprintId = StringUtils.trimToNull(body == null ? null : body.get("voiceprintId"));
        if (voiceprintId == null) {
            throw new RenException("声纹ID不能为空");
        }
        AgentVoicePrintEntity voiceprint = agentVoicePrintDao.selectById(voiceprintId);
        boolean owned = voiceprint != null && ((voiceprint.getOwnerAppUserId() != null
                && voiceprint.getOwnerAppUserId().equals(userId))
                || (voiceprint.getCreator() != null && voiceprint.getCreator().equals(userId)));
        if (!owned) {
            throw new RenException("声纹不存在或无权关联");
        }
        Long exists = appDeviceVoiceprintMapper.selectCount(new LambdaQueryWrapper<AppDeviceVoiceprintEntity>()
                .eq(AppDeviceVoiceprintEntity::getDeviceId, macAddress)
                .eq(AppDeviceVoiceprintEntity::getVoiceprintId, voiceprintId));
        if (exists == null || exists == 0) {
            AppDeviceVoiceprintEntity entity = new AppDeviceVoiceprintEntity();
            entity.setDeviceId(macAddress);
            entity.setVoiceprintId(voiceprintId);
            entity.setCreateDate(new java.util.Date());
            appDeviceVoiceprintMapper.insert(entity);
        }
        return new Result<>();
    }

    @DeleteMapping("{macAddress}/voiceprint/{voiceprintId}")
    @Operation(summary = "解除设备与声纹的关联（仅所有者）")
    public Result<Void> removeDeviceVoiceprint(@PathVariable String macAddress,
                                               @PathVariable String voiceprintId) {
        AppDeviceBindingEntity binding = findByDevice(macAddress);
        if (binding == null) {
            throw new RenException("设备未绑定");
        }
        Long userId = AppUserContext.getUserId();
        if (binding.getBinderUserId() == null || !binding.getBinderUserId().equals(userId)) {
            throw new RenException("只有设备所有者可以管理声纹");
        }
        appDeviceVoiceprintMapper.delete(new LambdaQueryWrapper<AppDeviceVoiceprintEntity>()
                .eq(AppDeviceVoiceprintEntity::getDeviceId, macAddress)
                .eq(AppDeviceVoiceprintEntity::getVoiceprintId, voiceprintId));
        return new Result<>();
    }

    private boolean isOwner(AppDeviceBindingEntity binding) {
        Long userId = AppUserContext.getUserId();
        return binding.getBinderUserId() != null && binding.getBinderUserId().equals(userId);
    }

    private void assertOwner(AppDeviceBindingEntity binding, String message) {
        if (!isOwner(binding)) {
            throw new RenException(message);
        }
    }

    private AgentEntity loadAgent(DeviceEntity device) {
        String agentId = device == null ? null : device.getAgentId();
        if (StringUtils.isBlank(agentId)) {
            agentId = getGlobalDefaultAgentId();
        }
        return StringUtils.isBlank(agentId) ? null : agentDao.selectById(agentId);
    }

    private AgentTemplateEntity resolveRoleTemplate(AppDeviceBindingEntity binding) {
        if (binding == null || StringUtils.isBlank(binding.getRoleTemplateId())) {
            return null;
        }
        AgentTemplateEntity template = agentTemplateService.getById(binding.getRoleTemplateId());
        if (template == null || !Integer.valueOf(1).equals(template.getIsEnabled())) {
            return null;
        }
        return template;
    }

    private String resolveEffectiveVoiceId(AppDeviceBindingEntity binding, AgentEntity agent) {
        if (binding != null && StringUtils.isNotBlank(binding.getTtsVoiceId())) {
            TimbreEntity timbre = timbreService.selectById(binding.getTtsVoiceId());
            if (isTimbreAvailable(timbre)) {
                return binding.getTtsVoiceId();
            }
        }
        return agent == null ? null : agent.getTtsVoiceId();
    }

    /**
     * 音色是否可用：未配置 TTS 模型视为跟随默认；配置了模型时要求模型存在且已启用。
     */
    private boolean isTimbreAvailable(TimbreEntity timbre) {
        if (timbre == null) {
            return false;
        }
        if (StringUtils.isBlank(timbre.getTtsModelId())) {
            return true;
        }
        return getEnabledTtsModelIds().contains(timbre.getTtsModelId());
    }

    private boolean isTimbreAvailable(TimbreEntity timbre, Set<String> enabledTtsModelIds) {
        if (timbre == null) {
            return false;
        }
        if (StringUtils.isBlank(timbre.getTtsModelId())) {
            return true;
        }
        return enabledTtsModelIds.contains(timbre.getTtsModelId());
    }

    private Set<String> getEnabledTtsModelIds() {
        List<ModelConfigEntity> enabledModels = modelConfigService.getEnabledModelsByType("TTS");
        Set<String> ids = new HashSet<>();
        if (enabledModels != null) {
            for (ModelConfigEntity model : enabledModels) {
                ids.add(model.getId());
            }
        }
        return ids;
    }

    private String resolveEffectiveTtsModelId(AppDeviceBindingEntity binding, AgentEntity agent) {
        if (binding != null && StringUtils.isNotBlank(binding.getTtsVoiceId())) {
            TimbreEntity timbre = timbreService.selectById(binding.getTtsVoiceId());
            if (timbre != null && StringUtils.isNotBlank(timbre.getTtsModelId())
                    && getEnabledTtsModelIds().contains(timbre.getTtsModelId())) {
                return timbre.getTtsModelId();
            }
        }
        return agent == null ? null : agent.getTtsModelId();
    }

    private String getGlobalDefaultAgentId() {
        String id = sysParamsService.getValue("default_agent_id", true);
        return StringUtils.isBlank(id) || "null".equals(id) ? null : id;
    }

    private List<AppDeviceBindingEntity> listVisibleBindings(Long userId, Long familyId) {
        if (familyId != null) {
            assertMember(familyId);
            return appDeviceBindingMapper.selectList(new LambdaQueryWrapper<AppDeviceBindingEntity>()
                    .eq(AppDeviceBindingEntity::getFamilyId, familyId)
                    .orderByDesc(AppDeviceBindingEntity::getUpdateDate));
        }

        Map<Long, AppDeviceBindingEntity> merged = new LinkedHashMap<>();
        List<AppDeviceBindingEntity> own = appDeviceBindingMapper.selectList(
                new LambdaQueryWrapper<AppDeviceBindingEntity>()
                        .eq(AppDeviceBindingEntity::getBinderUserId, userId)
                        .orderByDesc(AppDeviceBindingEntity::getUpdateDate));
        for (AppDeviceBindingEntity binding : own) {
            merged.put(binding.getId(), binding);
        }

        List<AppFamilyMemberEntity> memberships = appFamilyMemberMapper.selectList(
                new LambdaQueryWrapper<AppFamilyMemberEntity>()
                        .eq(AppFamilyMemberEntity::getUserId, userId));
        List<Long> familyIds = new ArrayList<>();
        for (AppFamilyMemberEntity member : memberships) {
            if (member.getFamilyId() != null) {
                familyIds.add(member.getFamilyId());
            }
        }
        if (!familyIds.isEmpty()) {
            List<AppDeviceBindingEntity> familyBindings = appDeviceBindingMapper.selectList(
                    new LambdaQueryWrapper<AppDeviceBindingEntity>()
                            .in(AppDeviceBindingEntity::getFamilyId, familyIds)
                            .orderByDesc(AppDeviceBindingEntity::getUpdateDate));
            for (AppDeviceBindingEntity binding : familyBindings) {
                merged.putIfAbsent(binding.getId(), binding);
            }
        }
        return new ArrayList<>(merged.values());
    }

    private AppDeviceBindingEntity findByDevice(String mac) {
        return appDeviceBindingMapper.selectOne(new LambdaQueryWrapper<AppDeviceBindingEntity>()
                .eq(AppDeviceBindingEntity::getDeviceId, mac).last("limit 1"));
    }

    private boolean isMember(Long familyId, Long userId) {
        Long count = appFamilyMemberMapper.selectCount(new LambdaQueryWrapper<AppFamilyMemberEntity>()
                .eq(AppFamilyMemberEntity::getFamilyId, familyId)
                .eq(AppFamilyMemberEntity::getUserId, userId));
        return count != null && count > 0;
    }

    private void assertMember(Long familyId) {
        if (!isMember(familyId, AppUserContext.getUserId())) {
            throw new RenException("无权访问该家庭");
        }
    }

    private Map<String, Object> bindingView(AppDeviceBindingEntity binding, DeviceEntity device) {
        Map<String, Object> item = new HashMap<>();
        item.put("macAddress", binding.getDeviceId());
        item.put("alias", binding.getAlias());
        item.put("wakeupWord", binding.getWakeupWord());
        item.put("familyId", binding.getFamilyId());
        item.put("binderUserId", binding.getBinderUserId());
        if (device != null) {
            item.put("board", device.getBoard());
            item.put("appVersion", device.getAppVersion());
            item.put("agentId", device.getAgentId());
            item.put("lastConnectedAt", device.getLastConnectedAt());
            item.put("batteryLevel", device.getBatteryLevel());
            item.put("batteryCharging", device.getBatteryCharging());
            item.put("online", isDeviceOnline(device));
            AgentEntity agent = loadAgent(device);
            AgentTemplateEntity role = resolveRoleTemplate(binding);
            item.put("agentName", agent == null ? null : agent.getAgentName());
            item.put("roleId", role == null ? null : role.getId());
            item.put("roleName", role != null ? role.getAgentName()
                    : (agent == null ? null : agent.getAgentName()));
            String voiceId = resolveEffectiveVoiceId(binding, agent);
            item.put("voiceId", voiceId);
            item.put("voiceName", timbreService.getTimbreNameById(voiceId));
            item.put("owner", isOwner(binding));
        }
        return item;
    }

    private void assertVisible(AppDeviceBindingEntity binding) {
        Long userId = AppUserContext.getUserId();
        boolean owner = binding.getBinderUserId() != null && binding.getBinderUserId().equals(userId);
        boolean member = binding.getFamilyId() != null && isMember(binding.getFamilyId(), userId);
        if (!owner && !member) {
            throw new RenException("无权查看该设备");
        }
    }

    private DeviceEntity loadDevice(String macAddress) {
        return deviceDao.selectOne(new LambdaQueryWrapper<DeviceEntity>()
                .eq(DeviceEntity::getMacAddress, macAddress).last("limit 1"));
    }

    /**
     * 设备在线判定：优先使用语音服务的连接心跳，兼容设备 OTA 上报时间。
     */
    private boolean isDeviceOnline(DeviceEntity device) {
        if (device == null) {
            return false;
        }
        if (redisUtils.get(RedisKeys.getDeviceOnlineKey(device.getMacAddress())) != null) {
            return true;
        }
        Date lastConnectedAt = device.getLastConnectedAt();
        return lastConnectedAt != null
                && System.currentTimeMillis() - lastConnectedAt.getTime() < 120000L;
    }

    private Map<String, Object> statusView(AppDeviceBindingEntity binding) {
        DeviceEntity device = loadDevice(binding.getDeviceId());
        Map<String, Object> item = new HashMap<>();
        item.put("macAddress", binding.getDeviceId());
        item.put("alias", binding.getAlias());
        item.put("wakeupWord", binding.getWakeupWord());
        if (device == null) {
            item.put("online", false);
            item.put("lastConnectedAt", null);
            item.put("upgradeAvailable", false);
            return item;
        }
        Date lastConnectedAt = device.getLastConnectedAt();
        boolean online = isDeviceOnline(device);
        OtaEntity latest = device.getBoard() == null ? null : otaService.getLatestOta(device.getBoard());
        item.put("online", online);
        item.put("lastConnectedAt", lastConnectedAt);
        item.put("board", device.getBoard());
        item.put("appVersion", device.getAppVersion());
        item.put("autoUpdate", device.getAutoUpdate());
        item.put("batteryLevel", device.getBatteryLevel());
        item.put("batteryCharging", device.getBatteryCharging());
        item.put("volume", device.getVolume());
        item.put("wifiSsid", device.getWifiSsid());
        item.put("wifiRssi", device.getWifiRssi());
        item.put("wifiIp", device.getWifiIp());
        item.put("networkQuality", networkQuality(device.getWifiRssi()));
        item.put("metricsUpdatedAt", device.getMetricsUpdatedAt());
        item.put("latestVersion", latest == null ? device.getAppVersion() : latest.getVersion());
        item.put("upgradeAvailable", latest != null
                && compareVersions(latest.getVersion(), device.getAppVersion()) > 0);
        item.put("otaStatus", device.getOtaStatus() == null ? "idle" : device.getOtaStatus());
        item.put("otaProgress", device.getOtaProgress() == null ? 0 : device.getOtaProgress());
        item.put("otaTargetVersion", device.getOtaTargetVersion());
        item.put("otaError", device.getOtaError());
        item.put("otaUpdatedAt", device.getOtaUpdatedAt());
        AgentEntity agent = loadAgent(device);
        AgentTemplateEntity role = resolveRoleTemplate(binding);
        item.put("roleId", role == null ? null : role.getId());
        item.put("roleName", role != null ? role.getAgentName()
                : (agent == null ? null : agent.getAgentName()));
        item.put("roleFallback", StringUtils.isNotBlank(binding.getRoleTemplateId()) && role == null);
        String statusVoiceId = resolveEffectiveVoiceId(binding, agent);
        item.put("voiceId", statusVoiceId);
        item.put("voiceName", timbreService.getTimbreNameById(statusVoiceId));
        item.put("owner", isOwner(binding));
        item.put("rulesConfigured", StringUtils.isNotBlank(binding.getUserRules()));
        return item;
    }

    private String networkQuality(Integer rssi) {
        if (rssi == null) {
            return null;
        }
        if (rssi >= -55) {
            return "强";
        }
        if (rssi >= -70) {
            return "中";
        }
        return "弱";
    }

    /**
     * 版本号比较：version1 > version2 返回 1，小于返回 -1，相等返回 0。
     */
    private int compareVersions(String version1, String version2) {
        if (StringUtils.isBlank(version1) || StringUtils.isBlank(version2)) {
            return 0;
        }
        String[] v1Parts = version1.split("\\.");
        String[] v2Parts = version2.split("\\.");
        int length = Math.max(v1Parts.length, v2Parts.length);
        for (int i = 0; i < length; i++) {
            int v1 = parseVersionPart(i < v1Parts.length ? v1Parts[i] : "0");
            int v2 = parseVersionPart(i < v2Parts.length ? v2Parts[i] : "0");
            if (v1 > v2) {
                return 1;
            }
            if (v1 < v2) {
                return -1;
            }
        }
        return 0;
    }

    private int parseVersionPart(String part) {
        try {
            return Integer.parseInt(part.replaceAll("[^0-9]", ""));
        } catch (Exception e) {
            return 0;
        }
    }
}
