package xiaozhi.modules.app.controller;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Optional;

import org.apache.commons.lang3.StringUtils;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import io.swagger.v3.oas.annotations.Hidden;
import lombok.AllArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import xiaozhi.common.redis.RedisUtils;
import xiaozhi.modules.device.entity.OtaEntity;
import xiaozhi.modules.device.service.OtaService;

/**
 * 固件临时下载（凭一次性 uuid，10 分钟内有效）。
 */
@Hidden
@Slf4j
@RestController
@RequestMapping("public/firmware")
@AllArgsConstructor
public class PublicFirmwareController {

    private static final String DOWNLOAD_KEY_PREFIX = AppFirmwareController.DOWNLOAD_KEY_PREFIX;
    private static final String COUNT_KEY_PREFIX = "app:firmware:download:count:";
    private static final long EXPIRE_SECONDS = AppFirmwareController.DOWNLOAD_EXPIRE_SECONDS;
    private static final int MAX_DOWNLOADS = 3;

    private final OtaService otaService;
    private final RedisUtils redisUtils;

    @GetMapping("download/{uuid}")
    public ResponseEntity<byte[]> download(@PathVariable String uuid) {
        Object idObj = redisUtils.get(DOWNLOAD_KEY_PREFIX + uuid);
        if (idObj == null) {
            return ResponseEntity.notFound().build();
        }
        String countKey = COUNT_KEY_PREFIX + uuid;
        Integer count = (Integer) Optional.ofNullable(redisUtils.get(countKey)).orElse(0);
        if (count >= MAX_DOWNLOADS) {
            redisUtils.delete(DOWNLOAD_KEY_PREFIX + uuid);
            return ResponseEntity.notFound().build();
        }
        redisUtils.set(countKey, count + 1, EXPIRE_SECONDS);

        OtaEntity ota = otaService.selectById(String.valueOf(idObj));
        if (ota == null || StringUtils.isBlank(ota.getFirmwarePath())) {
            return ResponseEntity.notFound().build();
        }
        Path path = resolvePath(ota.getFirmwarePath());
        if (path == null) {
            return ResponseEntity.notFound().build();
        }
        try {
            byte[] content = Files.readAllBytes(path);
            String fileName = buildFileName(ota, path);
            return ResponseEntity.ok()
                    .contentType(MediaType.APPLICATION_OCTET_STREAM)
                    .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + fileName + "\"")
                    .body(content);
        } catch (IOException e) {
            log.error("读取固件文件失败: {}", path.toAbsolutePath(), e);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).build();
        }
    }

    private Path resolvePath(String firmwarePath) {
        Path path = Paths.get(firmwarePath);
        if (!path.isAbsolute()) {
            path = Paths.get(System.getProperty("user.dir"), firmwarePath);
        }
        if (Files.exists(path) && Files.isRegularFile(path)) {
            return path;
        }
        String fileName = new File(firmwarePath).getName();
        Path altPath = Paths.get(System.getProperty("user.dir"), "firmware", fileName);
        if (Files.exists(altPath) && Files.isRegularFile(altPath)) {
            return altPath;
        }
        return null;
    }

    private String buildFileName(OtaEntity ota, Path path) {
        String fileName = path.getFileName().toString();
        if (fileName.contains(".")) {
            return fileName.replaceAll("[^a-zA-Z0-9._-]", "_");
        }
        String base = (ota.getType() == null ? "firmware" : ota.getType()) + "_"
                + (ota.getVersion() == null ? "latest" : ota.getVersion());
        return base.replaceAll("[^a-zA-Z0-9._-]", "_") + ".bin";
    }
}
