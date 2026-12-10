package xiaozhi.common.tenant;

import java.util.Set;

import com.baomidou.mybatisplus.extension.plugins.handler.TenantLineHandler;

import net.sf.jsqlparser.expression.Expression;
import net.sf.jsqlparser.expression.LongValue;

/**
 * MyBatis-Plus 租户拦截器：自动为业务表追加 tenant_id 条件。
 * 平台级共享表、登录认证相关表不参与自动隔离。
 */
public class TenantLineHandlerImpl implements TenantLineHandler {

    private static final Set<String> IGNORE_TABLES = Set.of(
            // 租户表自身
            "tenant",
            // 平台级共享配置
            "sys_params",
            "sys_dict_type",
            "sys_dict_data",
            "ai_model_provider",
            "ai_model_config",
            // 登录认证：在设置租户上下文之前就需要查询
            "sys_user",
            "sys_user_token",
            "app_user",
            "app_user_token"
    );

    @Override
    public Expression getTenantId() {
        return new LongValue(TenantContext.getTenantId());
    }

    @Override
    public String getTenantIdColumn() {
        return "tenant_id";
    }

    @Override
    public boolean ignoreTable(String tableName) {
        if (tableName == null) {
            return true;
        }
        return IGNORE_TABLES.contains(tableName.toLowerCase());
    }
}
