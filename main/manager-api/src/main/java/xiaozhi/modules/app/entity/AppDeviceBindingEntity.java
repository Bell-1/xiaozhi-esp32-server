package xiaozhi.modules.app.entity;

import java.util.Date;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import lombok.Data;

@Data
@TableName("app_device_binding")
public class AppDeviceBindingEntity {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long tenantId;
    private Long familyId;
    private String deviceId;
    private Long binderUserId;
    private String alias;
    private String roleTemplateId;
    private String ttsVoiceId;
    private String userRules;
    private String wakeupWord;
    private String wakeupWordCommand;
    private Date createDate;
    private Date updateDate;
}
