package xiaozhi.modules.security.config;

import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;
import org.springframework.web.filter.DelegatingFilterProxy;

import xiaozhi.common.tenant.TenantCleanupFilter;
import xiaozhi.modules.app.auth.AppAuthFilter;
import xiaozhi.modules.app.auth.InternalAuthFilter;

/**
 * Filter配置
 * Copyright (c) 人人开源 All rights reserved.
 * Website: https://www.renren.io
 */
@Configuration
public class FilterConfig {

    @Bean
    public FilterRegistrationBean<DelegatingFilterProxy> shiroFilterRegistration() {
        FilterRegistrationBean<DelegatingFilterProxy> registration = new FilterRegistrationBean<>();
        registration.setFilter(new DelegatingFilterProxy("shiroFilter"));
        // 该值缺省为false，表示生命周期由SpringApplicationContext管理，设置为true则表示由ServletContainer管理
        registration.addInitParameter("targetFilterLifecycle", "true");
        registration.setEnabled(true);
        registration.setOrder(Integer.MAX_VALUE - 1);
        registration.addUrlPatterns("/*");
        return registration;
    }

    /**
     * 租户上下文清理：包裹 Shiro 过滤器，请求结束后清理 ThreadLocal。
     */
    @Bean
    public FilterRegistrationBean<TenantCleanupFilter> tenantCleanupFilterRegistration(TenantCleanupFilter filter) {
        FilterRegistrationBean<TenantCleanupFilter> registration = new FilterRegistrationBean<>();
        registration.setFilter(filter);
        registration.setOrder(Ordered.HIGHEST_PRECEDENCE + 10);
        registration.addUrlPatterns("/*");
        return registration;
    }

    /**
     * 家长端 Bearer Token 鉴权，仅作用于 /app/*
     */
    @Bean
    public FilterRegistrationBean<AppAuthFilter> appAuthFilterRegistration(AppAuthFilter filter) {
        FilterRegistrationBean<AppAuthFilter> registration = new FilterRegistrationBean<>();
        registration.setFilter(filter);
        registration.setOrder(Ordered.HIGHEST_PRECEDENCE + 20);
        registration.addUrlPatterns("/app/*");
        return registration;
    }

    /**
     * 语音服务内部接口鉴权，仅作用于 /internal/*
     */
    @Bean
    public FilterRegistrationBean<InternalAuthFilter> internalAuthFilterRegistration(InternalAuthFilter filter) {
        FilterRegistrationBean<InternalAuthFilter> registration = new FilterRegistrationBean<>();
        registration.setFilter(filter);
        registration.setOrder(Ordered.HIGHEST_PRECEDENCE + 30);
        registration.addUrlPatterns("/internal/*");
        return registration;
    }
}
