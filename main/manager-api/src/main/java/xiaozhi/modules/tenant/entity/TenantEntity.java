package xiaozhi.modules.tenant.entity;

import com.baomidou.mybatisplus.annotation.TableName;

import lombok.Data;
import lombok.EqualsAndHashCode;
import xiaozhi.common.entity.BaseEntity;

/**
 * 租户
 */
@Data
@EqualsAndHashCode(callSuper = false)
@TableName("tenant")
public class TenantEntity extends BaseEntity {
    /** 租户名称 */
    private String name;
    /** 类型：self/brand/channel */
    private String type;
    /** 状态 0停用 1正常 */
    private Integer status;
    /** 备注 */
    private String remark;
}
