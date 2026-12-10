package xiaozhi.modules.app.controller;

import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;

import org.apache.commons.lang3.StringUtils;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.AllArgsConstructor;
import xiaozhi.common.exception.RenException;
import xiaozhi.common.tenant.TenantContext;
import xiaozhi.common.utils.Result;
import xiaozhi.modules.app.context.AppUserContext;
import xiaozhi.modules.app.dao.AppDeviceBindingMapper;
import xiaozhi.modules.app.dao.AppFamilyInviteMapper;
import xiaozhi.modules.app.dao.AppFamilyMapper;
import xiaozhi.modules.app.dao.AppFamilyMemberMapper;
import xiaozhi.modules.app.dao.AppUserMapper;
import xiaozhi.modules.app.entity.AppDeviceBindingEntity;
import xiaozhi.modules.app.entity.AppFamilyEntity;
import xiaozhi.modules.app.entity.AppFamilyInviteEntity;
import xiaozhi.modules.app.entity.AppFamilyMemberEntity;
import xiaozhi.modules.app.entity.AppUserEntity;

/**
 * 家长端-家庭
 */
@RestController
@RequestMapping("app/family")
@Tag(name = "家长端-家庭")
@AllArgsConstructor
public class AppFamilyController {

    private static final String INVITE_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
    private static final long INVITE_TTL_MILLIS = 7L * 24 * 60 * 60 * 1000;

    private final AppFamilyMapper appFamilyMapper;
    private final AppFamilyMemberMapper appFamilyMemberMapper;
    private final AppDeviceBindingMapper appDeviceBindingMapper;
    private final AppFamilyInviteMapper appFamilyInviteMapper;
    private final AppUserMapper appUserMapper;

    @PostMapping("create")
    @Operation(summary = "创建家庭")
    public Result<Map<String, Object>> create(@RequestBody Map<String, String> body) {
        Long userId = AppUserContext.getUserId();
        String name = StringUtils.trim(body.get("name"));
        if (StringUtils.isBlank(name)) {
            throw new RenException("家庭名称不能为空");
        }
        Date now = new Date();
        AppFamilyEntity family = new AppFamilyEntity();
        family.setTenantId(TenantContext.getTenantId());
        family.setName(name);
        family.setOwnerUserId(userId);
        family.setCreateDate(now);
        family.setUpdateDate(now);
        appFamilyMapper.insert(family);

        AppFamilyMemberEntity member = new AppFamilyMemberEntity();
        member.setTenantId(TenantContext.getTenantId());
        member.setFamilyId(family.getId());
        member.setUserId(userId);
        member.setRole("owner");
        AppUserEntity owner = appUserMapper.selectById(userId);
        member.setNickname(owner == null ? null : owner.getNickname());
        member.setCreateDate(now);
        appFamilyMemberMapper.insert(member);

        Map<String, Object> data = new HashMap<>();
        data.put("familyId", family.getId());
        data.put("name", family.getName());
        return new Result<Map<String, Object>>().ok(data);
    }

    @GetMapping("list")
    @Operation(summary = "我的家庭")
    public Result<List<Map<String, Object>>> list() {
        Long userId = AppUserContext.getUserId();
        List<AppFamilyMemberEntity> members = appFamilyMemberMapper.selectList(
                new LambdaQueryWrapper<AppFamilyMemberEntity>().eq(AppFamilyMemberEntity::getUserId, userId));
        List<Map<String, Object>> result = new ArrayList<>();
        for (AppFamilyMemberEntity member : members) {
            AppFamilyEntity family = appFamilyMapper.selectById(member.getFamilyId());
            if (family == null) {
                continue;
            }
            Long deviceCount = appDeviceBindingMapper.selectCount(
                    new LambdaQueryWrapper<AppDeviceBindingEntity>()
                            .eq(AppDeviceBindingEntity::getFamilyId, family.getId()));
            Map<String, Object> item = new HashMap<>();
            item.put("familyId", family.getId());
            item.put("name", family.getName());
            item.put("role", member.getRole());
            item.put("deviceCount", deviceCount == null ? 0 : deviceCount);
            result.add(item);
        }
        return new Result<List<Map<String, Object>>>().ok(result);
    }

    @GetMapping("{familyId}/members")
    @Operation(summary = "家庭成员")
    public Result<List<Map<String, Object>>> members(@PathVariable Long familyId) {
        assertMember(familyId);
        List<AppFamilyMemberEntity> members = appFamilyMemberMapper.selectList(
                new LambdaQueryWrapper<AppFamilyMemberEntity>().eq(AppFamilyMemberEntity::getFamilyId, familyId));
        List<Map<String, Object>> result = new ArrayList<>();
        for (AppFamilyMemberEntity member : members) {
            Map<String, Object> item = new HashMap<>();
            item.put("userId", member.getUserId());
            item.put("role", member.getRole());
            item.put("nickname", member.getNickname());
            result.add(item);
        }
        return new Result<List<Map<String, Object>>>().ok(result);
    }

