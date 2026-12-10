package xiaozhi.modules.device.service.impl;

import java.util.Date;
import java.util.List;

import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;

import lombok.AllArgsConstructor;
import xiaozhi.common.tenant.TenantContext;
import xiaozhi.modules.device.dao.DeviceOtaHistoryDao;
import xiaozhi.modules.device.entity.DeviceOtaHistoryEntity;
import xiaozhi.modules.device.service.DeviceOtaHistoryService;

@Service
@AllArgsConstructor
public class DeviceOtaHistoryServiceImpl implements DeviceOtaHistoryService {

    private final DeviceOtaHistoryDao deviceOtaHistoryDao;

    @Override
    public void create(String deviceMac, String fromVersion, String toVersion, String status, int progress,
            String errorMessage) {
        Date now = new Date();
        DeviceOtaHistoryEntity entity = new DeviceOtaHistoryEntity();
        entity.setTenantId(TenantContext.getTenantId());
        entity.setDeviceId(deviceMac);
        entity.setFromVersion(fromVersion);
        entity.setToVersion(toVersion);
        entity.setStatus(status);
        entity.setProgress(progress);
        entity.setErrorMessage(errorMessage);
        entity.setCreateDate(now);
        entity.setUpdateDate(now);
        deviceOtaHistoryDao.insert(entity);
    }

    @Override
    public boolean updateActive(String deviceMac, String status, Integer progress, String toVersion,
            String errorMessage) {
        if (StringUtils.isBlank(deviceMac) || StringUtils.isBlank(status)) {
            return false;
        }
        DeviceOtaHistoryEntity active = latestActive(deviceMac);
        if (active == null) {
            return false;
        }
        active.setStatus(status);
        if (progress != null) {
            active.setProgress(progress);
        }
        if (StringUtils.isNotBlank(toVersion)) {
            active.setToVersion(toVersion);
        }
        active.setErrorMessage(errorMessage);
        active.setUpdateDate(new Date());
        deviceOtaHistoryDao.updateById(active);
        return true;
    }

    @Override
    public List<DeviceOtaHistoryEntity> listByDevice(String deviceMac, int limit) {
        return deviceOtaHistoryDao.selectList(new LambdaQueryWrapper<DeviceOtaHistoryEntity>()
                .eq(DeviceOtaHistoryEntity::getDeviceId, deviceMac)
                .orderByDesc(DeviceOtaHistoryEntity::getId)
                .last("limit " + Math.max(1, Math.min(limit, 50))));
    }

    private DeviceOtaHistoryEntity latestActive(String deviceMac) {
        return deviceOtaHistoryDao.selectOne(new LambdaQueryWrapper<DeviceOtaHistoryEntity>()
                .eq(DeviceOtaHistoryEntity::getDeviceId, deviceMac)
                .in(DeviceOtaHistoryEntity::getStatus, "pending", "downloading")
                .orderByDesc(DeviceOtaHistoryEntity::getId)
                .last("limit 1"));
    }
}
