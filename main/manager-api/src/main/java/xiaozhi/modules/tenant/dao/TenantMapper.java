package xiaozhi.modules.tenant.dao;

import org.apache.ibatis.annotations.Mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;

import xiaozhi.modules.tenant.entity.TenantEntity;

@Mapper
public interface TenantMapper extends BaseMapper<TenantEntity> {
}
