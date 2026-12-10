package xiaozhi.modules.device.service;

import java.util.List;

import xiaozhi.modules.device.entity.DeviceOtaHistoryEntity;

/**
 * 设备固件升级历史
 */
public interface DeviceOtaHistoryService {

    /** 触发升级时创建记录 */
    void create(String deviceMac, String fromVersion, String toVersion, String status, int progress,
            String errorMessage);

    /** 更新最近一条进行中的记录，返回是否命中 */
    boolean updateActive(String deviceMac, String status, Integer progress, String toVersion, String errorMessage);

    /** 查询设备的升级历史（最新在前） */
    List<DeviceOtaHistoryEntity> listByDevice(String deviceMac, int limit);
}
