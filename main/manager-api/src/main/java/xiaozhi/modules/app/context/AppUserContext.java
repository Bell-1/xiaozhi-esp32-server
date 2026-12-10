package xiaozhi.modules.app.context;

import xiaozhi.modules.app.entity.AppUserEntity;

/**
 * 家长端登录用户上下文。
 */
public final class AppUserContext {

    private static final ThreadLocal<AppUserEntity> HOLDER = new ThreadLocal<>();

    private AppUserContext() {
    }

    public static void set(AppUserEntity user) {
        HOLDER.set(user);
    }

    public static AppUserEntity get() {
        return HOLDER.get();
    }

    public static Long getUserId() {
        AppUserEntity user = HOLDER.get();
        return user == null ? null : user.getId();
    }

    public static Long getTenantId() {
        AppUserEntity user = HOLDER.get();
        return user == null ? null : user.getTenantId();
    }

    public static void clear() {
        HOLDER.remove();
    }
}
