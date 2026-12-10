package xiaozhi.modules.app.util;

import org.apache.commons.lang3.StringUtils;

import net.sourceforge.pinyin4j.PinyinHelper;

/**
 * 唤醒词工具：把中文唤醒词转成 MultiNet 需要的无声调拼音命令词。
 */
public final class WakeupWordUtils {

    private WakeupWordUtils() {
    }

    public static String toCommand(String word) {
        if (StringUtils.isBlank(word)) {
            return null;
        }
        StringBuilder builder = new StringBuilder();
        for (char c : word.toCharArray()) {
            if (Character.isWhitespace(c)) {
                continue;
            }
            if (c < 0x80) {
                // 字母、数字直接小写使用
                builder.append(Character.toLowerCase(c)).append(' ');
                continue;
            }
            String[] pinyins = PinyinHelper.toHanyuPinyinStringArray(c);
            if (pinyins != null && pinyins.length > 0) {
                builder.append(pinyins[0].replaceAll("\\d", "")).append(' ');
            }
        }
        return builder.toString().trim().replaceAll("\\s+", " ");
    }

    /**
     * MultiNet 中文命令词至少需要 3 个音节，过短的词无法被模型接受。
     */
    public static boolean isCommandValid(String command) {
        if (StringUtils.isBlank(command)) {
            return false;
        }
        return command.trim().split("\\s+").length >= 3;
    }
}
