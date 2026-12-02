import javax.swing.JTextPane;
import javax.swing.JViewport;
import javax.swing.SwingUtilities;
import javax.swing.border.EmptyBorder;
import javax.swing.text.BadLocationException;
import javax.swing.text.SimpleAttributeSet;
import javax.swing.text.StyleConstants;
import javax.swing.text.StyledDocument;
import java.awt.Color;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Insets;
import java.awt.RenderingHints;

/** 只读的富文本输出区，用来给调试日志和程序输出上色。 */
final class RichView extends JTextPane {
    // 长时间刷题时日志和输出会一直长；到上限后从头部丢掉旧内容，避免内存和重绘越来越慢。
    private static final int MAX_CHARS = 600_000;
    private static final int TRIM_TO_CHARS = 400_000;
    private static final int BOTTOM_TOLERANCE = 4;

    private final StyledDocument doc;
    private String emptyHint;

    RichView() {
        setEditable(false);
        setOpaque(true);
        setBackground(Theme.EDITOR_BG);
        setForeground(Theme.TEXT_SOFT);
        setFont(Theme.mono(Font.PLAIN, 13));
        setCaretColor(Theme.TEXT);
        setSelectionColor(Theme.SELECTION);
        setSelectedTextColor(Theme.TEXT);
        setBorder(new EmptyBorder(9, 11, 9, 11));
        setFocusable(true);
        doc = getStyledDocument();
    }

    void clearText() {
        try {
            doc.remove(0, doc.getLength());
        } catch (BadLocationException ignored) {
        }
    }

    void appendNormal(String text) {
        append(text, Theme.TEXT_SOFT, Theme.mono(Font.PLAIN, 13), false);
    }

    void appendCode(String text) {
        append(text, Theme.TEXT_SOFT, Theme.mono(Font.PLAIN, 13), false);
    }

    void appendMuted(String text) {
        append(text, Theme.MUTED, Theme.ui(Font.PLAIN, 12), false);
    }

    void appendMeta(String text) {
        append(text, Theme.FAINT, Theme.mono(Font.PLAIN, 11), false);
    }

    void appendHeading(String text) {
        append(text, Theme.ACCENT_TEXT, Theme.ui(Font.BOLD, 12), false);
    }

    void appendSuccess(String text) {
        append(text, Theme.GREEN, Theme.mono(Font.PLAIN, 13), false);
    }

    void appendError(String text) {
        append(text, Theme.RED, Theme.mono(Font.PLAIN, 13), false);
    }

    void appendWarn(String text) {
        append(text, Theme.AMBER, Theme.mono(Font.PLAIN, 13), false);
    }

    void appendSeparator() {
        append("\n", Theme.MUTED, Theme.mono(Font.PLAIN, 12), false);
    }

    private void append(String text, Color color, Font font, boolean bold) {
        if (text == null || text.isEmpty()) {
            return;
        }
        SimpleAttributeSet attrs = new SimpleAttributeSet();
        StyleConstants.setForeground(attrs, color);
        StyleConstants.setFontFamily(attrs, font.getFamily());
        StyleConstants.setFontSize(attrs, font.getSize());
        StyleConstants.setBold(attrs, bold);
        // 只有本来就停在底部时才自动跟随；用户往上翻看旧日志时不要被拽回来。
        boolean follow = isViewportAtBottom();
        try {
            if (doc.getLength() > MAX_CHARS) {
                doc.remove(0, doc.getLength() - TRIM_TO_CHARS);
            }
            doc.insertString(doc.getLength(), text, attrs);
            if (follow) {
                setCaretPosition(doc.getLength());
            }
        } catch (BadLocationException ignored) {
        }
    }

    /** 空内容时显示的居中提示语；有内容就不画。 */
    void setEmptyHint(String hint) {
        emptyHint = hint;
        revalidate();
        repaint();
    }

    @Override
    public boolean getScrollableTracksViewportHeight() {
        // 空的时候撑满视口，提示语才能真的居中；有内容后回到正常高度。
        return doc.getLength() == 0 || super.getScrollableTracksViewportHeight();
    }

    @Override
    protected void paintChildren(Graphics g) {
        super.paintChildren(g);
        if (emptyHint == null || doc.getLength() != 0) {
            return;
        }
        Graphics2D g2 = (Graphics2D) g.create();
        try {
            g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING,
                    RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            g2.setFont(Theme.ui(Font.PLAIN, 12));
            FontMetrics fm = g2.getFontMetrics();
            Insets insets = getInsets();
            int availableWidth = Math.max(0, getWidth() - insets.left - insets.right);
            int availableHeight = Math.max(0, getHeight() - insets.top - insets.bottom);
            int x = insets.left + Math.max(0, (availableWidth - fm.stringWidth(emptyHint)) / 2);
            int y = insets.top + Math.max(0, (availableHeight - fm.getHeight()) / 2) + fm.getAscent();
            g2.setColor(Theme.alpha(Theme.MUTED, 205));
            g2.drawString(emptyHint, x, y);
        } finally {
            g2.dispose();
        }
    }

    private boolean isViewportAtBottom() {
        JViewport viewport = (JViewport) SwingUtilities.getAncestorOfClass(
                JViewport.class, this);
        if (viewport == null) {
            return true;
        }
        int bottom = viewport.getViewPosition().y + viewport.getExtentSize().height;
        return bottom >= getHeight() - BOTTOM_TOLERANCE;
    }
}
