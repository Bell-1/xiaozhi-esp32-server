package xiaozhi.common.config;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.ResourceHandlerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import lombok.extern.slf4j.Slf4j;

/**
 * 音色试听文件静态资源映射
 */
@Slf4j
@Configuration
public class VoicePreviewWebConfig implements WebMvcConfigurer {

    @Value("${voice-preview.path:./data/voice-preview}")
    private String voicePreviewPath;

    @Override
    public void addResourceHandlers(ResourceHandlerRegistry registry) {
        Path previewDir = Paths.get(voicePreviewPath).toAbsolutePath().normalize();
        try {
            Files.createDirectories(previewDir);
        } catch (IOException e) {
            log.warn("创建音色试听目录失败: {}", previewDir, e);
        }
        registry.addResourceHandler("/voice-preview/**")
                .addResourceLocations(previewDir.toUri().toString())
                .setCachePeriod(3600);
    }
}
