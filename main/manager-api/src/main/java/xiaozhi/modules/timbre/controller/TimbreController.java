package xiaozhi.modules.timbre.controller;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.Duration;
import java.util.HashMap;
import java.util.Map;

import org.apache.commons.lang3.StringUtils;
import org.apache.shiro.authz.annotation.RequiresPermissions;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import cn.hutool.json.JSONObject;
import cn.hutool.json.JSONUtil;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.Parameters;
import io.swagger.v3.oas.annotations.tags.Tag;
import xiaozhi.common.constant.Constant;
import xiaozhi.common.page.PageData;
import xiaozhi.common.utils.Result;
import xiaozhi.common.validator.ValidatorUtils;
import xiaozhi.modules.model.entity.ModelConfigEntity;
import xiaozhi.modules.model.service.ModelConfigService;
import xiaozhi.modules.sys.service.SysParamsService;
import xiaozhi.modules.timbre.dto.TimbreDataDTO;
import xiaozhi.modules.timbre.dto.TimbrePageDTO;
import xiaozhi.modules.timbre.service.TimbreService;
import xiaozhi.modules.timbre.vo.TimbreDetailsVO;

/**
 * 音色控制层
 *
 * @author zjy
 * @since 2025-3-21
 */
@RestController
@RequestMapping("/ttsVoice")
@Tag(name = "音色管理")
public class TimbreController {
    private final TimbreService timbreService;
    private final ModelConfigService modelConfigService;
    private final SysParamsService sysParamsService;

    public TimbreController(TimbreService timbreService, ModelConfigService modelConfigService,
            SysParamsService sysParamsService) {
        this.timbreService = timbreService;
        this.modelConfigService = modelConfigService;
        this.sysParamsService = sysParamsService;
    }

    @Value("${voice-preview.path:./data/voice-preview}")
    private String voicePreviewPath;

    @Value("${tts.preview-url:http://127.0.0.1:8003/internal/tts/preview}")
    private String ttsPreviewUrl;

    @GetMapping
    @Operation(summary = "分页查找")
    @RequiresPermissions("sys:role:superAdmin")
    @Parameters({
            @Parameter(name = "ttsModelId", description = "对应 TTS 模型主键", required = true),
            @Parameter(name = "name", description = "音色名称"),
            @Parameter(name = Constant.PAGE, description = "当前页码，从1开始", required = true),
            @Parameter(name = Constant.LIMIT, description = "每页显示记录数", required = true),
    })
    public Result<PageData<TimbreDetailsVO>> page(
            @Parameter(hidden = true) @RequestParam Map<String, Object> params) {
        TimbrePageDTO dto = new TimbrePageDTO();
        dto.setTtsModelId((String) params.get("ttsModelId"));
        dto.setName((String) params.get("name"));
        dto.setLimit((String) params.get(Constant.LIMIT));
        dto.setPage((String) params.get(Constant.PAGE));

        ValidatorUtils.validateEntity(dto);
        PageData<TimbreDetailsVO> page = timbreService.page(dto);
        return new Result<PageData<TimbreDetailsVO>>().ok(page);
    }

    @PostMapping
    @Operation(summary = "音色保存")
    @RequiresPermissions("sys:role:superAdmin")
    public Result<Void> save(@RequestBody TimbreDataDTO dto) {
        ValidatorUtils.validateEntity(dto);
        timbreService.save(dto);
        return new Result<>();
    }

    @PutMapping("/{id}")
    @Operation(summary = "音色修改")
    @RequiresPermissions("sys:role:superAdmin")
    public Result<Void> update(
            @PathVariable String id,
            @RequestBody TimbreDataDTO dto) {
        ValidatorUtils.validateEntity(dto);
        timbreService.update(id, dto);
        return new Result<>();
    }

    @PostMapping("/delete")
    @Operation(summary = "音色删除")
    @RequiresPermissions("sys:role:superAdmin")
    public Result<Void> delete(@RequestBody String[] ids) {
        timbreService.delete(ids);
        return new Result<>();
    }

    @PostMapping("/preview")
    @Operation(summary = "一键生成音色试听")
    @RequiresPermissions("sys:role:superAdmin")
    public Result<Map<String, Object>> preview(@RequestBody Map<String, String> body) {
        String ttsModelId = body.get("ttsModelId");
        String voiceCode = body.get("voiceCode");
        if (StringUtils.isBlank(ttsModelId) || StringUtils.isBlank(voiceCode)) {
            return new Result<Map<String, Object>>().error("请先填写音色编码");
        }

        ModelConfigEntity modelConfig = modelConfigService.getModelByIdFromCache(ttsModelId);
        if (modelConfig == null || !"TTS".equals(modelConfig.getModelType())) {
            return new Result<Map<String, Object>>().error("未找到对应的 TTS 模型配置");
        }
        JSONObject configJson = modelConfig.getConfigJson();
        if (configJson == null) {
            return new Result<Map<String, Object>>().error("TTS 模型配置为空");
        }

        String secret = sysParamsService.getValue("server.secret", true);
        Map<String, Object> payload = new HashMap<>();
        payload.put("ttsModelConfig", configJson);
        payload.put("modelCode", modelConfig.getModelCode());
        payload.put("voiceCode", voiceCode.trim());
        payload.put("voiceName", body.getOrDefault("voiceName", ""));

        try {
            HttpRequest request = HttpRequest.newBuilder(URI.create(ttsPreviewUrl))
                    .timeout(Duration.ofSeconds(60))
                    .header("Content-Type", "application/json")
                    .header("Authorization", "Bearer " + secret)
                    .POST(HttpRequest.BodyPublishers.ofString(JSONUtil.toJsonStr(payload)))
                    .build();
            HttpResponse<byte[]> response = HttpClient.newHttpClient()
                    .send(request, HttpResponse.BodyHandlers.ofByteArray());
            if (response.statusCode() != 200) {
                String message = new String(response.body(), StandardCharsets.UTF_8);
                try {
                    message = JSONUtil.parseObj(message).getStr("msg", message);
                } catch (Exception ignored) {
                }
                return new Result<Map<String, Object>>().error(message);
            }

            String format = response.headers().firstValue("X-Audio-Format").orElse("mp3").toLowerCase();
            Path dir = Paths.get(voicePreviewPath).toAbsolutePath().normalize();
            Files.createDirectories(dir);
            String filename = "tts_preview_" + System.currentTimeMillis() + "." + format;
            Files.write(dir.resolve(filename), response.body());

            Map<String, Object> data = new HashMap<>();
            data.put("url", "/xiaozhi/voice-preview/" + filename);
            return new Result<Map<String, Object>>().ok(data);
        } catch (Exception e) {
            return new Result<Map<String, Object>>().error("生成试听失败：" + e.getMessage());
        }
    }

}