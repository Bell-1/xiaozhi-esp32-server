package xiaozhi.modules.app.controller;

import java.util.Date;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import org.apache.commons.lang3.StringUtils;
import org.springframework.web.bind.annotation.GetMapping;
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
import xiaozhi.modules.app.dao.AppUserMapper;
import xiaozhi.modules.app.dao.AppUserTokenMapper;
import xiaozhi.modules.app.entity.AppUserEntity;
import xiaozhi.modules.app.entity.AppUserTokenEntity;
import xiaozhi.modules.security.password.PasswordUtils;

/**
 * 家长端账号
 */
@RestController
@RequestMapping("app/auth")
@Tag(name = "家长端-账号")
@AllArgsConstructor
public class AppAuthController {

    private static final long TOKEN_EXPIRE_DAYS = 30;

    private final AppUserMapper appUserMapper;
    private final AppUserTokenMapper appUserTokenMapper;

    @PostMapping("register")
    @Operation(summary = "注册")
    public Result<Map<String, Object>> register(@RequestBody Map<String, String> body) {
        String phone = StringUtils.trim(body.get("phone"));
        String password = StringUtils.trim(body.get("password"));
        String nickname = StringUtils.trim(body.get("nickname"));
        if (StringUtils.isBlank(phone) || !phone.matches("^1\\d{10}$")) {
            throw new RenException("请输入正确的手机号");
        }
        if (StringUtils.isBlank(password) || password.length() < 6) {
            throw new RenException("密码至少6位");
        }

        long tenantId = TenantContext.getTenantId();
        Long exists = appUserMapper.selectCount(new LambdaQueryWrapper<AppUserEntity>()
                .eq(AppUserEntity::getTenantId, tenantId)
                .eq(AppUserEntity::getPhone, phone));
        if (exists != null && exists > 0) {
            throw new RenException("该手机号已注册");
        }

        AppUserEntity user = new AppUserEntity();
        user.setTenantId(tenantId);
        user.setPhone(phone);
        user.setPassword(PasswordUtils.encode(password));
        user.setNickname(StringUtils.isBlank(nickname) ? "家长" : nickname);
        user.setStatus(1);
        user.setCreateDate(new Date());
        user.setUpdateDate(new Date());
        appUserMapper.insert(user);

        Map<String, Object> data = new HashMap<>();
        data.put("userId", user.getId());
        data.put("phone", user.getPhone());
        return new Result<Map<String, Object>>().ok(data);
    }

    @PostMapping("login")
    @Operation(summary = "登录")
    public Result<Map<String, Object>> login(@RequestBody Map<String, String> body) {
        String phone = StringUtils.trim(body.get("phone"));
        String password = StringUtils.trim(body.get("password"));
        if (StringUtils.isBlank(phone) || StringUtils.isBlank(password)) {
            throw new RenException("手机号和密码不能为空");
        }

        long tenantId = TenantContext.getTenantId();
        AppUserEntity user = appUserMapper.selectOne(new LambdaQueryWrapper<AppUserEntity>()
                .eq(AppUserEntity::getTenantId, tenantId)
                .eq(AppUserEntity::getPhone, phone)
                .last("limit 1"));
        if (user == null || user.getStatus() == null || user.getStatus() != 1) {
            throw new RenException("账号不存在或已停用");
        }
        if (!PasswordUtils.matches(password, user.getPassword())) {
            throw new RenException("手机号或密码错误");
        }

        AppUserTokenEntity tokenEntity = new AppUserTokenEntity();
        tokenEntity.setTenantId(user.getTenantId());
        tokenEntity.setUserId(user.getId());
        tokenEntity.setToken(UUID.randomUUID().toString().replace("-", ""));
        tokenEntity.setExpireDate(new Date(System.currentTimeMillis() + TOKEN_EXPIRE_DAYS * 24 * 3600 * 1000L));
        tokenEntity.setCreateDate(new Date());
        appUserTokenMapper.insert(tokenEntity);

        Map<String, Object> data = new HashMap<>();
        data.put("token", tokenEntity.getToken());
        data.put("expireDate", tokenEntity.getExpireDate());
        data.put("userId", user.getId());
        data.put("tenantId", user.getTenantId());
        data.put("nickname", user.getNickname());
        return new Result<Map<String, Object>>().ok(data);
    }

    @GetMapping("profile")
    @Operation(summary = "当前登录家长信息")
    public Result<Map<String, Object>> profile() {
        AppUserEntity user = AppUserContext.get();
        if (user == null) {
            throw new RenException("未登录");
        }
        Map<String, Object> data = new HashMap<>();
        data.put("userId", user.getId());
        data.put("tenantId", user.getTenantId());
        data.put("phone", user.getPhone());
        data.put("nickname", user.getNickname());
        data.put("avatar", user.getAvatar());
        return new Result<Map<String, Object>>().ok(data);
    }

    @org.springframework.web.bind.annotation.PutMapping("profile")
    @Operation(summary = "修改当前登录家长昵称")
    public Result<Map<String, Object>> updateProfile(@RequestBody Map<String, String> body) {
        AppUserEntity user = AppUserContext.get();
        if (user == null) {
            throw new RenException("未登录");
        }
        String nickname = StringUtils.trim(body.get("nickname"));
        if (StringUtils.isBlank(nickname)) {
            throw new RenException("昵称不能为空");
        }
        if (nickname.length() > 20) {
            throw new RenException("昵称最多20个字符");
        }
        user.setNickname(nickname);
        user.setUpdateDate(new Date());
        appUserMapper.updateById(user);

        Map<String, Object> data = new HashMap<>();
        data.put("userId", user.getId());
        data.put("nickname", nickname);
        return new Result<Map<String, Object>>().ok(data);
    }

    @PostMapping("logout")
    @Operation(summary = "退出登录")
    public Result<Void> logout(jakarta.servlet.http.HttpServletRequest request) {
        String authorization = request.getHeader("Authorization");
        if (StringUtils.isNotBlank(authorization) && authorization.startsWith("Bearer ")) {
            String token = authorization.substring(7).trim();
            appUserTokenMapper.delete(new LambdaQueryWrapper<AppUserTokenEntity>()
                    .eq(AppUserTokenEntity::getToken, token));
        }
        return new Result<>();
    }
}
