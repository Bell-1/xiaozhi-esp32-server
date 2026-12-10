package xiaozhi.modules.app.auth;

import java.io.IOException;
import java.util.Date;

import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import xiaozhi.common.exception.ErrorCode;
import xiaozhi.common.tenant.TenantContext;
import xiaozhi.common.utils.JsonUtils;
import xiaozhi.common.utils.Result;
import xiaozhi.modules.app.context.AppUserContext;
import xiaozhi.modules.app.dao.AppUserMapper;
import xiaozhi.modules.app.dao.AppUserTokenMapper;
import xiaozhi.modules.app.entity.AppUserEntity;
import xiaozhi.modules.app.entity.AppUserTokenEntity;

/**
 * 家长端鉴权：Bearer Token，独立于平台后台的 Shiro 会话。
 */
@Component
public class AppAuthFilter extends OncePerRequestFilter {

    private static final String AUTH_HEADER = "Authorization";
    private static final String BEARER = "Bearer ";

    private final AppUserMapper appUserMapper;
    private final AppUserTokenMapper appUserTokenMapper;

    public AppAuthFilter(AppUserMapper appUserMapper, AppUserTokenMapper appUserTokenMapper) {
        this.appUserMapper = appUserMapper;
        this.appUserTokenMapper = appUserTokenMapper;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String path = request.getServletPath();
        return "/app/auth/login".equals(path) || "/app/auth/register".equals(path);
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String token = resolveToken(request);
        if (StringUtils.isBlank(token)) {
            unauthorized(request, response);
            return;
        }

        AppUserTokenEntity tokenEntity = appUserTokenMapper.selectOne(
                new LambdaQueryWrapper<AppUserTokenEntity>().eq(AppUserTokenEntity::getToken, token));
        if (tokenEntity == null || tokenEntity.getExpireDate() == null
                || tokenEntity.getExpireDate().before(new Date())) {
            unauthorized(request, response);
            return;
        }

        AppUserEntity user = appUserMapper.selectById(tokenEntity.getUserId());
        if (user == null || user.getStatus() == null || user.getStatus() != 1) {
            unauthorized(request, response);
            return;
        }

        try {
            TenantContext.setTenantId(user.getTenantId());
            AppUserContext.set(user);
            chain.doFilter(request, response);
        } finally {
            AppUserContext.clear();
        }
    }

    private String resolveToken(HttpServletRequest request) {
        String authorization = request.getHeader(AUTH_HEADER);
        if (StringUtils.isNotBlank(authorization) && authorization.startsWith(BEARER)) {
            return authorization.substring(BEARER.length()).trim();
        }
        return null;
    }

    private void unauthorized(HttpServletRequest request, HttpServletResponse response) throws IOException {
        response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
        response.setContentType("application/json;charset=utf-8");
        String origin = request.getHeader("Origin");
        if (StringUtils.isNotBlank(origin)) {
            response.setHeader("Access-Control-Allow-Credentials", "true");
            response.setHeader("Access-Control-Allow-Origin", origin);
        }
        String json = JsonUtils.toJsonString(new Result<Void>().error(ErrorCode.UNAUTHORIZED));
        response.getWriter().print(json);
    }
}
