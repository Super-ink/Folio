import javax.swing.JTextPane;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.text.AttributeSet;
import javax.swing.text.BadLocationException;
import javax.swing.text.SimpleAttributeSet;
import javax.swing.text.StyleConstants;
import javax.swing.text.StyledDocument;
import java.awt.Color;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

/**
 * 轻量 C++ 语法着色。没有第三方依赖，也不修改文本内容。
 *
 * 只在编写代码/参考代码编辑器里启用。文本变化后延迟 90ms 重新着色，避免每个按键
 * 都整篇重扫；属性变化本身不进入撤销历史，并通过 undoGuard 临时摘掉 UndoManager。
 *
 * 识别范围：关键字、常见类型、函数名（标识符后紧跟 `(`）、字符串/字符字面量、
 * 行/块注释、数字、预处理行。复杂宏和 raw string 不做完整 C++ 词法分析。
 */
final class CppSyntaxHighlighter {
    private static final int MAX_TEXT_LENGTH = 200_000;
    private static final int DEBOUNCE_MS = 90;

    private static final Set<String> KEYWORDS = Set.of(
            "alignas", "alignof", "asm", "break", "case", "catch", "class", "concept",
            "const", "consteval", "constexpr", "constinit", "const_cast", "continue",
            "co_await", "co_return", "co_yield", "decltype", "default", "delete", "do",
            "dynamic_cast", "else", "enum", "explicit", "export", "extern", "false",
            "final", "for", "friend", "goto", "if", "inline", "mutable", "namespace",
            "new", "noexcept", "nullptr", "operator", "override", "private", "protected",
            "public", "register", "reinterpret_cast", "requires", "return", "sizeof",
            "static", "static_assert", "static_cast", "struct", "switch", "template",
            "this", "thread_local", "throw", "true", "try", "typedef", "typeid",
            "typename", "union", "using", "virtual", "volatile", "while");

    private static final Set<String> TYPES = Set.of(
            "auto", "bool", "char", "char8_t", "char16_t", "char32_t", "double", "float",
            "int", "long", "short", "signed", "unsigned", "void", "wchar_t", "size_t",
            "ssize_t", "ptrdiff_t", "int8_t", "int16_t", "int32_t", "int64_t", "uint8_t",
            "uint16_t", "uint32_t", "uint64_t", "string", "string_view", "vector", "array",
            "deque", "list", "map", "multimap", "set", "multiset", "unordered_map",
            "unordered_set", "queue", "priority_queue", "stack", "pair", "tuple", "bitset",
            "complex", "optional", "variant", "function", "shared_ptr", "unique_ptr",
            "weak_ptr", "ostream", "istream", "istringstream", "ostringstream",
            "stringstream", "std", "cin", "cout", "cerr", "clog", "endl", "greater", "less",
            "numeric_limits");

    private static final AttributeSet DEFAULT_ATTRS = attrs(Theme.TEXT_SOFT, false);
    private static final AttributeSet KEYWORD_ATTRS = attrs(Theme.SYNTAX_KEYWORD, false);
    private static final AttributeSet TYPE_ATTRS = attrs(Theme.SYNTAX_TYPE, false);
    private static final AttributeSet FUNCTION_ATTRS = attrs(Theme.SYNTAX_FUNCTION, false);
    private static final AttributeSet STRING_ATTRS = attrs(Theme.SYNTAX_STRING, false);
    // 注释不用斜体：中文被回退成另外的字体，斜体一斜就歪，且和等宽代码不搭。
    private static final AttributeSet COMMENT_ATTRS = attrs(Theme.SYNTAX_COMMENT, false);
    private static final AttributeSet NUMBER_ATTRS = attrs(Theme.SYNTAX_NUMBER, false);
    private static final AttributeSet PREPROCESSOR_ATTRS = attrs(Theme.SYNTAX_PREPROCESSOR, false);
    private static final Map<Style, AttributeSet> CJK_ATTRS = buildCjkAttrs();

    private enum Style {
        KEYWORD, TYPE, FUNCTION, STRING, COMMENT, NUMBER, PREPROCESSOR
    }

    private record Span(int start, int length, Style style) {
    }

    private final StyledDocument document;
    private final Consumer<Runnable> undoGuard;
    private final Timer timer;