    private void assertMember(Long familyId) {
        Long userId = AppUserContext.getUserId();
        Long count = appFamilyMemberMapper.selectCount(new LambdaQueryWrapper<AppFamilyMemberEntity>()
                .eq(AppFamilyMemberEntity::getFamilyId, familyId)
                .eq(AppFamilyMemberEntity::getUserId, userId));
        if (count == null || count == 0) {
            throw new RenException("无权访问该家庭");
        }
    }

    @PostMapping("{familyId}/invite")
    @Operation(summary = "生成家庭邀请码（仅创建者）")
    public Result<Map<String, Object>> createInvite(@PathVariable Long familyId) {
        Long userId = AppUserContext.getUserId();
        AppFamilyEntity family = appFamilyMapper.selectById(familyId);
        if (family == null) {
            throw new RenException("家庭不存在");
        }
        if (family.getOwnerUserId() == null || !family.getOwnerUserId().equals(userId)) {
            throw new RenException("只有家庭创建者可以邀请成员");
        }

        Date now = new Date();
        AppFamilyInviteEntity invite = appFamilyInviteMapper.selectOne(
                new LambdaQueryWrapper<AppFamilyInviteEntity>()
                        .eq(AppFamilyInviteEntity::getFamilyId, familyId)
                        .gt(AppFamilyInviteEntity::getExpireDate, now)
                        .orderByDesc(AppFamilyInviteEntity::getId)
                        .last("limit 1"));
        if (invite == null) {
            invite = new AppFamilyInviteEntity();
            invite.setTenantId(TenantContext.getTenantId());
            invite.setFamilyId(familyId);
            invite.setInviterUserId(userId);
            invite.setExpireDate(new Date(now.getTime() + INVITE_TTL_MILLIS));
            invite.setCreateDate(now);
            // 邀请码冲突时重试，最多 5 次
            for (int i = 0; i < 5; i++) {
                invite.setCode(randomCode());
                try {
                    appFamilyInviteMapper.insert(invite);
                    break;
                } catch (Exception e) {
                    if (i == 4) {
                        throw new RenException("邀请码生成失败，请稍后重试");
                    }
                }
            }
        }

        Map<String, Object> data = new HashMap<>();
        data.put("familyId", family.getId());
        data.put("familyName", family.getName());
        data.put("code", invite.getCode());
        data.put("expireAt", invite.getExpireDate());
        return new Result<Map<String, Object>>().ok(data);
    }

    @PostMapping("join")
    @Operation(summary = "使用邀请码加入家庭")
    public Result<Map<String, Object>> join(@RequestBody Map<String, String> body) {
        String code = StringUtils.trimToEmpty(body.get("code")).toUpperCase();
        if (StringUtils.isBlank(code)) {
            throw new RenException("邀请码不能为空");
        }
        AppFamilyInviteEntity invite = appFamilyInviteMapper.selectOne(
                new LambdaQueryWrapper<AppFamilyInviteEntity>()
                        .eq(AppFamilyInviteEntity::getCode, code)
                        .last("limit 1"));
        if (invite == null || invite.getExpireDate() == null || invite.getExpireDate().before(new Date())) {
            throw new RenException("邀请码无效或已过期");
        }
        AppFamilyEntity family = appFamilyMapper.selectById(invite.getFamilyId());
        if (family == null) {
            throw new RenException("家庭不存在");
        }

        Long userId = AppUserContext.getUserId();
        Long exists = appFamilyMemberMapper.selectCount(new LambdaQueryWrapper<AppFamilyMemberEntity>()
                .eq(AppFamilyMemberEntity::getFamilyId, family.getId())
                .eq(AppFamilyMemberEntity::getUserId, userId));
        if (exists == null || exists == 0) {
            AppUserEntity user = appUserMapper.selectById(userId);
            AppFamilyMemberEntity member = new AppFamilyMemberEntity();
            member.setTenantId(TenantContext.getTenantId());
            member.setFamilyId(family.getId());
            member.setUserId(userId);
            member.setRole("member");
            member.setNickname(user == null ? null : user.getNickname());
            member.setCreateDate(new Date());
            appFamilyMemberMapper.insert(member);
        }

        Map<String, Object> data = new HashMap<>();
        data.put("familyId", family.getId());
        data.put("name", family.getName());
        return new Result<Map<String, Object>>().ok(data);
    }

    private String randomCode() {
        StringBuilder sb = new StringBuilder(6);
        for (int i = 0; i < 6; i++) {
            sb.append(INVITE_ALPHABET.charAt(ThreadLocalRandom.current().nextInt(INVITE_ALPHABET.length())));
        }
        return sb.toString();
    }
}
