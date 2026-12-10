package xiaozhi.modules.app.dao;

import org.apache.ibatis.annotations.Mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;

import xiaozhi.modules.app.entity.AppUserEntity;

@Mapper
public interface AppUserMapper extends BaseMapper<AppUserEntity> {
}
