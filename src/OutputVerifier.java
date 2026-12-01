/**
 * 样例预期输出与程序实际输出的比较。
 *
 * 按常见判题习惯忽略行尾空格和文件末尾多余的空行；行内空格仍然有意义。
 * 预期输出为空（或只有空白）表示该样例没有配置判定，不显示 AC/WA。
 */
final class OutputVerifier {
    private OutputVerifier() {
    }

    static boolean hasExpected(String expected) {
        return expected != null && !expected.isBlank();
    }

    static boolean accepted(String expected, String actual, int exitCode,
                            boolean timedOut, boolean stopped, boolean truncated) {
        if (!hasExpected(expected) || timedOut || stopped || truncated || exitCode != 0) {
            return false;
        }
        return normalize(expected).equals(normalize(actual));
    }

    static String normalize(String text) {
        if (text == null || text.isEmpty()) {
            return "";
        }
        String value = text.replace("\r\n", "\n").replace('\r', '\n');
        if (!value.isEmpty() && value.charAt(0) == 0xFEFF) {
            value = value.substring(1);
        }
        StringBuilder result = new StringBuilder(value.length());
        String[] lines = value.split("\n", -1);
        for (int i = 0; i < lines.length; i++) {
            if (i > 0) {
                result.append('\n');
            }
            result.append(lines[i].stripTrailing());
        }
        return result.toString().stripTrailing();
    }
}