    CppSyntaxHighlighter(JTextPane pane, Consumer<Runnable> undoGuard) {
        if (!(pane.getDocument() instanceof StyledDocument styledDocument)) {
            throw new IllegalArgumentException("syntax highlighting needs a StyledDocument");
        }
        this.document = styledDocument;
        this.undoGuard = undoGuard == null ? Runnable::run : undoGuard;
        this.timer = new Timer(DEBOUNCE_MS, e -> highlightNow());
        timer.setRepeats(false);

        document.addDocumentListener(new DocumentListener() {
            @Override
            public void insertUpdate(DocumentEvent e) {
                schedule();
            }

            @Override
            public void removeUpdate(DocumentEvent e) {
                schedule();
            }

            @Override
            public void changedUpdate(DocumentEvent e) {
                // 属性变化由本类自己产生，不能再触发一次着色。
            }
        });
        SwingUtilities.invokeLater(this::highlightNow);
    }

    void highlightNow() {
        if (!SwingUtilities.isEventDispatchThread()) {
            SwingUtilities.invokeLater(this::highlightNow);
            return;
        }
        int length = document.getLength();
        if (length == 0 || length > MAX_TEXT_LENGTH) {
            return;
        }
        String text;
        try {
            text = document.getText(0, length);
        } catch (BadLocationException e) {
            return;
        }
        List<Span> spans = parse(text);
        undoGuard.accept(() -> applyStyles(spans, text));
    }

    private void schedule() {
        timer.restart();
    }

    /**
     * 整篇恢复默认色后再重新上色。
     * 撤销/粘贴可能改变整段文字，只重置旧 token 容易留下错误颜色。
     */
    private void applyStyles(List<Span> spans, String text) {
        int length = document.getLength();
        try {
            document.setCharacterAttributes(0, length, DEFAULT_ATTRS, true);
            for (Span span : spans) {
                int start = span.start;
                int end = span.start + span.length;
                if (start < 0 || span.length <= 0 || end > length || end > text.length()) {
                    continue;
                }
                // 等宽字体自带中文字形（内置的 Sarasa）就不用拆；否则中文要单独换家族，
                // 不然 Consolas 这类字体画不出汉字，只剩方框。
                if (Theme.monoHandlesCjk()) {
                    document.setCharacterAttributes(start, span.length,
                            attrsFor(span.style, false), false);
                    continue;
                }
                int runStart = start;
                boolean runCjk = isCjk(text.charAt(start));
                for (int i = start + 1; i < end; i++) {
                    boolean cjk = isCjk(text.charAt(i));
                    if (cjk != runCjk) {
                        document.setCharacterAttributes(runStart, i - runStart,
                                attrsFor(span.style, runCjk), false);
                        runStart = i;
                        runCjk = cjk;
                    }
                }
                document.setCharacterAttributes(runStart, end - runStart,
                        attrsFor(span.style, runCjk), false);
            }
        } catch (RuntimeException ignored) {
        }
    }

    private static List<Span> parse(String text) {
        List<Span> spans = new ArrayList<>();
        int length = text.length();
        int i = 0;
        while (i < length) {
            char c = text.charAt(i);

            if (c == '#' && atLineStart(text, i)) {
                int end = lineEnd(text, i);
                add(spans, i, end, Style.PREPROCESSOR);
                i = end;
                continue;
            }

            if (c == '/' && i + 1 < length) {
                char next = text.charAt(i + 1);
                if (next == '/') {
                    int end = lineEnd(text, i);
                    add(spans, i, end, Style.COMMENT);
                    i = end;
                    continue;
                }
                if (next == '*') {
                    int close = text.indexOf("*/", i + 2);
                    int end = close < 0 ? length : close + 2;
                    add(spans, i, end, Style.COMMENT);
                    i = end;
                    continue;
                }
            }

            if (c == '"' || c == '\'') {
                int start = i;
                char quote = c;
                i++;
                while (i < length) {
                    char value = text.charAt(i);
                    if (value == '\\' && i + 1 < length) {
                        i += 2;
                        continue;
                    }
                    if (value == quote) {
                        i++;
                        break;
                    }
                    if (value == '\n') {
                        break;
                    }
                    i++;
                }
                add(spans, start, i, Style.STRING);
                continue;
            }

            if (isIdentifierStart(c)) {
                int start = i;
                i++;
                while (i < length && isIdentifierPart(text.charAt(i))) {
                    i++;
                }
                String word = text.substring(start, i);
                Style style = null;
                if (KEYWORDS.contains(word)) {
                    style = Style.KEYWORD;
                } else if (TYPES.contains(word)) {
                    style = Style.TYPE;
                } else if (looksLikeFunction(text, i)) {
                    style = Style.FUNCTION;
                }
                if (style != null) {
                    add(spans, start, i, style);
                }
                continue;
            }

            if (Character.isDigit(c)
                    || (c == '.' && i + 1 < length && Character.isDigit(text.charAt(i + 1)))) {
                int start = i;
                i++;
                while (i < length) {
                    char value = text.charAt(i);
                    if (Character.isLetterOrDigit(value) || value == '.' || value == '_') {
                        i++;
                        continue;
                    }
                    if ((value == '+' || value == '-') && i > start
                            && (text.charAt(i - 1) == 'e' || text.charAt(i - 1) == 'E')) {
                        i++;
                        continue;
                    }
                    break;
                }
                add(spans, start, i, Style.NUMBER);
                continue;
            }

            i++;
        }
        return spans;
    }

