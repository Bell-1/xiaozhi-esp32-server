-- 家长端设备级角色与音色覆盖
ALTER TABLE `app_device_binding`
  ADD COLUMN `role_template_id` varchar(32) DEFAULT NULL
    COMMENT '家长选择的角色模板ID(ai_agent_template.id)，NULL=跟随智能体默认角色',
  ADD COLUMN `tts_voice_id` varchar(32) DEFAULT NULL
    COMMENT '家长选择的音色ID(ai_tts_voice.id)，NULL=跟随智能体默认音色';
