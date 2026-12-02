import javax.swing.AbstractAction;
import javax.swing.Action;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextPane;
import javax.swing.KeyStroke;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import javax.swing.border.EmptyBorder;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.event.UndoableEditListener;
import javax.swing.text.AbstractDocument;
import javax.swing.text.AttributeSet;
import javax.swing.text.BadLocationException;
import javax.swing.text.Caret;
import javax.swing.text.Document;
import javax.swing.text.DocumentFilter;
import javax.swing.text.Element;
import javax.swing.text.Highlighter;
import javax.swing.text.SimpleAttributeSet;
import javax.swing.text.StyleConstants;
import javax.swing.text.StyledDocument;
import javax.swing.undo.UndoableEdit;
import java.awt.BasicStroke;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Insets;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.Toolkit;
import java.awt.datatransfer.Clipboard;
import java.awt.datatransfer.DataFlavor;
import java.awt.datatransfer.StringSelection;
import java.awt.event.ActionEvent;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.geom.Path2D;
import java.awt.geom.Rectangle2D;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

/**
 * 带基础编辑快捷键、占位文字和调试高亮的代码输入区。
 *
 * 行号由 showLineNumbers 控制：目前只有主窗口中间的编写区开启，参考栏关闭。
 * 行号直接画在 JTextPane 自己的 paintComponent 里，靠左边 inset 让出栏宽，
 * 而不是独立 JComponent——独立组件在滚动/缩放时会出现跨控件残影。
 * 行定位另有底部“行 N，列 M”状态条、断点行和当前执行行高亮承担。
 * 使用 JTextPane 而不是 JTextArea，是为了在 Consolas 字体下正确显示中文注释。
 */
final class CodeEditor extends JPanel {
    private static final Color BORDER_COLOR = Theme.BORDER_SOFT;
    private static final Insets TEXT_INSETS = new Insets(8, 10, 8, 10);
    /** 段落行距增量：0.25 表示行高比字高多四分之一，约 21px 一行。 */
    private static final float LINE_SPACING_EXTRA = 0.25f;
    private static final int GUTTER_PAD_LEFT = 7;
    private static final int GUTTER_PAD_RIGHT = 11;
    private static final int MAX_BRACE_GUIDES = 500;
    // 只在明确的模板名后补尖括号，避免把 sum<10、a<b 这类比较也补成一对。
    private static final Set<String> ANGLE_TEMPLATE_NAMES = Set.of(
            "vector", "map", "set", "unordered_map", "unordered_set", "multimap", "multiset",
            "deque", "list", "stack", "queue", "priority_queue", "pair", "tuple", "array",
            "bitset", "basic_string", "function", "greater", "less", "greater_equal",
            "less_equal", "numeric_limits", "shared_ptr", "unique_ptr", "weak_ptr",
            "allocator", "char_traits", "complex", "duration", "time_point", "is_same",
            "is_integral", "enable_if", "valarray");

    private final EditorPane area;
    private final JScrollPane scroll;
    private final String placeholder;
    private final boolean showLineNumbers;
    private final List<TextEdit> undoEdits = new ArrayList<>();
    private final List<TextEdit> redoEdits = new ArrayList<>();
    private String historyText = "";
    private boolean applyingHistory;
    // 只把真正的文本增删记入历史；语法着色产生的属性编辑不进入 Ctrl+Z 历史。
    private final UndoableEditListener undoBridge = event -> {
        if (!applyingHistory && isTextEdit(event.getEdit())) {
            recordHistoryEdit();
        }
    };
    private final Set<Integer> breakpointLines = new TreeSet<>();
    private final List<Object> debugHighlightTags = new ArrayList<>();
    private final List<Object> diagnosticTags = new ArrayList<>();
    private final List<Object> occurrenceTags = new ArrayList<>();
    private final List<BraceGuide> braceGuides = new ArrayList<>();
    private Object braceGuideTag;
    private List<CppDiagnostic> diagnostics = List.of();
    private Timer occurrenceTimer;
    private boolean occurrenceHighlightEnabled;
    private boolean braceGuidesEnabled;
    private boolean braceGuideRefreshQueued;
    private boolean caretKeysRetryScheduled;
    private int gutterWidth;
    private int lastLineCount = -1;
    private Integer executionLine;
    private JLabel caretStatus;
    private boolean caretStatusEnabled;
    private boolean autoPairsEnabled;
    private boolean suppressAutoPair;
    private CppSyntaxHighlighter syntaxHighlighter;

    CodeEditor(String placeholder, boolean showLineNumbers, int fontSize) {
        super(new BorderLayout());
        this.placeholder = placeholder;
        this.showLineNumbers = showLineNumbers;
        setOpaque(true);
        setBackground(Theme.EDITOR_BG);
        setBorder(new EmptyBorder(0, 0, 0, 0));

        area = new EditorPane();
        area.setContentType("text/plain");
        area.setFont(Theme.mono(Font.PLAIN, fontSize));
        area.setBackground(Theme.EDITOR_BG);
        area.setForeground(Theme.TEXT_SOFT);
        area.setCaretColor(Theme.ACCENT);
        area.setSelectionColor(Theme.SELECTION);
        area.setSelectedTextColor(Theme.TEXT);
        area.setOpaque(true);
        area.setBorder(new EmptyBorder(TEXT_INSETS));

        scroll = new JScrollPane(area);
        scroll.setBorder(null);
        // 视口边框也要清：L&F 默认会给视图外围补一圈浅线。
        scroll.setViewportBorder(new EmptyBorder(0, 0, 0, 0));
        scroll.setOpaque(true);
        scroll.getViewport().setOpaque(true);
        Theme.installScroll(scroll, Theme.EDITOR_BG);

        add(scroll, BorderLayout.CENTER);
        updateGutterWidth();

        lastLineCount = lineCount(area);
        area.getDocument().addDocumentListener(new DocumentListener() {
            @Override
            public void insertUpdate(DocumentEvent e) {
                documentChanged();
            }

            @Override
            public void removeUpdate(DocumentEvent e) {
                documentChanged();
            }

            @Override
            public void changedUpdate(DocumentEvent e) {
                // 颜色/字体等属性变化不影响行数或光标位置，避免语法着色触发多余刷新。
            }
        });
        installUndo();
        installEditingKeys();
        applyLineSpacing();
    }

    /**
     * 占位文字画在滚动面板的上层。
     * 代码区不换行后，空文档的文本组件宽度只有十几像素，画在它自己身上会被裁成半个字。
     */
    @Override
    protected void paintChildren(Graphics g) {
        super.paintChildren(g);
        if (placeholder == null || area.getDocument().getLength() != 0) {
            return;
        }
        Graphics2D g2 = (Graphics2D) g.create();
        try {
            g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING,
                    RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            // 占位文字包含中文，必须用带中文字形的界面字体。
            g2.setFont(Theme.ui(Font.PLAIN, 12));
            FontMetrics fm = g2.getFontMetrics();
            // 和光标同一位置（左上角），而不是居中：居中的空状态只留给只读的输出区。
            Rectangle bounds = scroll.getBounds();
            Insets insets = area.getInsets();
            FontMetrics textMetrics = area.getFontMetrics(area.getFont());
            // 往右让 3px：不然光标正好压在第一个字上，看着像糊了。
            int x = bounds.x + insets.left + 3;
            int y = bounds.y + insets.top + textMetrics.getAscent();
            g2.setColor(Theme.alpha(Theme.MUTED, 205));
            g2.drawString(placeholder, x, y);
        } finally {
            g2.dispose();
        }
    }

