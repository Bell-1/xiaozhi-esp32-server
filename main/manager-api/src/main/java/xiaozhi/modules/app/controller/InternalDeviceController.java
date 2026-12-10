package xiaozhi.modules.app.controller;

import java.util.Date;
import java.util.Map;

import org.apache.commons.lang3.StringUtils;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;

import io.swagger.v3.oas.annotations.Hidden;
import lombok.AllArgsConstructor;
import xiaozhi.common.exception.RenException;
import xiaozhi.common.redis.RedisKeys;
import xiaozhi.common.redis.RedisUtils;
import xiaozhi.common.utils.Result;
import xiaozhi.modules.device.dao.DeviceDao;
import xiaozhi.modules.device.entity.DeviceEntity;
import xiaozhi.modules.device.service.DeviceOtaHistoryService;

/**
 * 语音服务内部接口：上报设备运行指标与升级进度。
 */
@Hidden
@RestController
@RequestMapping("internal/device")
@AllArgsConstructor
public class InternalDeviceController {

    private final DeviceDao deviceDao;
    private final DeviceOtaHistoryService deviceOtaHistoryService;
    private final RedisUtils redisUtils;

    @PostMapping("{macAddress}/heartbeat")
    public Result<Void> heartbeat(@PathVariable String macAddress) {
        // 语音服务在设备 WebSocket 连接期间定期上报，120 秒内有效
        redisUtils.set(RedisKeys.getDeviceOnlineKey(macAddress), "1", 120);
        return new Result<Void>();
    }

    @PostMapping("{macAddress}/offline")
    public Result<Void> offline(@PathVariable String macAddress) {
        redisUtils.delete(RedisKeys.getDeviceOnlineKey(macAddress));
        return new Result<Void>();
    }

    @PostMapping("{macAddress}/metrics")
    public Result<Void> reportMetrics(@PathVariable String macAddress,
            @RequestBody Map<String, Object> body) {
        DeviceEntity device = deviceDao.selectOne(new LambdaQueryWrapper<DeviceEntity>()
                .eq(DeviceEntity::getMacAddress, macAddress).last("limit 1"));
        if (device == null) {
            throw new RenException("设备未登记");
        }

        LambdaUpdateWrapper<DeviceEntity> update = new LambdaUpdateWrapper<DeviceEntity>()
                .eq(DeviceEntity::getMacAddress, macAddress)
                .set(DeviceEntity::getMetricsUpdatedAt, new Date());
        boolean changed = false;

        Integer batteryLevel = intValue(body.get("batteryLevel"));
        if (batteryLevel != null) {
            update.set(DeviceEntity::getBatteryLevel, clamp(batteryLevel));
            changed = true;
        }
        Integer charging = intValue(body.get("batteryCharging"));
        if (charging != null) {
            update.set(DeviceEntity::getBatteryCharging, charging <= 0 ? 0 : 1);
            changed = true;
        }
        Integer volume = intValue(body.get("volume"));
        if (volume != null) {
            update.set(DeviceEntity::getVolume, clamp(volume));
            changed = true;
        }
        String ssid = stringValue(body.get("wifiSsid"));
        if (StringUtils.isNotBlank(ssid)) {
            update.set(DeviceEntity::getWifiSsid, ssid);
            changed = true;
        }
        Integer rssi = intValue(body.get("wifiRssi"));
        if (rssi != null) {
            update.set(DeviceEntity::getWifiRssi, rssi);
            changed = true;
        }
        String ip = stringValue(body.get("wifiIp"));
        if (StringUtils.isNotBlank(ip)) {
            update.set(DeviceEntity::getWifiIp, ip);
            changed = true;
        }
        String otaStatus = stringValue(body.get("otaStatus"));
        String otaError = stringValue(body.get("otaError"));
        if (StringUtils.isNotBlank(otaStatus)) {
            update.set(DeviceEntity::getOtaStatus, otaStatus);
            update.set(DeviceEntity::getOtaError, "failed".equals(otaStatus) ? otaError : null);
            update.set(DeviceEntity::getOtaUpdatedAt, new Date());
            changed = true;
        }
        Integer otaProgress = intValue(body.get("otaProgress"));
        if (otaProgress != null) {
            update.set(DeviceEntity::getOtaProgress, clamp(otaProgress));
            update.set(DeviceEntity::getOtaUpdatedAt, new Date());
            changed = true;
        }

        if (changed) {
            deviceDao.update(null, update);
        }
        if (StringUtils.isNotBlank(otaStatus)) {
            deviceOtaHistoryService.updateActive(macAddress, otaStatus, otaProgress,
                    null, "failed".equals(otaStatus) ? otaError : null);
        }
        return new Result<Void>();
    }

    private Integer intValue(Object value) {
        if (value == null) {
            return null;
        }
        try {
            return Integer.valueOf(String.valueOf(value));
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private String stringValue(Object value) {
        return value == null ? null : String.valueOf(value);
    }

    private int clamp(int value) {
        return Math.max(0, Math.min(value, 100));
    }
}
