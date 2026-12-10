package xiaozhi.modules.app.entity;

import java.util.Date;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import lombok.Data;

@Data
@TableName("app_family_member")
public class AppFamilyMemberEntity {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long tenantId;
    private Long familyId;
    private Long userId;
    private String role;
    private String nickname;
    private Date createDate;
}