    private void documentChanged() {
        SwingUtilities.invokeLater(() -> {
            int lines = lineCount(area);
            if (showLineNumbers && lines != lastLineCount) {
                lastLineCount = lines;
                updateGutterWidth();
            }
            updateCaretStatus();
            area.revalidate();
            // 占位文字画在本组件上，清空/写入内容时要跟着重画。
            repaint();
        });
    }

    /**
     * 按行号位数重算行号栏宽度，并把文本左边距让出来。
     * 行号直接画在文本组件内部，所以只需要留出左侧空间，不存在独立的行号组件。
     */
    private void updateGutterWidth() {
        if (!showLineNumbers) {
            return;
        }
        FontMetrics fm = area.getFontMetrics(area.getFont());
        int digits = Integer.toString(Math.max(1, lineCount(area))).length();
        gutterWidth = GUTTER_PAD_LEFT + GUTTER_PAD_RIGHT + digits * fm.charWidth('0') + 3;
        area.setBorder(new EmptyBorder(TEXT_INSETS.top, TEXT_INSETS.left + gutterWidth,
                TEXT_INSETS.bottom, TEXT_INSETS.right));
        area.revalidate();
        area.repaint();
    }

    JTextPane getTextArea() {
        return area;
    }

    String getText() {
        // JEditorPane.getText() 会把 LF 写成平台换行符（Windows 上是 CRLF），
        // 而文档里的偏移是按 LF 计算的；直接读 Document 才能保证偏移和高亮一致。
        Document document = area.getDocument();
        try {
            return document.getText(0, document.getLength());
        } catch (BadLocationException e) {
            return "";
        }
    }

    /**
     * JTextPane 不会把 CRLF 归一化；文档里残留的 \r 会让 modelToView2D 算错 x，
     * 表现为粘贴代码后大括号竖虚线错位。所有进入编辑器的文本统一转成 LF。
     */
    private static String normalizeLineEndings(String text) {
        if (text == null || text.indexOf('\r') < 0) {
            return text;
        }
        return text.replace("\r\n", "\n").replace('\r', '\n');
    }

    void setText(String text) {
        removeDebugHighlights();
        removeOccurrenceHighlights();
        removeBraceGuides();
        boolean previousSuppress = suppressAutoPair;
        boolean previousApplyingHistory = applyingHistory;
        suppressAutoPair = true;
        applyingHistory = true;
        try {
            setTextDetached(normalizeLineEndings(text == null ? "" : text));
        } finally {
            suppressAutoPair = previousSuppress;
            applyingHistory = previousApplyingHistory;
        }
        area.setCaretPosition(0);
        undoEdits.clear();
        redoEdits.clear();
        historyText = getText();
        lastLineCount = lineCount(area);
        updateGutterWidth();
        updateCaretStatus();
        refreshDebugHighlights();
    }

    /**
     * 用模板替换内容，但保留撤销历史。
     * 参考模板是“换一份参考”，不是销毁当前文本；用户可以 Ctrl+Z 回到打开前的内容。
     */
    void replaceTextKeepingUndo(String text) {
        replaceTextKeepingUndo(text, 1, 1);
    }

    /** 整理格式：替换整篇文本，但保留撤销历史，并把光标放回原来的行/列。 */
    void applyFormatted(String text) {
        replaceTextKeepingUndo(text, getCaretLine(), getCaretColumn());
    }

    private void replaceTextKeepingUndo(String text, int caretLine, int caretColumn) {
        removeOccurrenceHighlights();
        removeBraceGuides();
        String value = normalizeLineEndings(text == null ? "" : text);
        String before = getText();
        boolean previousSuppress = suppressAutoPair;
        boolean previousApplyingHistory = applyingHistory;
        suppressAutoPair = true;
        applyingHistory = true;
        try {
            removeDebugHighlights();
            setTextDetached(value);
            restoreCaret(caretLine, caretColumn);
        } finally {
            suppressAutoPair = previousSuppress;
            applyingHistory = previousApplyingHistory;
        }
        String after = getText();
        if (!after.equals(before)) {
            addHistoryEdit(TextEdit.between(before, after));
        } else {
            historyText = after;
        }
        lastLineCount = lineCount(area);
        updateGutterWidth();
        updateCaretStatus();
        refreshDebugHighlights();
    }

    private void restoreCaret(int line, int column) {
        int totalLines = lineCount(area);
        int targetLine = Math.max(1, Math.min(line, totalLines));
        int start = lineStartOffset(targetLine);
        int end = lineEndOffset(targetLine);
        int length = area.getDocument().getLength();
        int maxOffset = end <= start ? start : (end < length ? end - 1 : end);
        int offset = Math.min(start + Math.max(0, column - 1), maxOffset);
        area.setCaretPosition(Math.max(0, Math.min(offset, length)));
    }

    /**
     * 整篇替换文本时临时从组件移除 Caret。
     * 否则 remove 事件里的 AttributeTracker 可能在元素更新期间抛 NPE，
     * 让 setText 只删掉一半内容。通过 setCaret(null) 移除还能避免重绘线程
     * 访问已经 deinstall、不再持有 component 的 DefaultCaret。
     */
    private void setTextDetached(String text) {
        Caret caret = area.getCaret();
        if (caret != null) {
            area.setCaret(null);
        }
        try {
            area.setText(text);
            applyLineSpacing();
        } finally {
            if (caret != null) {
                area.setCaret(caret);
            }
        }
    }

    /** 行距放到 1.5 倍：长代码和中文注释都不挤在一起。 */
    private void applyLineSpacing() {
        SimpleAttributeSet spacing = new SimpleAttributeSet();
        StyleConstants.setLineSpacing(spacing, LINE_SPACING_EXTRA);
        // 直接改文档：setParagraphAttributes 依赖 caret，换文本时 caret 被临时摘掉了。
        if (area.getDocument() instanceof StyledDocument styled) {
            styled.setParagraphAttributes(0, styled.getLength(), spacing, false);
        }
    }

    /** 实际行高（含行距），行号栏要和正文对齐就得按这个算。 */
    private static int lineHeight(FontMetrics fm) {
        return Math.max(1, Math.round(fm.getHeight() * (1f + LINE_SPACING_EXTRA)));
    }

    void setEditable(boolean editable) {
        area.setEditable(editable);
        area.setCursor(java.awt.Cursor.getPredefinedCursor(
                editable ? java.awt.Cursor.TEXT_CURSOR : java.awt.Cursor.DEFAULT_CURSOR));
    }

    boolean isEditable() {
        return area.isEditable();
    }

    /** 启用轻量 C++ 语法着色；只给编写代码/参考代码编辑器调用。 */
    void enableSyntaxColors() {
        if (syntaxHighlighter != null) {
            return;
        }
        syntaxHighlighter = new CppSyntaxHighlighter(area, this::withoutUndoRecording);
    }

    /** 语法着色只设置字符属性，不应出现在 Ctrl+Z 历史里。 */
    private void withoutUndoRecording(Runnable action) {
        Document document = area.getDocument();
        document.removeUndoableEditListener(undoBridge);
        try {
            action.run();
        } finally {
            document.addUndoableEditListener(undoBridge);
        }
    }

    /**
     * 像 VS Code 一样自动补全成对括号：
     * 输入 (、[、{ 自动补右半边；光标在自动补出的右半边前时，再输入右半边会直接越过。
     * 样例输入编辑器不调用这个方法。
     */
    void enableAutoPairs() {
        if (autoPairsEnabled) {
            return;
        }
        autoPairsEnabled = true;
        Document document = area.getDocument();
        if (document instanceof AbstractDocument abstractDocument) {
            DocumentFilter previous = abstractDocument.getDocumentFilter();
            abstractDocument.setDocumentFilter(new AutoPairFilter(previous));
        }
    }