    private static void add(List<Span> spans, int start, int end, Style style) {
        if (end > start) {
            spans.add(new Span(start, end - start, style));
        }
    }

    private static boolean atLineStart(String text, int index) {
        int i = index - 1;
        while (i >= 0 && (text.charAt(i) == ' ' || text.charAt(i) == '\t')) {
            i--;
        }
        return i < 0 || text.charAt(i) == '\n';
    }

    private static int lineEnd(String text, int start) {
        int end = text.indexOf('\n', start);
        return end < 0 ? text.length() : end;
    }

    private static boolean looksLikeFunction(String text, int afterWord) {
        int i = afterWord;
        while (i < text.length()
                && (text.charAt(i) == ' ' || text.charAt(i) == '\t')) {
            i++;
        }
        return i < text.length() && text.charAt(i) == '(';
    }

    private static boolean isIdentifierStart(char c) {
        return c == '_' || Character.isLetter(c);
    }

    private static boolean isIdentifierPart(char c) {
        return c == '_' || Character.isLetterOrDigit(c);
    }

    private static AttributeSet attrsFor(Style style, boolean cjk) {
        if (cjk) {
            return CJK_ATTRS.get(style);
        }
        return switch (style) {
            case KEYWORD -> KEYWORD_ATTRS;
            case TYPE -> TYPE_ATTRS;
            case FUNCTION -> FUNCTION_ATTRS;
            case STRING -> STRING_ATTRS;
            case COMMENT -> COMMENT_ATTRS;
            case NUMBER -> NUMBER_ATTRS;
            case PREPROCESSOR -> PREPROCESSOR_ATTRS;
        };
    }

    /** 同一套颜色，但换成带中文字形的家族；中文注释才不会画成方框。 */
    private static Map<Style, AttributeSet> buildCjkAttrs() {
        Map<Style, AttributeSet> map = new EnumMap<>(Style.class);
        for (Style style : Style.values()) {
            SimpleAttributeSet attrs = new SimpleAttributeSet();
            StyleConstants.setForeground(attrs, colorOf(style));
            StyleConstants.setFontFamily(attrs, Theme.cjkFamily());
            map.put(style, attrs);
        }
        return map;
    }

    private static Color colorOf(Style style) {
        return switch (style) {
            case KEYWORD -> Theme.SYNTAX_KEYWORD;
            case TYPE -> Theme.SYNTAX_TYPE;
            case FUNCTION -> Theme.SYNTAX_FUNCTION;
            case STRING -> Theme.SYNTAX_STRING;
            case COMMENT -> Theme.SYNTAX_COMMENT;
            case NUMBER -> Theme.SYNTAX_NUMBER;
            case PREPROCESSOR -> Theme.SYNTAX_PREPROCESSOR;
        };
    }

    private static boolean isCjk(char c) {
        return c >= 0x2E80;
    }

    private static AttributeSet attrs(Color color, boolean italic) {
        SimpleAttributeSet attrs = new SimpleAttributeSet();
        StyleConstants.setForeground(attrs, color);
        StyleConstants.setItalic(attrs, italic);
        return attrs;
    }
}
