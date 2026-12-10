package xiaozhi.modules.app.controller;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.apache.commons.lang3.StringUtils;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.AllArgsConstructor;
import xiaozhi.common.exception.RenException;
import xiaozhi.common.utils.JsonUtils;
import xiaozhi.common.utils.Result;
import xiaozhi.modules.agent.dao.AiAgentChatHistoryDao;
import xiaozhi.modules.agent.dto.AgentChatSessionDTO;
import xiaozhi.modules.agent.entity.AgentChatHistoryEntity;
import xiaozhi.modules.app.service.AppDeviceAccessService;

/**
 * 家长端-对话记录
 * 聊天记录按设备 MAC 存储，家长只能查看自己绑定或家庭内设备的记录。
 */
@RestController
@RequestMapping("app/device/{macAddress}/chat")
@Tag(name = "家长端-对话记录")
@AllArgsConstructor
public class AppChatController {

    private final AppDeviceAccessService appDeviceAccessService;
    private final AiAgentChatHistoryDao aiAgentChatHistoryDao;

    @GetMapping("sessions")
    @Operation(summary = "会话列表")
    public Result<List<Map<String, Object>>> sessions(@PathVariable String macAddress,
            @RequestParam(required = false, defaultValue = "30") Integer limit) {
        appDeviceAccessService.assertAccessible(macAddress);
        int size = limit == null ? 30 : Math.max(1, Math.min(limit, 100));

        List<AgentChatSessionDTO> sessions = aiAgentChatHistoryDao.selectSessionListByMac(macAddress, size);
        List<Map<String, Object>> result = new ArrayList<>();
        for (AgentChatSessionDTO session : sessions) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("sessionId", session.getSessionId());
            item.put("lastMessage", extractContent(session.getLastMessage()));
            item.put("chatCount", session.getChatCount());
            item.put("lastAt", session.getCreatedAtTimestamp());
            result.add(item);
        }
        return new Result<List<Map<String, Object>>>().ok(result);
    }

    @GetMapping("history")
    @Operation(summary = "会话消息列表")
    public Result<List<Map<String, Object>>> history(@PathVariable String macAddress,
            @RequestParam String sessionId,
            @RequestParam(required = false, defaultValue = "200") Integer limit) {
        appDeviceAccessService.assertAccessible(macAddress);
        if (StringUtils.isBlank(sessionId)) {
            throw new RenException("会话ID不能为空");
        }
        int size = limit == null ? 200 : Math.max(1, Math.min(limit, 500));

        List<AgentChatHistoryEntity> records = aiAgentChatHistoryDao.selectList(
                new LambdaQueryWrapper<AgentChatHistoryEntity>()
                        .eq(AgentChatHistoryEntity::getMacAddress, macAddress)
                        .eq(AgentChatHistoryEntity::getSessionId, sessionId)
                        .in(AgentChatHistoryEntity::getChatType, (byte) 1, (byte) 2)
                        .orderByDesc(AgentChatHistoryEntity::getCreatedAt)
                        .orderByDesc(AgentChatHistoryEntity::getId)
                        .last("limit " + size));

        List<Map<String, Object>> result = new ArrayList<>();
        for (int i = records.size() - 1; i >= 0; i--) {
            AgentChatHistoryEntity record = records.get(i);
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("id", record.getId());
            item.put("chatType", record.getChatType());
            item.put("content", extractContent(record.getContent()));
            item.put("createdAt", record.getCreatedAt() == null ? null : record.getCreatedAt().getTime());
            result.add(item);
        }
        return new Result<List<Map<String, Object>>>().ok(result);
    }

    /**
     * 兼容历史数据中 {"speaker": "...", "content": "..."} 的 JSON 包装。
     */
    private String extractContent(String content) {
        if (StringUtils.isBlank(content)) {
            return content;
        }
        try {
            Map<String, Object> jsonMap = JsonUtils.parseMap(content);
            if (jsonMap != null && jsonMap.containsKey("content")) {
                Object value = jsonMap.get("content");
                return value == null ? content : String.valueOf(value);
            }
        } catch (Exception ignored) {
            // 非 JSON 内容按原文返回
        }
        return content;
    }
}
