package xiaozhi.modules.app.entity;

import java.util.Date;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import lombok.Data;

@Data
@TableName("app_user")
public class AppUserEntity {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long tenantId;
    private String phone;
    private String password;
    private String nickname;
    private String avatar;
    private Integer status;
    private String defaultAgentId;
    private Date createDate;
    private Date updateDate;
}
