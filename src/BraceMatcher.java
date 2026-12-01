import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

/** 找到 C++ 文本里成对的 { }，忽略字符串、字符字面量和注释中的括号。 */
final class BraceMatcher {
    record Pair(int openOffset, int closeOffset, int depth) {
    }

    private BraceMatcher() {
    }

    static List<Pair> pairs(String text) {
        if (text == null || text.isEmpty()) {
            return List.of();
        }
        List<Pair> pairs = new ArrayList<>();
        Deque<Open> stack = new ArrayDeque<>();
        boolean lineComment = false;
        boolean blockComment = false;
        char quote = 0;
        int i = 0;
        while (i < text.length()) {
            char c = text.charAt(i);
            if (lineComment) {
                if (c == '\n') {
                    lineComment = false;
                }
                i++;
                continue;
            }
            if (blockComment) {
                if (c == '*' && i + 1 < text.length() && text.charAt(i + 1) == '/') {
                    blockComment = false;
                    i += 2;
                } else {
                    i++;
                }
                continue;
            }
            if (quote != 0) {
                if (c == '\\' && i + 1 < text.length()) {
                    i += 2;
                    continue;
                }
                if (c == quote) {
                    quote = 0;
                } else if (c == '\n') {
                    quote = 0;
                }
                i++;
                continue;
            }
            if (c == '/' && i + 1 < text.length() && text.charAt(i + 1) == '/') {
                lineComment = true;
                i += 2;
                continue;
            }
            if (c == '/' && i + 1 < text.length() && text.charAt(i + 1) == '*') {
                blockComment = true;
                i += 2;
                continue;
            }
            if (c == '"' || c == '\'') {
                quote = c;
                i++;
                continue;
            }
            if (c == '{') {
                stack.push(new Open(i, stack.size()));
            } else if (c == '}' && !stack.isEmpty()) {
                Open open = stack.pop();
                pairs.add(new Pair(open.offset, i, open.depth));
            }
            i++;
        }
        return pairs;
    }

    private record Open(int offset, int depth) {
    }
}
