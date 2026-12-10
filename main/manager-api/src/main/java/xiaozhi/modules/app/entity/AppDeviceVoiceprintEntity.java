package xiaozhi.modules.app.entity;

import java.util.Date;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import lombok.Data;

/**
 * 设备与声纹关联
 */
@TableName("app_device_voiceprint")
@Data
public class AppDeviceVoiceprintEntity {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long tenantId;
    private String deviceId;
    private String voiceprintId;
    private Date createDate;
}
