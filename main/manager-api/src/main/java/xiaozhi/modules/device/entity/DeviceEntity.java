package xiaozhi.modules.device.entity;

import java.util.Date;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;
import lombok.EqualsAndHashCode;

@Data
@EqualsAndHashCode(callSuper = false)
@TableName("ai_device")
@Schema(description = "设备信息")
public class DeviceEntity {

    @TableId(type = IdType.ASSIGN_UUID)
    @Schema(description = "ID")
    private String id;

    @Schema(description = "关联用户ID")
    private Long userId;

    @Schema(description = "MAC地址")
    private String macAddress;

    @Schema(description = "最后连接时间")
    private Date lastConnectedAt;

    @Schema(description = "自动更新开关(0关闭/1开启)")
    private Integer autoUpdate;

    @Schema(description = "设备硬件型号")
    private String board;

    @Schema(description = "设备别名")
    private String alias;

    @Schema(description = "智能体ID")
    private String agentId;

    @Schema(description = "固件版本号")
    private String appVersion;

    @Schema(description = "电量百分比")
    private Integer batteryLevel;

    @Schema(description = "是否充电 0否 1是")
    private Integer batteryCharging;

    @Schema(description = "音量 0-100")
    private Integer volume;

    @Schema(description = "Wi-Fi SSID")
    private String wifiSsid;

    @Schema(description = "Wi-Fi 信号强度 dBm")
    private Integer wifiRssi;

    @Schema(description = "局域网 IP")
    private String wifiIp;

    @Schema(description = "指标上报时间")
    private Date metricsUpdatedAt;

    @Schema(description = "OTA状态 idle/pending/downloading/success/failed")
    private String otaStatus;

    @Schema(description = "升级失败原因")
    private String otaError;

    @Schema(description = "OTA进度 0-100")
    private Integer otaProgress;

    @Schema(description = "目标固件版本")
    private String otaTargetVersion;

    @Schema(description = "OTA状态更新时间")
    private Date otaUpdatedAt;

    @Schema(description = "排序")
    private Integer sort;

    @Schema(description = "更新者")
    @TableField(fill = FieldFill.UPDATE)
    private Long updater;

    @Schema(description = "更新时间")
    @TableField(fill = FieldFill.UPDATE)
    private Date updateDate;

    @Schema(description = "创建者")
    @TableField(fill = FieldFill.INSERT)
    private Long creator;

    @Schema(description = "创建时间")
    @TableField(fill = FieldFill.INSERT)
    private Date createDate;
}