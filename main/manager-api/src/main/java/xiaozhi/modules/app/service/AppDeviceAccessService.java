package xiaozhi.modules.app.service;

import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;

import lombok.AllArgsConstructor;
import xiaozhi.common.exception.RenException;
import xiaozhi.modules.app.context.AppUserContext;
import xiaozhi.modules.app.dao.AppDeviceBindingMapper;
import xiaozhi.modules.app.dao.AppFamilyMemberMapper;
import xiaozhi.modules.app.entity.AppDeviceBindingEntity;
import xiaozhi.modules.app.entity.AppFamilyMemberEntity;

/**
 * 家长端设备访问权限：设备所有者或所属家庭成员可访问。
 */
@Service
@AllArgsConstructor
public class AppDeviceAccessService {

    private final AppDeviceBindingMapper appDeviceBindingMapper;
    private final AppFamilyMemberMapper appFamilyMemberMapper;

    /**
     * 校验当前登录用户可访问该设备，返回绑定记录。
     */
    public AppDeviceBindingEntity assertAccessible(String macAddress) {
        if (StringUtils.isBlank(macAddress)) {
            throw new RenException("设备ID不能为空");
        }
        AppDeviceBindingEntity binding = appDeviceBindingMapper.selectOne(
                new LambdaQueryWrapper<AppDeviceBindingEntity>()
                        .eq(AppDeviceBindingEntity::getDeviceId, macAddress).last("limit 1"));
        if (binding == null) {
            throw new RenException("设备未绑定");
        }
        Long userId = AppUserContext.getUserId();
        boolean owner = userId != null && userId.equals(binding.getBinderUserId());
        boolean member = binding.getFamilyId() != null && appFamilyMemberMapper.selectCount(
                new LambdaQueryWrapper<AppFamilyMemberEntity>()
                        .eq(AppFamilyMemberEntity::getFamilyId, binding.getFamilyId())
                        .eq(AppFamilyMemberEntity::getUserId, userId)) > 0;
        if (!owner && !member) {
            throw new RenException("无权查看该设备");
        }
        return binding;
    }
}
