package xiaozhi.modules.app.auth;

import java.io.IOException;

import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import xiaozhi.common.tenant.TenantContext;

/**
 * 内网服务间调用鉴权：X-Service-Token。
 * 仅供 Python 语音服务访问提醒调度接口。
 */
@Component
public class InternalAuthFilter extends OncePerRequestFilter {

    @Value("${xiaozhi.service-token:xiaozhi-internal-2026}")
    private String serviceToken;

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String token = request.getHeader("X-Service-Token");
        if (StringUtils.isBlank(token) || !token.equals(serviceToken)) {
            response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
            response.setContentType("application/json;charset=utf-8");
            response.getWriter().print("{\"code\":401,\"msg\":\"invalid service token\",\"data\":null}");
            return;
        }
        String tenant = request.getHeader("X-Tenant-Id");
        try {
            TenantContext.setTenantId(StringUtils.isBlank(tenant) ? 1L : Long.parseLong(tenant));
        } catch (NumberFormatException e) {
            TenantContext.setTenantId(1L);
        }
        chain.doFilter(request, response);
    }
}
