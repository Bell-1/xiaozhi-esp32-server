package xiaozhi.modules.app.dao;

import org.apache.ibatis.annotations.Mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;

import xiaozhi.modules.app.entity.AppUserTokenEntity;

@Mapper
public interface AppUserTokenMapper extends BaseMapper<AppUserTokenEntity> {
}
