package xiaozhi.modules.app.controller;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedHashMap;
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
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.AllArgsConstructor;
import xiaozhi.common.exception.RenException;
import xiaozhi.common.utils.Result;
import xiaozhi.modules.agent.dao.AgentVoicePrintDao;
import xiaozhi.modules.agent.entity.AgentVoicePrintEntity;
import xiaozhi.modules.agent.service.AgentVoicePrintService;
import xiaozhi.modules.app.context.AppUserContext;
import xiaozhi.modules.app.dao.AppDeviceVoiceprintMapper;
import xiaozhi.modules.app.entity.AppDeviceVoiceprintEntity;

/**
 * 家长端-声纹管理。
 * 声纹归属家长用户，可关联到任意多台设备；运营后台不可见。
 */
@RestController
@RequestMapping("app/voiceprint")
@Tag(name = "家长端-声纹")
@AllArgsConstructor
public class AppVoicePrintController {

    private final AgentVoicePrintDao agentVoicePrintDao;
    private final AgentVoicePrintService agentVoicePrintService;
    private final AppDeviceVoiceprintMapper appDeviceVoiceprintMapper;

    @GetMapping
    @Operation(summary = "我的声纹列表（可按智能体过滤）")
    public Result<List<Map<String, Object>>> list(@RequestParam(required = false) String agentId) {
        Long userId = AppUserContext.getUserId();
        LambdaQueryWrapper<AgentVoicePrintEntity> wrapper = new LambdaQueryWrapper<AgentVoicePrintEntity>()
                .and(w -> w.eq(AgentVoicePrintEntity::getOwnerAppUserId, userId)
                        .or().eq(AgentVoicePrintEntity::getCreator, userId))
                .orderByDesc(AgentVoicePrintEntity::getCreateDate);
        if (StringUtils.isNotBlank(agentId)) {
            wrapper.eq(AgentVoicePrintEntity::getAgentId, agentId);
        }
        List<AgentVoicePrintEntity> list = agentVoicePrintDao.selectList(wrapper);
        List<Map<String, Object>> result = new ArrayList<>();
        for (AgentVoicePrintEntity entity : list) {
            result.add(view(entity));
        }
        return new Result<List<Map<String, Object>>>().ok(result);
    }

    @PostMapping
    @Operation(summary = "录音录入声纹（multipart：sourceName/introduce/file，可选 agentId、deviceId）")
    public Result<Map<String, Object>> create(@RequestParam(required = false) String agentId,
                                              @RequestParam(required = false) String deviceId,
                                              @RequestParam String sourceName,
                                              @RequestParam(required = false) String introduce,
                                              @RequestPart("file") MultipartFile file) {
        Long userId = AppUserContext.getUserId();
        if (StringUtils.isBlank(sourceName)) {
            throw new RenException("请填写声纹名称");
        }
        if (file == null || file.isEmpty()) {
            throw new RenException("录音文件不能为空");
        }
        byte[] audio;
        try {
            audio = file.getBytes();
        } catch (IOException e) {
            throw new RenException("读取录音失败");
        }
        String voiceprintId = agentVoicePrintService.insertFromBytes(StringUtils.trimToEmpty(agentId),
                StringUtils.trim(sourceName), StringUtils.trimToNull(introduce), audio, userId);
        if (StringUtils.isBlank(voiceprintId)) {
            return new Result<Map<String, Object>>().error("声纹录入失败");
        }
        // 录入后直接关联到指定设备
        if (StringUtils.isNotBlank(deviceId)) {
            associateDevice(deviceId, voiceprintId);
        }
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("id", voiceprintId);
        data.put("sourceName", sourceName);
        return new Result<Map<String, Object>>().ok(data);
    }

    @PutMapping("{id}")
    @Operation(summary = "修改声纹命名与描述")
    public Result<Void> update(@PathVariable String id, @RequestBody Map<String, String> body) {
        boolean ok = agentVoicePrintService.updateInfo(id, body.get("sourceName"), body.get("introduce"),
                AppUserContext.getUserId());
        if (!ok) {
            return new Result<Void>().error("声纹不存在或无权修改");
        }
        return new Result<>();
    }

    @DeleteMapping("{id}")
    @Operation(summary = "删除声纹")
    public Result<Void> delete(@PathVariable String id) {
        boolean ok = agentVoicePrintService.deleteByCreator(id, AppUserContext.getUserId());
        if (!ok) {
            return new Result<Void>().error("声纹不存在或无权删除");
        }
        // 同步移除设备关联
        appDeviceVoiceprintMapper.delete(new LambdaQueryWrapper<AppDeviceVoiceprintEntity>()
                .eq(AppDeviceVoiceprintEntity::getVoiceprintId, id));
        return new Result<>();
    }

    private void associateDevice(String deviceId, String voiceprintId) {
        Long exists = appDeviceVoiceprintMapper.selectCount(new LambdaQueryWrapper<AppDeviceVoiceprintEntity>()
                .eq(AppDeviceVoiceprintEntity::getDeviceId, deviceId)
                .eq(AppDeviceVoiceprintEntity::getVoiceprintId, voiceprintId));
        if (exists != null && exists > 0) {
            return;
        }
        AppDeviceVoiceprintEntity entity = new AppDeviceVoiceprintEntity();
        entity.setDeviceId(deviceId);
        entity.setVoiceprintId(voiceprintId);
        entity.setCreateDate(new Date());
        appDeviceVoiceprintMapper.insert(entity);
    }

    private Map<String, Object> view(AgentVoicePrintEntity entity) {
        Map<String, Object> item = new LinkedHashMap<>();
        item.put("id", entity.getId());
        item.put("sourceName", entity.getSourceName());
        item.put("introduce", entity.getIntroduce());
        item.put("agentId", entity.getAgentId());
        item.put("createDate", entity.getCreateDate());
        return item;
    }
}
