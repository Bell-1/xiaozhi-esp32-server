package xiaozhi.modules.tenant.controller;

import java.util.List;

import org.apache.commons.lang3.StringUtils;
import org.apache.shiro.authz.annotation.RequiresPermissions;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.AllArgsConstructor;
import xiaozhi.common.exception.RenException;
import xiaozhi.common.utils.Result;
import xiaozhi.modules.tenant.dao.TenantMapper;
import xiaozhi.modules.tenant.entity.TenantEntity;

/**
 * 租户管理（平台运营后台）
 */
@RestController
@RequestMapping("tenant")
@Tag(name = "租户管理")
@AllArgsConstructor
@RequiresPermissions("sys:role:superAdmin")
public class TenantController {

    private final TenantMapper tenantMapper;

    @GetMapping("list")
    @Operation(summary = "租户列表")
    public Result<List<TenantEntity>> list() {
        return new Result<List<TenantEntity>>().ok(
                tenantMapper.selectList(new LambdaQueryWrapper<TenantEntity>()
                        .orderByAsc(TenantEntity::getId)));
    }

    @PostMapping("save")
    @Operation(summary = "新增租户")
    public Result<TenantEntity> save(@RequestBody TenantEntity entity) {
        validate(entity);
        Long count = tenantMapper.selectCount(new LambdaQueryWrapper<TenantEntity>()
                .eq(TenantEntity::getName, entity.getName()));
        if (count != null && count > 0) {
            throw new RenException("租户名称已存在");
        }
        entity.setId(null);
        if (StringUtils.isBlank(entity.getType())) {
            entity.setType("brand");
        }
        if (entity.getStatus() == null) {
            entity.setStatus(1);
        }
        tenantMapper.insert(entity);
        return new Result<TenantEntity>().ok(entity);
    }

    @PutMapping("update")
    @Operation(summary = "修改租户")
    public Result<TenantEntity> update(@RequestBody TenantEntity entity) {
        if (entity.getId() == null) {
            throw new RenException("租户ID不能为空");
        }
        validate(entity);
        tenantMapper.updateById(entity);
        return new Result<TenantEntity>().ok(entity);
    }

    @DeleteMapping("delete/{id}")
    @Operation(summary = "删除租户")
    public Result<Void> delete(@PathVariable Long id) {
        if (id == null || id == 1L) {
            throw new RenException("默认自营租户不允许删除");
        }
        tenantMapper.deleteById(id);
        return new Result<>();
    }

    private void validate(TenantEntity entity) {
        if (entity == null || StringUtils.isBlank(entity.getName())) {
            throw new RenException("租户名称不能为空");
        }
    }
}
