package xiaozhi.modules.app.controller;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.AllArgsConstructor;
import xiaozhi.common.utils.Result;
import xiaozhi.modules.agent.dao.AiAgentChatHistoryDao;
import xiaozhi.modules.app.service.AppDeviceAccessService;

/**
 * 家长端-使用统计
 */
@RestController
@RequestMapping("app/usage")
@Tag(name = "家长端-使用统计")
@AllArgsConstructor
public class AppUsageController {

    private final AppDeviceAccessService appDeviceAccessService;
    private final AiAgentChatHistoryDao aiAgentChatHistoryDao;

    @GetMapping("summary")
    @Operation(summary = "设备使用统计（按天）")
    public Result<Map<String, Object>> summary(@RequestParam String deviceId,
            @RequestParam(required = false, defaultValue = "7") Integer days) {
        appDeviceAccessService.assertAccessible(deviceId);
        int range = days == null ? 7 : Math.max(1, Math.min(days, 30));

        LocalDate startDay = LocalDate.now().minusDays(range - 1L);
        Date startTime = Date.from(startDay.atStartOfDay(ZoneId.systemDefault()).toInstant());

        List<Map<String, Object>> rows = aiAgentChatHistoryDao.selectUsageByDay(deviceId, startTime);
        Map<String, Map<String, Object>> rowByDay = new HashMap<>();
        for (Map<String, Object> row : rows) {
            rowByDay.put(String.valueOf(row.get("day")), row);
        }

        List<Map<String, Object>> daily = new ArrayList<>();
        int totalChatCount = 0;
        int totalDurationSeconds = 0;
        int activeDays = 0;
        for (int i = 0; i < range; i++) {
            String day = startDay.plusDays(i).toString();
            Map<String, Object> row = rowByDay.get(day);
            int chatCount = number(row, "chatCount");
            int messageCount = number(row, "messageCount");
            int durationSeconds = number(row, "durationSeconds");

            Map<String, Object> item = new LinkedHashMap<>();
            item.put("day", day);
            item.put("chatCount", chatCount);
            item.put("messageCount", messageCount);
            item.put("durationSeconds", durationSeconds);
            daily.add(item);

            totalChatCount += chatCount;
            totalDurationSeconds += durationSeconds;
            if (messageCount > 0) {
                activeDays++;
            }
        }

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("deviceId", deviceId);
        result.put("days", range);
        result.put("totalChatCount", totalChatCount);
        result.put("totalDurationSeconds", totalDurationSeconds);
        result.put("activeDays", activeDays);
        result.put("daily", daily);
        return new Result<Map<String, Object>>().ok(result);
    }

    private int number(Map<String, Object> row, String key) {
        if (row == null) {
            return 0;
        }
        Object value = row.get(key);
        return value instanceof Number ? ((Number) value).intValue() : 0;
    }
}