    /** 在编辑器底部显示“行 N，列 M”，替代行号栏的定位作用。 */
    void enableCaretStatus() {
        if (caretStatusEnabled) {
            return;
        }
        caretStatusEnabled = true;
        caretStatus = new JLabel();
        caretStatus.setFont(Theme.ui(Font.PLAIN, 10));
        caretStatus.setForeground(Theme.FAINT);
        caretStatus.setOpaque(false);
        caretStatus.setBorder(new EmptyBorder(4, 10, 4, 10));
        add(caretStatus, BorderLayout.SOUTH);
        area.addCaretListener(e -> updateCaretStatus());
        updateCaretStatus();
        revalidate();
    }

    int getCaretLine() {
        Element root = area.getDocument().getDefaultRootElement();
        int count = root.getElementCount();
        if (count <= 0) {
            return 1;
        }
        int offset = Math.min(area.getCaretPosition(), area.getDocument().getLength());
        int index = Math.max(0, Math.min(count - 1, root.getElementIndex(offset)));
        return index + 1;
    }

    int getCaretColumn() {
        Element line = elementForCaret();
        if (line == null) {
            return 1;
        }
        int offset = Math.min(area.getCaretPosition(), area.getDocument().getLength());
        return Math.max(1, offset - line.getStartOffset() + 1);
    }

    /** 撤销/重绘瞬间元素结构可能和光标暂时不同步，getElement() 可能返回 null。 */
    private Element elementForCaret() {
        Element root = area.getDocument().getDefaultRootElement();
        int count = root.getElementCount();
        if (count <= 0) {
            return null;
        }
        int offset = Math.min(area.getCaretPosition(), area.getDocument().getLength());
        int index = Math.max(0, Math.min(count - 1, root.getElementIndex(offset)));
        return root.getElement(index);
    }

    int lineStartOffset(int line) {
        Element element = lineElement(line);
        return element == null ? 0 : element.getStartOffset();
    }

    int lineEndOffset(int line) {
        Element element = lineElement(line);
        return element == null ? area.getDocument().getLength() : element.getEndOffset();
    }

    private Element lineElement(int line) {
        Element root = area.getDocument().getDefaultRootElement();
        int count = root.getElementCount();
        if (count <= 0) {
            return null;
        }
        int index = Math.max(0, Math.min(count - 1, line - 1));
        return root.getElement(index);
    }

    /** 把某一行滚动到视野内；已经在视野里时不动，避免单步时画面来回跳。 */
    void scrollToLine(int line) {
        if (line < 1) {
            return;
        }
        try {
            Rectangle2D rect = area.modelToView2D(lineStartOffset(line));
            if (rect == null) {
                return;
            }
            Rectangle visible = area.getVisibleRect();
            double top = rect.getMinY();
            double bottom = rect.getMaxY();
            if (top >= visible.y && bottom <= visible.y + visible.height) {
                return;
            }
            int y = Math.max(0, (int) rect.getY() - visible.height / 3);
            area.scrollRectToVisible(new Rectangle(visible.x, y, visible.width, visible.height));
        } catch (Exception ignored) {
        }
    }

    void setBreakpointLines(Set<Integer> lines) {
        breakpointLines.clear();
        if (lines != null) {
            for (Integer line : lines) {
                if (line != null && line > 0) {
                    breakpointLines.add(line);
                }
            }
        }
        refreshDebugHighlights();
        updateCaretStatus();
    }

    /** null 表示当前没有停在任何一行。 */
    void setExecutionLine(Integer line) {
        executionLine = line != null && line > 0 ? line : null;
        refreshDebugHighlights();
        updateCaretStatus();
    }

    void clearDebugHighlights() {
        breakpointLines.clear();
        executionLine = null;
        refreshDebugHighlights();
        updateCaretStatus();
    }

    /**
     * 选中一段单行内容时，给文档里其他完全相同的内容加一层柔和高亮。
     * 选区本身不重复绘制（Swing 自己的选择色已经足够醒目）。
     */
    void enableSelectionOccurrences() {
        if (occurrenceHighlightEnabled) {
            return;
        }
        occurrenceHighlightEnabled = true;
        occurrenceTimer = new Timer(35, e -> refreshOccurrenceHighlights());
        occurrenceTimer.setRepeats(false);
        area.addCaretListener(e -> scheduleOccurrenceRefresh());
        area.getDocument().addDocumentListener(new DocumentListener() {
            @Override
            public void insertUpdate(DocumentEvent e) {
                scheduleOccurrenceRefresh();
            }

            @Override
            public void removeUpdate(DocumentEvent e) {
                scheduleOccurrenceRefresh();
            }

            @Override
            public void changedUpdate(DocumentEvent e) {
            }
        });
    }

    private void scheduleOccurrenceRefresh() {
        if (occurrenceTimer != null) {
            occurrenceTimer.restart();
        }
    }

    private void refreshOccurrenceHighlights() {
        removeOccurrenceHighlights();
        if (!occurrenceHighlightEnabled || area.getSelectionStart() == area.getSelectionEnd()) {
            return;
        }
        int selectionStart = area.getSelectionStart();
        int selectionEnd = area.getSelectionEnd();
        String needle;
        String text;
        try {
            needle = area.getDocument().getText(selectionStart, selectionEnd - selectionStart);
            if (needle.isBlank() || needle.indexOf('\n') >= 0 || needle.indexOf('\r') >= 0
                    || needle.length() > 120) {
                return;
            }
            text = area.getDocument().getText(0, area.getDocument().getLength());
        } catch (BadLocationException e) {
            return;
        }
        if (text.length() > 200_000) {
            return;
        }

        Highlighter highlighter = area.getHighlighter();
        int index = text.indexOf(needle);
        int count = 0;
        while (index >= 0 && count < 200) {
            boolean original = index == selectionStart
                    && index + needle.length() == selectionEnd;
            if (!original) {
                try {
                    Object tag = highlighter.addHighlight(index,
                            index + needle.length(), OCCURRENCE_PAINTER);
                    occurrenceTags.add(tag);
                } catch (BadLocationException e) {
                    break;
                }
            }
            count++;
            index = text.indexOf(needle, index + Math.max(1, needle.length()));
        }
    }

    int occurrenceHighlightCount() {
        return occurrenceTags.size();
    }

    private void removeOccurrenceHighlights() {
        Highlighter highlighter = area.getHighlighter();
        for (Object tag : occurrenceTags) {
            try {
                highlighter.removeHighlight(tag);
            } catch (RuntimeException ignored) {
            }
        }
        occurrenceTags.clear();
    }

    /**
     * 给成对的 { } 之间画彩色竖虚线。线画在 Highlighter 层，位于文字下方，
     * 不影响编辑、断点和当前执行行的高亮。
     *
     * 文本变化后尽快重算，但不在 DocumentListener 里直接改 Highlighter：
     * 文档锁和高亮锁交叉获取会和 EDT 绘制互相等待（偶发死锁）。
     */
    void enableBraceGuides() {
        if (braceGuidesEnabled) {
            return;
        }
        braceGuidesEnabled = true;
        area.getDocument().addDocumentListener(new DocumentListener() {
            @Override
            public void insertUpdate(DocumentEvent e) {
                scheduleBraceGuides();
            }

            @Override
            public void removeUpdate(DocumentEvent e) {
                scheduleBraceGuides();
            }

            @Override
            public void changedUpdate(DocumentEvent e) {
            }
        });
        scheduleBraceGuides();
    }

    /** 合并同一轮里的多次文档变化，只重算一次。 */
    private void scheduleBraceGuides() {
        if (braceGuideRefreshQueued) {
            return;
        }
        braceGuideRefreshQueued = true;
        SwingUtilities.invokeLater(() -> {
            braceGuideRefreshQueued = false;
            refreshBraceGuides();
        });
    }

