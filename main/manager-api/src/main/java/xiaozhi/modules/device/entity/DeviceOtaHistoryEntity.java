package xiaozhi.modules.device.entity;

import java.util.Date;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import lombok.Data;

@Data
@TableName("ai_device_ota_history")
public class DeviceOtaHistoryEntity {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long tenantId;
    private String deviceId;
    private String fromVersion;
    private String toVersion;
    private String status;
    private Integer progress;
    private String errorMessage;
    private Date createDate;
    private Date updateDate;
}
