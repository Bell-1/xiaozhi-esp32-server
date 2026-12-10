-- 移除本地和风天气插件：天气查询改由 MCP（qweather-mcp）提供
DELETE FROM `ai_agent_plugin_mapping` WHERE `plugin_id` = 'SYSTEM_PLUGIN_WEATHER';
DELETE FROM `ai_model_provider` WHERE `id` = 'SYSTEM_PLUGIN_WEATHER';
DELETE FROM `sys_params` WHERE `param_code` IN (
    'plugins.get_weather.api_key',
    'plugins.get_weather.api_host',
    'plugins.get_weather.default_location'
);