    private void refreshBraceGuides() {
        removeBraceGuides();
        if (!braceGuidesEnabled) {
            return;
        }
        String text = getText();
        if (text.length() < 2 || text.length() > 200_000) {
            return;
        }
        List<BraceMatcher.Pair> pairs = BraceMatcher.pairs(text);
        if (pairs.isEmpty()) {
            return;
        }
        Element root = area.getDocument().getDefaultRootElement();
        for (BraceMatcher.Pair pair : pairs) {
            int openLine = root.getElementIndex(pair.openOffset());
            int closeLine = root.getElementIndex(pair.closeOffset());
            if (openLine == closeLine) {
                continue;
            }
            braceGuides.add(new BraceGuide(pair.openOffset(), pair.closeOffset(),
                    openLine, closeLine, pair.depth()));
            if (braceGuides.size() >= MAX_BRACE_GUIDES) {
                break;
            }
        }
        if (braceGuides.isEmpty()) {
            return;
        }
        // 整篇只挂一个高亮 tag，由绘制层自己挑出可视区域内的括号，
        // 避免每次编辑都批量 add/remove 几百个 tag。
        int length = area.getDocument().getLength();
        try {
            braceGuideTag = area.getHighlighter().addHighlight(0, length, braceGuideLayer);
        } catch (BadLocationException ignored) {
            braceGuideTag = null;
        }
    }

    private void removeBraceGuides() {
        braceGuides.clear();
        if (braceGuideTag != null) {
            try {
                area.getHighlighter().removeHighlight(braceGuideTag);
            } catch (RuntimeException ignored) {
            }
            braceGuideTag = null;
        }
    }

    int braceGuideCount() {
        return braceGuides.size();
    }

    /** 设置编译器语法错误的红色波浪线。列表为空时恢复干净状态。 */
    void setDiagnostics(List<CppDiagnostic> diagnostics) {
        this.diagnostics = diagnostics == null ? List.of() : List.copyOf(diagnostics);
        Highlighter highlighter = area.getHighlighter();
        for (Object tag : diagnosticTags) {
            try {
                highlighter.removeHighlight(tag);
            } catch (RuntimeException ignored) {
            }
        }
        diagnosticTags.clear();

        int length = area.getDocument().getLength();
        for (CppDiagnostic diagnostic : this.diagnostics) {
            if (diagnostic == null || length == 0) {
                continue;
            }
            int start = Math.max(0, Math.min(diagnostic.startOffset(), length));
            int end = Math.max(start + 1,
                    Math.min(diagnostic.endOffset(), length));
            if (start < length && start < end) {
                try {
                    Object tag = highlighter.addHighlight(start, end, DIAGNOSTIC_PAINTER);
                    diagnosticTags.add(tag);
                } catch (BadLocationException ignored) {
                }
            }
        }
        updateCaretStatus();
        area.repaint();
    }

    void clearDiagnostics() {
        setDiagnostics(List.of());
    }

    List<CppDiagnostic> diagnostics() {
        return diagnostics;
    }

    private CppDiagnostic diagnosticAt(int offset) {
        for (CppDiagnostic diagnostic : diagnostics) {
            if (offset >= diagnostic.startOffset() && offset <= diagnostic.endOffset()) {
                return diagnostic;
            }
        }
        return null;
    }

    private void updateCaretStatus() {
        if (caretStatus == null) {
            return;
        }
        StringBuilder text = new StringBuilder()
                .append("行 ").append(getCaretLine())
                .append("，列 ").append(getCaretColumn());
        int line = getCaretLine();
        if (executionLine != null && executionLine == line) {
            text.append(" · 调试停在此行");
        } else if (breakpointLines.contains(line)) {
            text.append(" · 断点");
        }
        if (!diagnostics.isEmpty()) {
            text.append(" · ").append(diagnostics.size()).append(" 个语法错误");
        }
        caretStatus.setText(text.toString());
        caretStatus.setForeground(diagnostics.isEmpty()
                ? Theme.FAINT : Theme.DIAGNOSTIC_ERROR);
    }

    private void refreshDebugHighlights() {
        removeDebugHighlights();
        if (area.getDocument().getLength() == 0) {
            return;
        }
        Highlighter highlighter = area.getHighlighter();
        for (Integer line : breakpointLines) {
            if (executionLine != null && line.equals(executionLine)) {
                continue;
            }
            addLineHighlight(highlighter, line, BREAKPOINT_PAINTER);
        }
        if (executionLine != null) {
            addLineHighlight(highlighter, executionLine,
                    breakpointLines.contains(executionLine)
                            ? BREAKPOINT_EXECUTION_PAINTER : EXECUTION_PAINTER);
        }
    }

    private void addLineHighlight(Highlighter highlighter, int line, Highlighter.HighlightPainter painter) {
        if (line < 1) {
            return;
        }
        int start = lineStartOffset(line);
        int end = lineEndOffset(line);
        if (start <= end && end <= area.getDocument().getLength() && start < end) {
            try {
                Object tag = highlighter.addHighlight(start, end, painter);
                debugHighlightTags.add(tag);
            } catch (javax.swing.text.BadLocationException ignored) {
            }
        }
    }

    private void removeDebugHighlights() {
        Highlighter highlighter = area.getHighlighter();
        for (Object tag : debugHighlightTags) {
            try {
                highlighter.removeHighlight(tag);
            } catch (RuntimeException ignored) {
            }
        }
        debugHighlightTags.clear();
    }

    private static final Highlighter.HighlightPainter BREAKPOINT_PAINTER = linePainter(
            Theme.alpha(Theme.RED, 34), Theme.alpha(Theme.RED, 175));
    private static final Highlighter.HighlightPainter EXECUTION_PAINTER = linePainter(
            Theme.alpha(Theme.ACCENT, 48), Theme.alpha(Theme.ACCENT, 210));
    // 当前执行行同时也是断点时，保留红色断点条，避免用户误以为断点消失了。
    private static final Highlighter.HighlightPainter BREAKPOINT_EXECUTION_PAINTER = linePainter(
            Theme.alpha(Theme.ACCENT, 48), Theme.alpha(Theme.RED, 210));
    private static final Highlighter.HighlightPainter OCCURRENCE_PAINTER =
            (g, p0, p1, bounds, component) -> {
                Rectangle2D start;
                Rectangle2D end;
                try {
                    start = component.modelToView2D(p0);
                    // p1 是半开区间的结束位置，正好是最后一个字符右侧的光标位；
                    // 用 p1-1 的 x 会少算最后一个字符的宽度。
                    end = component.modelToView2D(p1);
                } catch (Exception e) {
                    return;
                }
                if (start == null || end == null) {
                    return;
                }
                double x = start.getX();
                double y = start.getY();
                double width = Math.max(1, end.getX() - x);
                double height = start.getHeight();
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setColor(Theme.alpha(Theme.SYNTAX_KEYWORD, 40));
                g2.fill(new Rectangle2D.Double(x, y, width, height));
                g2.setColor(Theme.alpha(Theme.SYNTAX_KEYWORD, 110));
                g2.draw(new Rectangle2D.Double(x, y, width - 1, height - 1));
                g2.dispose();
            };
    /** 缩进参考线：平时几乎看不见的灰线，光标所在的那一层亮一档。 */
    private static final Color BRACE_GUIDE = new Color(0x2A3042);
    private static final Color BRACE_GUIDE_ACTIVE = new Color(0x3E475E);

