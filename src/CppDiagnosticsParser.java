import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 把 g++ 的文本诊断转换为编辑器里的 [start,end) 范围。
 *
 * 只关心 main.cpp 的 error/fatal error；include 进来的系统头文件、warning 和 note
 * 不画波浪线。g++ 给出的是点位置，这里会把点扩展成该处的一个 token（标识符、字符串或符号）。
 */
final class CppDiagnosticsParser {
    private static final Pattern DIAGNOSTIC = Pattern.compile(
            "^(.*?):(\\d+)(?::(\\d+))?\\s*:\\s*(fatal error|error|warning|note)\\s*:\\s*(.*)$");

    private CppDiagnosticsParser() {
    }

    static List<CppDiagnostic> parse(String compilerOutput, String source) {
        if (compilerOutput == null || compilerOutput.isBlank()) {
            return List.of();
        }
        String text = source == null ? "" : source;
        int[] lineStarts = lineStarts(text);
        List<CppDiagnostic> diagnostics = new ArrayList<>();
        Set<String> seen = new HashSet<>();

        for (String rawLine : compilerOutput.split("\\R")) {
            Matcher matcher = DIAGNOSTIC.matcher(rawLine);
            if (!matcher.matches() || !isMainSourceFile(matcher.group(1))) {
                continue;
            }
            String severity = matcher.group(4);
            if (!"error".equals(severity) && !"fatal error".equals(severity)) {
                continue;
            }

            int line = positiveInt(matcher.group(2), 1);
            int column = positiveInt(matcher.group(3), 1);
            int lineIndex = Math.min(line, lineStarts.length) - 1;
            if (lineIndex < 0) {
                continue;
            }
            int lineStart = lineStarts[lineIndex];
            int lineEnd = lineIndex + 1 < lineStarts.length
                    ? lineStarts[lineIndex + 1] : text.length();
            while (lineEnd > lineStart
                    && (text.charAt(lineEnd - 1) == '\n' || text.charAt(lineEnd - 1) == '\r')) {
                lineEnd--;
            }
            Span span = spanAt(text, lineStart, lineEnd, column);
            if (span == null) {
                continue;
            }

            String message = matcher.group(5).stripTrailing();
            if (message.isBlank()) {
                message = "语法错误";
            }
            String key = (lineIndex + 1) + ":" + column + ":" + message;
            if (!seen.add(key)) {
                continue;
            }
            diagnostics.add(new CppDiagnostic(span.start, span.end,
                    lineIndex + 1, column, message));
        }
        diagnostics.sort(Comparator.comparingInt(CppDiagnostic::startOffset));
        return diagnostics;
    }

    private static Span spanAt(String text, int lineStart, int lineEnd, int column) {
        if (lineEnd <= lineStart || text.isEmpty()) {
            return null;
        }
        int target = lineStart + Math.max(0, column - 1);
        target = Math.min(target, lineEnd);
        if (target >= lineEnd) {
            target = lineEnd - 1;
        }
        while (target < lineEnd && Character.isWhitespace(text.charAt(target))) {
            target++;
        }
        if (target >= lineEnd) {
            target = lineEnd - 1;
            while (target > lineStart && Character.isWhitespace(text.charAt(target))) {
                target--;
            }
        }
        if (target >= lineEnd || target >= text.length()
                || Character.isWhitespace(text.charAt(target))) {
            return null;
        }

        int end = target + 1;
        char first = text.charAt(target);
        if (first == '"' || first == '\'') {
            char quote = first;
            while (end < lineEnd) {
                char c = text.charAt(end);
                if (c == '\\' && end + 1 < lineEnd) {
                    end += 2;
                    continue;
                }
                end++;
                if (c == quote) {
                    break;
                }
            }
        } else if (Character.isLetterOrDigit(first) || first == '_') {
            while (end < lineEnd) {
                char c = text.charAt(end);
                if (!Character.isLetterOrDigit(c) && c != '_') {
                    break;
                }
                end++;
            }
        }
        end = Math.min(end, lineEnd);
        return end > target ? new Span(target, end) : null;
    }

    private static boolean isMainSourceFile(String rawFile) {
        String file = rawFile == null ? "" : rawFile.trim();
        if (file.startsWith("\"") && file.endsWith("\"") && file.length() >= 2) {
            file = file.substring(1, file.length() - 1);
        }
        file = file.replace('\\', '/');
        return file.equals("main.cpp") || file.endsWith("/main.cpp");
    }

    private static int positiveInt(String value, int fallback) {
        if (value == null || value.isBlank()) {
            return fallback;
        }
        try {
            return Math.max(1, Integer.parseInt(value));
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    private static int[] lineStarts(String text) {
        List<Integer> starts = new ArrayList<>();
        starts.add(0);
        for (int i = 0; i < text.length(); i++) {
            if (text.charAt(i) == '\n') {
                starts.add(i + 1);
            }
        }
        int[] result = new int[starts.size()];
        for (int i = 0; i < result.length; i++) {
            result[i] = starts.get(i);
        }
        return result;
    }

    private record Span(int start, int end) {
    }
}
