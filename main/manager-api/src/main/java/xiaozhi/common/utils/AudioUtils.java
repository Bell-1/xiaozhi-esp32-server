package xiaozhi.common.utils;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.concurrent.TimeUnit;

/**
 * 音频处理工具：小程序录音格式不固定，统一转成 16k 单声道 WAV 后再做声纹处理。
 */
public final class AudioUtils {

    private AudioUtils() {
    }

    /**
     * 将任意 ffmpeg 可识别的音频转换为 16k 单声道 WAV。
     * 转换不可用时回退为原始音频。
     *
     * @param input 原始音频字节
     * @return WAV 字节
     */
    public static byte[] toWav16kMono(byte[] input) {
        if (input == null || input.length == 0) {
            return input;
        }
        Path dir = null;
        try {
            dir = Files.createTempDirectory("vp-audio-");
            Path in = dir.resolve("input.audio");
            Path out = dir.resolve("output.wav");
            Files.write(in, input);
            ProcessBuilder pb = new ProcessBuilder(
                    ffmpegBin(), "-y", "-i", in.toString(),
                    "-ac", "1", "-ar", "16000", "-f", "wav", out.toString());
            pb.redirectErrorStream(true);
            Process process = pb.start();
            // 读取输出，避免管道阻塞
            process.getInputStream().readAllBytes();
            boolean finished = process.waitFor(20, TimeUnit.SECONDS);
            if (!finished) {
                process.destroyForcibly();
                return input;
            }
            if (process.exitValue() == 0 && Files.exists(out) && Files.size(out) > 44) {
                return Files.readAllBytes(out);
            }
        } catch (Exception ignored) {
            // 转换失败时回退原始音频，由下游给出明确错误
        } finally {
            deleteQuietly(dir);
        }
        return input;
    }

    private static String ffmpegBin() {
        String homebrew = "/opt/homebrew/bin/ffmpeg";
        String usrLocal = "/usr/local/bin/ffmpeg";
        if (Files.exists(Paths.get(homebrew))) {
            return homebrew;
        }
        if (Files.exists(Paths.get(usrLocal))) {
            return usrLocal;
        }
        return "ffmpeg";
    }

    private static void deleteQuietly(Path dir) {
        if (dir == null) {
            return;
        }
        try {
            File[] files = dir.toFile().listFiles();
            if (files != null) {
                for (File file : files) {
                    Files.deleteIfExists(file.toPath());
                }
            }
            Files.deleteIfExists(dir);
        } catch (Exception ignored) {
            // 临时文件清理失败不影响主流程
        }
    }
}
