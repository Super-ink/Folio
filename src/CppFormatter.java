import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * 保守的 C++ 排版器：只重排缩进和常见空格，不改写代码结构。
 *
 * 处理范围：
 * - 按大括号层级重新缩进（4 空格），预处理器行不缩进；
 * - 去掉行尾空白和行首多余空白；
 * - 赋值号两侧留一个空格、逗号/分号后留一个空格、控制关键字与 ( 之间留空格；
 * - 其它运算符（+ - * / < > 等）保持原样，避免把模板尖括号或指针声明改坏。
 *
 * 行数保持不变，因此调试断点可以在整理后继续沿用。
 */
final class CppFormatter {
    private static final int INDENT_WIDTH = 4;
    private static final Set<String> CONTROL_KEYWORDS = Set.of(
            "if", "for", "while", "switch", "catch");
    private static final Set<String> ACCESS_LABELS = Set.of(
            "public", "protected", "private");

    private CppFormatter() {
    }

    static String format(String source) {
        if (source == null) {
            return "";
        }
        String text = source.replace("\r\n", "\n").replace('\r', '\n');
        if (!text.isEmpty() && text.charAt(0) == '\uFEFF') {
            text = text.substring(1);
        }
        if (text.isEmpty()) {
            return text;
        }
        boolean endsWithNewline = text.endsWith("\n");
        String[] raw = text.split("\n", -1);
        int lineCount = endsWithNewline ? raw.length - 1 : raw.length;

        List<String> result = new ArrayList<>(lineCount);
        int depth = 0;
        int parenDepth = 0;
        boolean inBlockComment = false;
        boolean preprocessorContinuation = false;
        // 当前 switch 里 case 体所在的层级；-1 表示不在 case 体里。
        int caseBodyDepth = -1;

        for (int index = 0; index < lineCount; index++) {
            String line = raw[index];
            boolean preprocessor = !inBlockComment
                    && (preprocessorContinuation || firstNonSpace(line) == '#');
            LineResult parsed = parseLine(line, inBlockComment);
            inBlockComment = parsed.inBlockComment;

            if (preprocessor) {
                result.add(line.strip());
                preprocessorContinuation = line.stripTrailing().endsWith("\\");
                continue;
            }

            String body = parsed.body;
            if (body.isBlank()) {
                result.add("");
                preprocessorContinuation = false;
                continue;
            }

            boolean startsWithClose = body.charAt(0) == '}';
            boolean caseLabel = isCaseLabel(body);
            boolean accessLabel = isAccessLabel(body);
            int level = depth;
            if (startsWithClose || accessLabel) {
                level = Math.max(0, depth - 1);
            }
            int extra = 0;
            if (!startsWithClose && !caseLabel && !accessLabel) {
                if (caseBodyDepth >= 0 && depth == caseBodyDepth) {
                    extra = 1;
                }
                if (parenDepth > 0 && body.charAt(0) != ')' && body.charAt(0) != ']') {
                    extra = Math.max(extra, 1);
                }
            }
            result.add(" ".repeat(Math.max(0, level + extra) * INDENT_WIDTH) + body);

            if (startsWithClose && caseBodyDepth >= depth) {
                caseBodyDepth = -1;
            }
            if (caseLabel) {
                caseBodyDepth = depth;
            }
            depth = Math.max(0, depth + parsed.braceDelta);
            parenDepth = Math.max(0, parenDepth + parsed.parenDelta);
            preprocessorContinuation = false;
        }

        String joined = String.join("\n", result);
        return endsWithNewline ? joined + "\n" : joined;
    }

    private record LineResult(String body, boolean inBlockComment,
                              int braceDelta, int parenDelta) {
    }

    private static LineResult parseLine(String line, boolean inBlock) {
        StringBuilder out = new StringBuilder(line.length());
        boolean pendingSpace = false;
        String lastIdentifier = "";
        int braceDelta = 0;
        int parenDelta = 0;
        int i = 0;
        int length = line.length();

        if (inBlock) {
            int start = 0;
            while (start < length && Character.isWhitespace(line.charAt(start))) {
                start++;
            }
            int close = line.indexOf("*/", start);
            String comment = close < 0 ? line.substring(start)
                    : line.substring(start, close + 2);
            appendBlockContinuation(out, comment);
            if (close < 0) {
                return new LineResult(out.toString().stripTrailing(), true, 0, 0);
            }
            i = close + 2;
            pendingSpace = true;
        }

        while (i < length) {
            char c = line.charAt(i);

            if (c == '/' && i + 1 < length && line.charAt(i + 1) == '/') {
                if (pendingSpace && out.length() > 0) {
                    out.append(' ');
                }
                out.append(line, i, length);
                break;
            }
            if (c == '/' && i + 1 < length && line.charAt(i + 1) == '*') {
                if (pendingSpace && out.length() > 0) {
                    out.append(' ');
                }
                int close = line.indexOf("*/", i + 2);
                if (close < 0) {
                    out.append(line, i, length);
                    inBlock = true;
                    i = length;
                } else {
                    out.append(line, i, close + 2);
                    i = close + 2;
                }
                pendingSpace = true;
                lastIdentifier = "";
                continue;
            }
            if (c == '"' || c == '\'') {
                if (pendingSpace && out.length() > 0) {
                    out.append(' ');
                }
                int start = i;
                i++;
                while (i < length) {
                    char ch = line.charAt(i);
                    if (ch == '\\' && i + 1 < length) {
                        i += 2;
                        continue;
                    }
                    i++;
                    if (ch == c) {
                        break;
                    }
                }
                out.append(line, start, i);
                pendingSpace = false;
                lastIdentifier = "";
                continue;
            }
            if (Character.isWhitespace(c)) {
                pendingSpace = out.length() > 0;
                i++;
                continue;
            }
            if (Character.isLetter(c) || c == '_') {
                int start = i;
                while (i < length) {
                    char ch = line.charAt(i);
                    if (Character.isLetterOrDigit(ch) || ch == '_') {
                        i++;
                    } else {
                        break;
                    }
                }
                if (pendingSpace && out.length() > 0) {
                    out.append(' ');
                }
                out.append(line, start, i);
                pendingSpace = false;
                lastIdentifier = line.substring(start, i);
                continue;
            }

            switch (c) {
                case '(' -> {
                    trimTrailingSpaces(out);
                    if (CONTROL_KEYWORDS.contains(lastIdentifier)) {
                        out.append(' ');
                    }
                    out.append('(');
                    parenDelta++;
                    pendingSpace = false;
                    lastIdentifier = "";
                    i++;
                }
                case ')' -> {
                    trimTrailingSpaces(out);
                    out.append(')');
                    parenDelta--;
                    pendingSpace = false;
                    lastIdentifier = "";
                    i++;
                }
                case '[' -> {
                    trimTrailingSpaces(out);
                    out.append('[');
                    pendingSpace = false;
                    lastIdentifier = "";
                    i++;
                }
                case ']' -> {
                    trimTrailingSpaces(out);
                    out.append(']');
                    pendingSpace = false;
                    lastIdentifier = "";
                    i++;
                }
                case ',' -> {
                    trimTrailingSpaces(out);
                    out.append(',');
                    pendingSpace = true;
                    lastIdentifier = "";
                    i++;
                }
                case ';' -> {
                    trimTrailingSpaces(out);
                    out.append(';');
                    pendingSpace = true;
                    lastIdentifier = "";
                    i++;
                }
                case '{' -> {
                    if (out.length() > 0) {
                        char last = out.charAt(out.length() - 1);
                        if (last != ' ' && last != '{' && last != '(' && last != '[') {
                            out.append(' ');
                        }
                    }
                    out.append('{');
                    braceDelta++;
                    pendingSpace = true;
                    lastIdentifier = "";
                    i++;
                }
                case '}' -> {
                    trimTrailingSpaces(out);
                    if (out.length() > 0) {
                        char last = out.charAt(out.length() - 1);
                        if (last != '{') {
                            out.append(' ');
                        }
                    }
                    out.append('}');
                    braceDelta--;
                    pendingSpace = true;
                    lastIdentifier = "";
                    i++;
                }
                case '=' -> {
                    char next = i + 1 < length ? line.charAt(i + 1) : 0;
                    char previous = out.length() > 0 ? out.charAt(out.length() - 1) : 0;
                    boolean compound = next == '='
                            || "=!<>+-*/%&|^".indexOf(previous) >= 0
                            || "operator".equals(lastIdentifier);
                    if (compound) {
                        if (pendingSpace && out.length() > 0) {
                            out.append(' ');
                        }
                        out.append('=');
                        pendingSpace = false;
                    } else {
                        trimTrailingSpaces(out);
                        if (out.length() > 0) {
                            out.append(' ');
                        }
                        out.append('=');
                        pendingSpace = true;
                    }
                    lastIdentifier = "";
                    i++;
                }
                default -> {
                    if (pendingSpace && out.length() > 0) {
                        out.append(' ');
                    }
                    out.append(c);
                    pendingSpace = false;
                    lastIdentifier = "";
                    i++;
                }
            }
        }

        trimTrailingSpaces(out);
        return new LineResult(out.toString(), inBlock, braceDelta, parenDelta);
    }

    private static void appendBlockContinuation(StringBuilder out, String comment) {
        if (comment.isEmpty()) {
            return;
        }
        // 块注释续行常见写法是 “ * xxx”，保留一个星号前的空格。
        if (comment.charAt(0) == '*') {
            out.append(' ');
        }
        out.append(comment);
    }

    private static void trimTrailingSpaces(StringBuilder out) {
        while (out.length() > 0 && out.charAt(out.length() - 1) == ' ') {
            out.setLength(out.length() - 1);
        }
    }

    private static char firstNonSpace(String line) {
        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);
            if (!Character.isWhitespace(c)) {
                return c;
            }
        }
        return 0;
    }

    private static boolean isCaseLabel(String body) {
        return body.startsWith("case ") || body.startsWith("case(")
                || body.startsWith("case{") || body.startsWith("default:");
    }

    private static boolean isAccessLabel(String body) {
        for (String label : ACCESS_LABELS) {
            if (body.startsWith(label + ":")) {
                return true;
            }
        }
        return false;
    }
}
