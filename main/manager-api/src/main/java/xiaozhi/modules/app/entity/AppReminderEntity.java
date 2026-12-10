package xiaozhi.modules.app.entity;

import java.util.Date;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import lombok.Data;

@Data
@TableName("app_reminder")
public class AppReminderEntity {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long tenantId;
    private Long familyId;
    private String deviceId;
    private Long creatorUserId;
    private String source;
    private String kind;
    private String content;
    private Date dueAt;
    private String repeatType;
    private Integer repeatWeekday;
    private Integer enabled;
    private Integer missed;
    private Date claimedUntil;
    private String claimToken;
    private Date lastFiredAt;
    private String externalId;
    private Date createDate;
    private Date updateDate;
}