    private static final Highlighter.HighlightPainter DIAGNOSTIC_PAINTER =
            (g, p0, p1, bounds, component) -> {
                Rectangle2D start;
                Rectangle2D end;
                try {
                    start = component.modelToView2D(p0);
                    end = component.modelToView2D(p1);
                } catch (Exception e) {
                    return;
                }
                if (start == null || end == null) {
                    return;
                }
                int x1 = (int) Math.round(start.getX());
                int x2 = (int) Math.round(end.getX());
                // 单个标点（例如缺失分号指向的 `;`）也要有一段足够明显的波浪。
                int minimumWidth = 16;
                if (x2 - x1 < minimumWidth) {
                    x2 = x1 + minimumWidth;
                }
                int baseline = (int) Math.round(start.getMaxY()) - 2;
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING,
                        RenderingHints.VALUE_ANTIALIAS_ON);
                g2.setColor(Theme.DIAGNOSTIC_ERROR);
                g2.setStroke(new BasicStroke(1.5f, BasicStroke.CAP_ROUND,
                        BasicStroke.JOIN_ROUND));
                Path2D wave = new Path2D.Double();
                boolean up = false;
                for (int x = x1; x <= x2; x += 4) {
                    double y = up ? baseline - 2.0 : baseline;
                    if (x == x1) {
                        wave.moveTo(x, y);
                    } else {
                        wave.lineTo(x, y);
                    }
                    up = !up;
                }
                g2.draw(wave);
                g2.dispose();
            };

    /**
     * 括号竖虚线的绘制层：整篇只挂一个高亮 tag，进入绘制时才按可视行范围筛选括号。
     * 线沿右括号所在的缩进列走，避免落在代码正文里被文字遮住。
     */
    private final Highlighter.HighlightPainter braceGuideLayer =
            (g, p0, p1, bounds, component) -> {
                if (braceGuides.isEmpty()) {
                    return;
                }
                Rectangle clip = g.getClipBounds();
                int firstLine = 0;
                int lastLine = Integer.MAX_VALUE;
                if (clip != null) {
                    FontMetrics fm = component.getFontMetrics(component.getFont());
                    int lineHeight = lineHeight(fm);
                    firstLine = Math.floorDiv(clip.y - TEXT_INSETS.top, lineHeight) - 1;
                    lastLine = Math.floorDiv(clip.y + clip.height - TEXT_INSETS.top,
                            lineHeight) + 1;
                }
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setStroke(new BasicStroke(1f));
                int caret = component.getCaretPosition();
                BraceGuide current = null;
                for (BraceGuide guide : braceGuides) {
                    if (caret >= guide.openOffset && caret <= guide.closeOffset
                            && (current == null || guide.closeOffset - guide.openOffset
                            < current.closeOffset - current.openOffset)) {
                        current = guide;
                    }
                }
                for (BraceGuide guide : braceGuides) {
                    if (guide.closeLine < firstLine || guide.openLine > lastLine) {
                        continue;
                    }
                    Rectangle2D open;
                    Rectangle2D close;
                    try {
                        open = component.modelToView2D(guide.openOffset);
                        close = component.modelToView2D(guide.closeOffset);
                    } catch (Exception e) {
                        continue;
                    }
                    if (open == null || close == null) {
                        continue;
                    }
                    int x = (int) Math.round(close.getCenterX());
                    int y1 = (int) Math.round(open.getMaxY()) - 1;
                    int y2 = (int) Math.round(close.getMinY()) + 2;
                    if (y2 - y1 < 4) {
                        continue;
                    }
                    g2.setColor(guide.equals(current) ? BRACE_GUIDE_ACTIVE : BRACE_GUIDE);
                    g2.drawLine(x, y1, x, y2);
                }
                g2.dispose();
            };

    /** 一个跨行的大括号对，带上行号，绘制时可以快速跳过屏幕外的部分。 */
    private record BraceGuide(int openOffset, int closeOffset, int openLine,
                              int closeLine, int depth) {
    }

    private static Highlighter.HighlightPainter linePainter(Color fill, Color bar) {
        return (g, p0, p1, bounds, component) -> {
            Rectangle2D rect;
            try {
                rect = component.modelToView2D(p0);
            } catch (Exception e) {
                return;
            }
            if (rect == null) {
                return;
            }
            Graphics2D g2 = (Graphics2D) g.create();
            int y = (int) Math.floor(rect.getY());
            int height = Math.max(1, (int) Math.ceil(rect.getHeight()));
            g2.setColor(fill);
            g2.fillRect(0, y, component.getWidth(), height);
            g2.setColor(bar);
            g2.fillRect(0, y, 3, height);
            g2.dispose();
        };
    }

    void addDocumentListener(DocumentListener listener) {
        area.getDocument().addDocumentListener(listener);
    }

    void requestFocusInEditor() {
        area.requestFocusInWindow();
    }

    void setCaretOffset(int offset) {
        int length = area.getDocument().getLength();
        area.setCaretPosition(Math.max(0, Math.min(offset, length)));
        if (offset > 0) {
            scrollToLine(getCaretLine());
        }
    }

    private static int lineCount(JTextPane pane) {
        return Math.max(1, pane.getDocument().getDefaultRootElement().getElementCount());
    }

    private static boolean isTextEdit(UndoableEdit edit) {
        if (edit instanceof AbstractDocument.DefaultDocumentEvent event) {
            DocumentEvent.EventType type = event.getType();
            return type == DocumentEvent.EventType.INSERT
                    || type == DocumentEvent.EventType.REMOVE;
        }
        return true;
    }

    private static String escapeHtml(String text) {
        if (text == null) {
            return "";
        }
        return text.replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;")
                .replace("\"", "&quot;");
    }

    private void recordHistoryEdit() {
        String after = getText();
        if (!after.equals(historyText)) {
            addHistoryEdit(TextEdit.between(historyText, after));
        }
    }

    private void addHistoryEdit(TextEdit edit) {
        undoEdits.add(edit);
        if (undoEdits.size() > 300) {
            undoEdits.remove(0);
        }
        redoEdits.clear();
        historyText = getText();
    }

    private void applyHistoryEdit(TextEdit edit, boolean undo) {
        applyingHistory = true;
        try {
            edit.apply(area.getStyledDocument(), undo);
            historyText = getText();
        } catch (BadLocationException error) {
            throw new IllegalStateException("Invalid text history position", error);
        } finally {
            applyingHistory = false;
        }
    }

    private void installUndo() {
        area.getDocument().addUndoableEditListener(undoBridge);

        InputMapBinder.bind(area, KeyStroke.getKeyStroke(KeyEvent.VK_Z, InputEvent.CTRL_DOWN_MASK),
                "editor-undo", new AbstractAction() {
                    @Override
                    public void actionPerformed(ActionEvent e) {
                        undoOnce();
                    }
                });
        InputMapBinder.bind(area, KeyStroke.getKeyStroke(KeyEvent.VK_Y, InputEvent.CTRL_DOWN_MASK),
                "editor-redo", new AbstractAction() {
                    @Override
                    public void actionPerformed(ActionEvent e) {
                        redo();
                    }
                });
        InputMapBinder.bind(area, KeyStroke.getKeyStroke(KeyEvent.VK_Z,
                        InputEvent.CTRL_DOWN_MASK | InputEvent.SHIFT_DOWN_MASK),
                "editor-redo-alt", new AbstractAction() {
                    @Override
                    public void actionPerformed(ActionEvent e) {
                        redo();
                    }
                });
    }

    private void undoOnce() {
        if (!area.isEditable() || undoEdits.isEmpty()) {
            return;
        }
        int index = undoEdits.size() - 1;
        TextEdit edit = undoEdits.get(index);
        runHistoryAction(() -> {
            applyHistoryEdit(edit, true);
            undoEdits.remove(index);
            redoEdits.add(edit);
        });
    }

    private void redo() {
        if (!area.isEditable() || redoEdits.isEmpty()) {
            return;
        }
        int index = redoEdits.size() - 1;
        TextEdit edit = redoEdits.get(index);
        runHistoryAction(() -> {
            applyHistoryEdit(edit, false);
            redoEdits.remove(index);
            undoEdits.add(edit);
        });
    }

    /**
     * 撤销/重做期间临时从组件移除 Caret。
     *
     * DefaultCaret 在 remove 事件里会触发 StyledEditorKit 的 AttributeTracker，
     * 而 JDK 在元素结构更新期间可能取到 null 段落并抛 NPE，导致撤销执行到一半
     * 就中断，文档和视图从此不一致（表现为卡死、行尾残影、颜色错乱）。
     * 不能只调用 deinstall：Swing 重绘仍可能访问这个 Caret，并因其 component
     * 已清空而抛 NPE。setCaret(null) 会同时把组件持有的引用移除。
     */
    private void runHistoryAction(Runnable action) {
        String before = getText();
        int position = area.getCaretPosition();
        boolean previousSuppress = suppressAutoPair;
        suppressAutoPair = true;
        Caret caret = area.getCaret();
        if (caret != null) {
            area.setCaret(null);
        }
        try {
            action.run();
            String after = getText();
            if (!after.equals(before)) {
                position = caretAfterChange(before, after);
            }
        } finally {
            if (caret != null) {
                area.setCaret(caret);
            }
            suppressAutoPair = previousSuppress;
            int length = area.getDocument().getLength();
            try {
                area.setCaretPosition(Math.max(0, Math.min(position, length)));
            } catch (RuntimeException ignored) {
                // 视图尚未完成布局时，Swing 可能暂时拒绝设置光标。
            }
            area.revalidate();
            area.repaint();
        }
    }

    /** 用撤销前后文本的公共前后缀，算出这次撤销应该把光标放在哪里。 */
    private static int caretAfterChange(String before, String after) {
        int max = Math.min(before.length(), after.length());
        int prefix = 0;
        while (prefix < max && before.charAt(prefix) == after.charAt(prefix)) {
            prefix++;
        }
        int suffix = 0;
        while (suffix < max - prefix
                && before.charAt(before.length() - 1 - suffix)
                == after.charAt(after.length() - 1 - suffix)) {
            suffix++;
        }
        return prefix + (after.length() - prefix - suffix);
    }

    /**
     * 自己应用文本差异，避免 DefaultDocumentEvent.undo() 在语法着色修改过
     * DefaultStyledDocument 后使用过期元素状态，损坏光标和 GlyphView。
     */
    private record TextEdit(int offset, String removed, String inserted) {
        static TextEdit between(String before, String after) {
            int max = Math.min(before.length(), after.length());
            int prefix = 0;
            while (prefix < max && before.charAt(prefix) == after.charAt(prefix)) {
                prefix++;
            }
            int suffix = 0;
            while (suffix < max - prefix
                    && before.charAt(before.length() - 1 - suffix)
                    == after.charAt(after.length() - 1 - suffix)) {
                suffix++;
            }
            return new TextEdit(prefix,
                    before.substring(prefix, before.length() - suffix),
                    after.substring(prefix, after.length() - suffix));
        }

        void apply(StyledDocument document, boolean undo) throws BadLocationException {
            String oldText = undo ? inserted : removed;
            if (!oldText.isEmpty()) {
                document.remove(offset, oldText.length());
            }
            String newText = undo ? removed : inserted;
            if (!newText.isEmpty()) {
                document.insertString(offset, newText, null);
            }
        }
    }

    /**
     * 方向键等移动由 Swing 的 NextVisualPositionAction 处理，撤销后视图偶尔
     * 和文档不同步会抛 ArrayIndexOutOfBoundsException。这里包一层：出错时按
     * 一个安全位置落光标，而不是让整个键盘/编辑器失去响应。
     */
    void installSafeCaretKeys() {
        bindSafeCaretKey(KeyEvent.VK_RIGHT, 0, "caret-forward", 1);
        bindSafeCaretKey(KeyEvent.VK_RIGHT, InputEvent.SHIFT_DOWN_MASK,
                "selection-forward", 1);
        bindSafeCaretKey(KeyEvent.VK_LEFT, 0, "caret-backward", -1);
        bindSafeCaretKey(KeyEvent.VK_LEFT, InputEvent.SHIFT_DOWN_MASK,
                "selection-backward", -1);
        bindSafeCaretKey(KeyEvent.VK_UP, 0, "caret-up", 0);
        bindSafeCaretKey(KeyEvent.VK_UP, InputEvent.SHIFT_DOWN_MASK, "selection-up", 0);
        bindSafeCaretKey(KeyEvent.VK_DOWN, 0, "caret-down", 0);
        bindSafeCaretKey(KeyEvent.VK_DOWN, InputEvent.SHIFT_DOWN_MASK,
                "selection-down", 0);
    }

    private void bindSafeCaretKey(int keyCode, int modifiers, String actionName,
                                  int fallbackDelta) {
        javax.swing.Action original = area.getActionMap().get(actionName);
        if (original == null) {
            scheduleCaretKeysRetry();
            return;
        }
        KeyStroke stroke = KeyStroke.getKeyStroke(keyCode, modifiers);
        String safeName = "safe-" + actionName;
        if (area.getActionMap().get(safeName) != null) {
            area.getInputMap().put(stroke, safeName);
            return;
        }
        area.getInputMap().put(stroke, safeName);
        area.getActionMap().put(safeName, new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent e) {
                try {
                    original.actionPerformed(new ActionEvent(area,
                            ActionEvent.ACTION_PERFORMED, actionName));
                } catch (RuntimeException error) {
                    int position = area.getCaretPosition();
                    int length = area.getDocument().getLength();
                    area.setCaretPosition(Math.max(0,
                            Math.min(length, position + fallbackDelta)));
                } finally {
                    // 某些缩放/渲染环境下旧光标位置可能留下残影，整块重绘一次。
                    area.repaint();
                }
            }
        });
    }

    private void scheduleCaretKeysRetry() {
        if (caretKeysRetryScheduled) {
            return;
        }
        caretKeysRetryScheduled = true;
        SwingUtilities.invokeLater(() -> {
            caretKeysRetryScheduled = false;
            installSafeCaretKeys();
        });
    }
    private void installEditingKeys() {
        InputMapBinder.bind(area, KeyStroke.getKeyStroke(KeyEvent.VK_A, InputEvent.CTRL_DOWN_MASK),
                "editor-select-all", new AbstractAction() {
                    @Override
                    public void actionPerformed(ActionEvent e) {
                        area.selectAll();
                    }
                });
        InputMapBinder.bind(area, KeyStroke.getKeyStroke(KeyEvent.VK_C, InputEvent.CTRL_DOWN_MASK),
                "editor-copy", new AbstractAction() {
                    @Override
                    public void actionPerformed(ActionEvent e) {
                        copySelection();
                    }
                });
        InputMapBinder.bind(area, KeyStroke.getKeyStroke(KeyEvent.VK_INSERT,
                        InputEvent.CTRL_DOWN_MASK), "editor-copy-alt", new AbstractAction() {
                    @Override
                    public void actionPerformed(ActionEvent e) {
                        copySelection();
                    }
                });
        InputMapBinder.bind(area, KeyStroke.getKeyStroke(KeyEvent.VK_X, InputEvent.CTRL_DOWN_MASK),
                "editor-cut", new AbstractAction() {
                    @Override
                    public void actionPerformed(ActionEvent e) {
                        if (!area.isEditable()) {
                            return;
                        }
                        if (copySelection()) {
                            area.replaceSelection("");
                        }
                    }
                });
        InputMapBinder.bind(area, KeyStroke.getKeyStroke(KeyEvent.VK_V, InputEvent.CTRL_DOWN_MASK),
                "editor-paste", new AbstractAction() {
                    @Override
                    public void actionPerformed(ActionEvent e) {
                        pasteClipboard();
                    }
                });
        InputMapBinder.bind(area, KeyStroke.getKeyStroke(KeyEvent.VK_INSERT,
                        InputEvent.SHIFT_DOWN_MASK), "editor-paste-alt", new AbstractAction() {
                    @Override
                    public void actionPerformed(ActionEvent e) {
                        pasteClipboard();
                    }
                });
        InputMapBinder.bind(area, KeyStroke.getKeyStroke(KeyEvent.VK_TAB, 0),
                "editor-tab", new AbstractAction() {
                    @Override
                    public void actionPerformed(ActionEvent e) {
                        if (!area.isEditable()) {
                            area.transferFocus();
                            return;
                        }
                        area.replaceSelection("    ");
                    }
                });
        InputMapBinder.bind(area, KeyStroke.getKeyStroke(KeyEvent.VK_TAB, InputEvent.SHIFT_DOWN_MASK),
                "editor-shift-tab", new AbstractAction() {
                    @Override
                    public void actionPerformed(ActionEvent e) {
                        if (!area.isEditable()) {
                            return;
                        }
                        int caret = area.getCaretPosition();
                        String text = getText();
                        int lineStart = text.lastIndexOf('\n', Math.max(0, caret - 1)) + 1;
                        int remove = 0;
                        while (caret - remove - 1 >= lineStart && remove < 4
                                && text.charAt(caret - remove - 1) == ' ') {
                            remove++;
                        }
                        if (remove > 0) {
                            area.select(caret - remove, caret);
                            area.replaceSelection("");
                        }
                    }
                });
        InputMapBinder.bind(area, KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0),
                "editor-enter", new AbstractAction() {
                    @Override
                    public void actionPerformed(ActionEvent e) {
                        if (!area.isEditable()) {
                            return;
                        }
                        String text = getText();
                        int caret = area.getCaretPosition();
                        int lineStart = text.lastIndexOf('\n', Math.max(0, caret - 1)) + 1;
                        int indentEnd = lineStart;
                        while (indentEnd < caret && indentEnd < text.length()
                                && (text.charAt(indentEnd) == ' ' || text.charAt(indentEnd) == '\t')) {
                            indentEnd++;
                        }
                        String baseIndent = text.substring(lineStart, indentEnd);
                        String beforeCaret = text.substring(lineStart, caret).stripTrailing();
                        boolean selectionEmpty =
                                area.getSelectionStart() == area.getSelectionEnd();
                        // 光标正好在成对的 {|} 中间时，把右括号移到下一行并对齐到 { 的缩进，
                        // 光标留在新行并多缩进一级。否则右括号会紧跟在缩进后的光标后面。
                        if (selectionEmpty && caret < text.length()
                                && text.charAt(caret) == '}'
                                && beforeCaret.endsWith("{")) {
                            String innerIndent = baseIndent + "    ";
                            int start = caret;
                            area.replaceSelection("\n" + innerIndent + "\n" + baseIndent);
                            area.setCaretPosition(start + 1 + innerIndent.length());
                            return;
                        }
                        String indent = beforeCaret.endsWith("{")
                                ? baseIndent + "    " : baseIndent;
                        area.replaceSelection("\n" + indent);
                    }
                });
    }

    private boolean copySelection() {
        String text = area.getSelectedText();
        if (text == null || text.isEmpty()) {
            return false;
        }
        try {
            Toolkit.getDefaultToolkit().getSystemClipboard()
                    .setContents(new StringSelection(text), null);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    private void pasteClipboard() {
        if (!area.isEditable()) {
            return;
        }
        try {
            Clipboard clipboard = Toolkit.getDefaultToolkit().getSystemClipboard();
            if (!clipboard.isDataFlavorAvailable(DataFlavor.stringFlavor)) {
                return;
            }
            Object data = clipboard.getData(DataFlavor.stringFlavor);
            if (data instanceof String text && !text.isEmpty()) {
                boolean previousSuppress = suppressAutoPair;
                suppressAutoPair = true;
                try {
                    area.replaceSelection(normalizeLineEndings(text));
                } finally {
                    suppressAutoPair = previousSuppress;
                }
            }
        } catch (Exception ignored) {
        }
    }

    /** 支持占位文字和中文回退的 JTextPane。 */
    private final class EditorPane extends JTextPane {
        /**
         * 代码不做自动换行：长行横向滚动。
         * 换行会把续行顶到行首、丢掉缩进，看注释时很容易误读成新语句。
         */
        @Override
        public boolean getScrollableTracksViewportWidth() {
            return false;
        }

        @Override
        public String getToolTipText(MouseEvent event) {
            int offset = viewToModel2D(event.getPoint());
            CppDiagnostic diagnostic = offset < 0 ? null : diagnosticAt(offset);
            if (diagnostic != null) {
                return "<html><b style='color:#F07178'>语法错误</b><br>"
                        + escapeHtml(diagnostic.message())
                        + "<br><span style='color:#8D96A6'>main.cpp:"
                        + diagnostic.line() + ":" + diagnostic.column()
                        + "</span></html>";
            }
            return super.getToolTipText(event);
        }

        @Override
        protected void paintComponent(Graphics g) {
            super.paintComponent(g);
            if (showLineNumbers) {
                paintLineNumbers(g);
            }
        }

        /**
         * 行号直接画在文本组件内部：和文本同一次绘制，行号与代码天然对齐，
         * 滚动、窗口缩放时也不会出现独立行号组件的跨控件残影。
         */
        private void paintLineNumbers(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING,
                    RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            g2.setFont(getFont());

            // 横向滚动时行号固定在视口左侧；没滚动时就是文本组件的左边缘。
            javax.swing.JViewport viewport =
                    (javax.swing.JViewport) SwingUtilities.getAncestorOfClass(
                            javax.swing.JViewport.class, this);
            int left = viewport == null ? 0 : viewport.getViewPosition().x;
            int width = gutterWidth;
            int height = getHeight();
            g2.setColor(Theme.GUTTER_BG);
            g2.fillRect(left, 0, width, height);

            FontMetrics fm = g2.getFontMetrics();
            int ascent = fm.getAscent();
            int lines = lineCount(this);

            Rectangle clip = g2.getClipBounds();
            if (clip == null) {
                clip = new Rectangle(0, 0, getWidth(), height);
            }
            Element root = getDocument().getDefaultRootElement();

            // 行高不自己算：直接问文本视图。自己算的整数行高和实际浮点行高
            // 每行差不到 1px，几十行后就错开一整行。
            int anchorIndex = Math.max(0, Math.min(lines - 1, clip.y / Math.max(1, lineHeight(fm)) - 1));
            int anchorTop = -1;
            int lineBox = -1;
            for (int i = anchorIndex; i < lines && anchorTop < 0; i++) {
                try {
                    Rectangle2D rect = modelToView2D(root.getElement(i).getStartOffset());
                    if (rect != null) {
                        anchorIndex = i;
                        anchorTop = (int) Math.round(rect.getY());
                        lineBox = (int) Math.round(rect.getHeight());
                    }
                } catch (BadLocationException ignored) {
                }
            }
            if (anchorTop < 0 || lineBox <= 0) {
                g2.dispose();
                return;
            }

            int first = Math.max(0, anchorIndex - (anchorTop - clip.y + lineBox) / lineBox - 1);
            int last = Math.min(lines - 1,
                    anchorIndex + (clip.y + clip.height) / lineBox + 2);

            g2.setColor(Theme.FAINT);
            for (int i = first; i <= last; i++) {
                String number = Integer.toString(i + 1);
                int numberX = left + width - GUTTER_PAD_RIGHT - fm.stringWidth(number);
                int top = anchorTop + (i - anchorIndex) * lineBox;
                // 行距加在行下方，文字仍然贴着行盒顶部排，基线 = 行顶 + 上伸部。
                int baseline = top + ascent;
                g2.drawString(number, numberX, baseline);
            }

            g2.dispose();
        }
    }

    /**
     * 只处理“用户输入了一个字符”的情况；粘贴、撤销/重做、程序 setText 都会被 suppress 标记拦下。
     * 实际键入经过 JTextPane 的 replaceSelection，最终可能落到 replace 或 insertString，两个都处理。
     */
    private final class AutoPairFilter extends DocumentFilter {
        private final DocumentFilter previous;

        AutoPairFilter(DocumentFilter previous) {
            this.previous = previous;
        }

        @Override
        public void insertString(FilterBypass fb, int offset, String text, AttributeSet attrs)
                throws BadLocationException {
            text = normalizeLineEndings(text);
            if (tryAutoPair(fb, offset, text, attrs)) {
                return;
            }
            if (previous != null) {
                previous.insertString(fb, offset, text, attrs);
            } else {
                super.insertString(fb, offset, text, attrs);
            }
        }

        @Override
        public void replace(FilterBypass fb, int offset, int length, String text,
                            AttributeSet attrs) throws BadLocationException {
            text = normalizeLineEndings(text);
            if (length == 0 && tryAutoPair(fb, offset, text, attrs)) {
                return;
            }
            if (previous != null) {
                previous.replace(fb, offset, length, text, attrs);
            } else {
                super.replace(fb, offset, length, text, attrs);
            }
        }

        @Override
        public void remove(FilterBypass fb, int offset, int length) throws BadLocationException {
            if (previous != null) {
                previous.remove(fb, offset, length);
            } else {
                super.remove(fb, offset, length);
            }
        }
    }

    private boolean tryAutoPair(DocumentFilter.FilterBypass fb, int offset, String text,
                                AttributeSet attrs) throws BadLocationException {
        if (!autoPairsEnabled || suppressAutoPair || !area.isEditable()
                || text == null || text.length() != 1) {
            return false;
        }
        Document document = fb.getDocument();
        if (offset < 0 || offset > document.getLength()) {
            return false;
        }
        char typed = text.charAt(0);
        boolean quote = typed == '\'' || typed == '"';
        if (quote) {
            char previous = offset > 0 ? document.getText(offset - 1, 1).charAt(0) : 0;
            boolean escaped = previous == '\\';
            boolean nextSame = offset < document.getLength()
                    && document.getText(offset, 1).charAt(0) == typed;
            if (!escaped && nextSame) {
                // 已经是自动补出的右引号，再按同一引号就越过。
                moveCaret(offset + 1);
                return true;
            }
            if (escaped) {
                return false;
            }
            if (typed == '\'' && Character.isDigit(previous)) {
                // C++14 数字分隔符：1'000'000 不应该被补成 1''。
                return false;
            }
            String prefix;
            try {
                prefix = document.getText(0, offset);
            } catch (BadLocationException e) {
                return false;
            }
            if (isInsideLiteralOrComment(prefix)) {
                // 注释里的 don't、字符串里的 it's 不应该再长出一个引号。
                return false;
            }
            fb.insertString(offset, typed == '\'' ? "''" : "\"\"", attrs);
            moveCaret(offset + 1);
            return true;
        }

        boolean bracket = typed == '(' || typed == '[' || typed == '{'
                || typed == ')' || typed == ']' || typed == '}' || typed == '<'
                || typed == '>';
        boolean inLiteralOrComment = false;
        if (bracket) {
            try {
                inLiteralOrComment = isInsideLiteralOrComment(document.getText(0, offset));
            } catch (BadLocationException e) {
                return false;
            }
        }

        String closing = switch (typed) {
            case '(' -> ")";
            case '[' -> "]";
            case '{' -> "}";
            case '<' -> ">";
            default -> null;
        };
        if (closing != null) {
            if (inLiteralOrComment) {
                // 字符串/字符字面量或注释里的左括号只插入自己，例如 '('。
                return false;
            }
            // 尖括号和比较运算符共用 <，只在看起来像模板/头文件时补全。
            if (typed == '<' && !shouldAutoPairAngle(document, offset)) {
                return false;
            }
            fb.insertString(offset, text + closing, attrs);
            moveCaret(offset + 1);
            return true;
        }
        if ((typed == ')' || typed == ']' || typed == '}' || typed == '>')
                && offset < document.getLength()
                && document.getText(offset, 1).charAt(0) == typed) {
            if (inLiteralOrComment) {
                return false;
            }
            // 光标正好在自动补出的右半边前，直接越过，而不是再插入一个右括号。
            moveCaret(offset + 1);
            return true;
        }
        return false;
    }

    /**
     * 只在像模板/头文件的地方自动补尖括号：
     * vector<、pair<、#include < 等；a<b、sum<10、cout << 等比较/移位不补。
     */
    private static boolean shouldAutoPairAngle(Document document, int offset)
            throws BadLocationException {
        int length = document.getLength();
        if (offset < length) {
            char next = document.getText(offset, 1).charAt(0);
            // 后面已经跟着类型名/数字/运算符时，多半是在改已有代码或比较。
            // 允许后面是 '>'：嵌套模板 vector<vector<|>> 的内层 < 前面正好是外层补出的 >。
            if (Character.isLetterOrDigit(next) || next == '_'
                    || next == '<' || next == '=') {
                return false;
            }
        }
        if (offset == 0) {
            return false;
        }
        String prefix = document.getText(0, offset);
        int lineStart = prefix.lastIndexOf('\n') + 1;
        String linePrefix = prefix.substring(lineStart);
        if (linePrefix.matches("\\s*#\\s*include\\s*")) {
            return true;
        }
        char previous = document.getText(offset - 1, 1).charAt(0);
        if (!Character.isLetter(previous) && previous != '_') {
            return false;
        }
        int start = offset - 1;
        while (start > 0) {
            char c = document.getText(start - 1, 1).charAt(0);
            if (Character.isLetterOrDigit(c) || c == '_') {
                start--;
            } else {
                break;
            }
        }
        String word = document.getText(start, offset - start);
        if (word.isEmpty() || Character.isDigit(word.charAt(0))) {
            return false;
        }
        // STL 常见模板名；自定义类型按首字母大写识别（Node<T>、SegmentTree<T>）。
        return Character.isUpperCase(word.charAt(0)) || ANGLE_TEMPLATE_NAMES.contains(word);
    }

    /** 前缀是否停在一个字符串、字符字面量或注释内部。用来避免引号被错误补全。 */
    private static boolean isInsideLiteralOrComment(String text) {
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
            i++;
        }
        return lineComment || blockComment || quote != 0;
    }

    private void moveCaret(int offset) {
        SwingUtilities.invokeLater(() -> {
            if (offset >= 0 && offset <= area.getDocument().getLength()) {
                area.setCaretPosition(offset);
            }
        });
    }

    /** 小工具：把 KeyStroke 同时绑定到输入映射和动作映射。 */
    private static final class InputMapBinder {
        private InputMapBinder() {
        }

        static void bind(JComponent component, KeyStroke stroke, String name,
                         AbstractAction action) {
            component.getInputMap().put(stroke, name);
            component.getActionMap().put(name, action);
        }
    }
}
