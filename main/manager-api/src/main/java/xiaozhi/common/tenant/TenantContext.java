package xiaozhi.common.tenant;

/**
 * 当前请求所属租户。
 * 登录认证成功后写入，请求结束时由 TenantCleanupFilter 清理。
 */
public final class TenantContext {

    /** 默认租户：自营平台，存量数据全部归属该租户 */
    public static final long DEFAULT_TENANT_ID = 1L;

    private static final ThreadLocal<Long> HOLDER = new ThreadLocal<>();

    private TenantContext() {
    }

    public static void setTenantId(Long tenantId) {
        HOLDER.set(tenantId == null ? DEFAULT_TENANT_ID : tenantId);
    }

    public static long getTenantId() {
        Long tenantId = HOLDER.get();
        return tenantId == null ? DEFAULT_TENANT_ID : tenantId;
    }

    public static void clear() {
        HOLDER.remove();
    }
}
