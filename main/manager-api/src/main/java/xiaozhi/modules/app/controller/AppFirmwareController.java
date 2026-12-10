package xiaozhi.modules.app.controller;

import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.apache.commons.lang3.StringUtils;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.AllArgsConstructor;
import xiaozhi.common.exception.RenException;
import xiaozhi.common.redis.RedisUtils;
import xiaozhi.common.utils.Result;
import xiaozhi.modules.app.context.AppUserContext;
import xiaozhi.modules.app.entity.AppDeviceBindingEntity;
import xiaozhi.modules.app.service.AppDeviceAccessService;
import xiaozhi.modules.device.dao.DeviceDao;
import xiaozhi.modules.device.entity.DeviceEntity;
import xiaozhi.modules.device.entity.OtaEntity;
import xiaozhi.modules.device.service.OtaService;

/**
 * 家长端-固件列表与下载
 */
@RestController
@RequestMapping("app/device/{macAddress}/firmware")
@Tag(name = "家长端-固件")
@AllArgsConstructor
public class AppFirmwareController {

    static final String DOWNLOAD_KEY_PREFIX = "app:firmware:download:";
    static final long DOWNLOAD_EXPIRE_SECONDS = 600L;

    private final AppDeviceAccessService appDeviceAccessService;
    private final DeviceDao deviceDao;
    private final OtaService otaService;
    private final RedisUtils redisUtils;

    @GetMapping
    @Operation(summary = "设备可用固件列表")
    public Result<Map<String, Object>> list(@PathVariable String macAddress) {
        AppDeviceBindingEntity binding = appDeviceAccessService.assertAccessible(macAddress);
        DeviceEntity device = loadDevice(macAddress);
        List<OtaEntity> firmwareList = device == null || StringUtils.isBlank(device.getBoard())
                ? new ArrayList<>()
                : otaService.listByType(device.getBoard());

        String currentVersion = device == null ? null : device.getAppVersion();
        String latestVersion = firmwareList.isEmpty() ? null : firmwareList.get(0).getVersion();
        List<Map<String, Object>> items = new ArrayList<>();
        for (OtaEntity ota : firmwareList) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("id", ota.getId());
            item.put("version", ota.getVersion());
            item.put("firmwareName", ota.getFirmwareName());
            item.put("size", ota.getSize());
            item.put("remark", ota.getRemark());
            item.put("updateDate", ota.getUpdateDate());
            item.put("latest", ota.getVersion() != null && ota.getVersion().equals(latestVersion));
            item.put("isCurrent", ota.getVersion() != null && ota.getVersion().equals(currentVersion));
            item.put("downloadAvailable", StringUtils.isNotBlank(ota.getFirmwarePath()));
            items.add(item);
        }

        Long userId = AppUserContext.getUserId();
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("deviceId", macAddress);
        result.put("board", device == null ? null : device.getBoard());
        result.put("currentVersion", currentVersion);
        result.put("latestVersion", latestVersion);
        result.put("owner", binding.getBinderUserId() != null && binding.getBinderUserId().equals(userId));
        result.put("items", items);
        return new Result<Map<String, Object>>().ok(result);
    }

    @GetMapping("{id}/download-url")
    @Operation(summary = "获取固件临时下载链接")
    public Result<Map<String, Object>> downloadUrl(@PathVariable String macAddress,
            @PathVariable String id) {
        appDeviceAccessService.assertAccessible(macAddress);
        DeviceEntity device = loadDevice(macAddress);
        if (device == null || StringUtils.isBlank(device.getBoard())) {
            throw new RenException("设备未登记硬件型号");
        }
        OtaEntity ota = otaService.selectById(id);
        if (ota == null || !device.getBoard().equals(ota.getType())) {
            throw new RenException("固件不存在");
        }
        if (StringUtils.isBlank(ota.getFirmwarePath())) {
            throw new RenException("固件文件缺失");
        }

        String uuid = UUID.randomUUID().toString().replace("-", "");
        redisUtils.set(DOWNLOAD_KEY_PREFIX + uuid, ota.getId(), DOWNLOAD_EXPIRE_SECONDS);

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("url", "/public/firmware/download/" + uuid);
        result.put("fileName", buildFileName(ota));
        result.put("expireSeconds", DOWNLOAD_EXPIRE_SECONDS);
        return new Result<Map<String, Object>>().ok(result);
    }

    private String buildFileName(OtaEntity ota) {
        String name = StringUtils.isBlank(ota.getFirmwareName()) ? ota.getType() : ota.getFirmwareName();
        String version = ota.getVersion() == null ? "" : "_" + ota.getVersion();
        return (name + version).replaceAll("[^a-zA-Z0-9._\\-\\u4e00-\\u9fa5]", "_") + ".bin";
    }

    private DeviceEntity loadDevice(String macAddress) {
        return deviceDao.selectOne(new LambdaQueryWrapper<DeviceEntity>()
                .eq(DeviceEntity::getMacAddress, macAddress).last("limit 1"));
    }
}
