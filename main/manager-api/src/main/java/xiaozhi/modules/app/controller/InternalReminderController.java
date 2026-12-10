package xiaozhi.modules.app.controller;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import io.swagger.v3.oas.annotations.Hidden;
import lombok.AllArgsConstructor;
import xiaozhi.common.utils.Result;
import xiaozhi.modules.app.entity.AppReminderEntity;
import xiaozhi.modules.app.service.AppReminderService;

/**
 * 语音服务内部接口：提醒认领、回执、迁移。
 */
@Hidden
@RestController
@RequestMapping("internal/reminder")
@AllArgsConstructor
public class InternalReminderController {

    private final AppReminderService appReminderService;

    @PostMapping("fetch-due")
    public Result<List<Map<String, Object>>> fetchDue(@RequestBody(required = false) Map<String, Object> body) {
        String deviceId = body == null || body.get("deviceId") == null ? null : String.valueOf(body.get("deviceId"));
        int limit = body == null || body.get("limit") == null ? 20 : Integer.parseInt(String.valueOf(body.get("limit")));
        return new Result<List<Map<String, Object>>>().ok(appReminderService.fetchDue(deviceId, limit));
    }

    @GetMapping("list")
    public Result<List<Map<String, Object>>> list(@RequestParam(required = false) String deviceId) {
        List<AppReminderEntity> list = appReminderService.list(deviceId, true);
        return new Result<List<Map<String, Object>>>().ok(
                list.stream().map(appReminderService::toAppMap).toList());
    }

    @GetMapping("pending")
    public Result<Map<String, Object>> pending(@RequestParam String deviceId) {
        Map<String, Object> data = new HashMap<>();
        data.put("pending", appReminderService.hasPending(deviceId));
        return new Result<Map<String, Object>>().ok(data);
    }

    @PostMapping("create")
    public Result<Map<String, Object>> create(@RequestBody Map<String, Object> body) {
        AppReminderEntity entity = appReminderService.create(
                str(body.get("deviceId")),
                str(body.get("content")),
                str(body.get("dueAt")),
                str(body.get("kind")),
                str(body.get("repeat")),
                "voice",
                null,
                str(body.get("externalId")));
        if (entity == null) {
            return new Result<Map<String, Object>>().error(500, "提醒参数不完整");
        }
        return new Result<Map<String, Object>>().ok(appReminderService.toAppMap(entity));
    }

    @PostMapping("cancel")
    public Result<List<Map<String, Object>>> cancel(@RequestBody Map<String, Object> body) {
        Long id = body.get("id") == null ? null : Long.valueOf(String.valueOf(body.get("id")));
        return new Result<List<Map<String, Object>>>().ok(
                appReminderService.cancel(str(body.get("deviceId")), str(body.get("keyword")), id));
    }

    @PostMapping("complete")
    public Result<Void> complete(@RequestBody Map<String, Object> body) {
        Long id = Long.valueOf(String.valueOf(body.get("id")));
        appReminderService.complete(id);
        return new Result<>();
    }

    @PostMapping("release")
    public Result<Void> release(@RequestBody Map<String, Object> body) {
        Long id = Long.valueOf(String.valueOf(body.get("id")));
        boolean missed = Boolean.parseBoolean(String.valueOf(body.getOrDefault("missed", true)));
        appReminderService.release(id, missed);
        return new Result<>();
    }

    @PostMapping("import")
    @SuppressWarnings("unchecked")
    public Result<Map<String, Object>> importTasks(@RequestBody Map<String, Object> body) {
        Object tasks = body.get("tasks");
        int imported = appReminderService.importTasks(
                tasks instanceof List ? (List<Map<String, Object>>) tasks : List.of());
        Map<String, Object> data = new HashMap<>();
        data.put("imported", imported);
        return new Result<Map<String, Object>>().ok(data);
    }

    private String str(Object value) {
        return value == null ? null : String.valueOf(value);
    }
}
