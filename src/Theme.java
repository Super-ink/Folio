import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JScrollBar;
import javax.swing.JScrollPane;
import javax.swing.UIManager;
import javax.swing.border.Border;
import javax.swing.border.EmptyBorder;
import javax.swing.plaf.basic.BasicScrollBarUI;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.util.HashMap;
import java.util.Map;

/** 深色主题的色板、字体和滚动条样式。 */
final class Theme {
    private Theme() {
    }

    static final Color BG = new Color(0x0E1014);
    static final Color CARD = new Color(0x171A20);
    static final Color CARD_HEADER = new Color(0x1B1F26);
    static final Color EDITOR_BG = new Color(0x12151A);
    static final Color GUTTER_BG = new Color(0x0F1216);
    static final Color BORDER = new Color(0x2A303A);
    static final Color BORDER_SOFT = new Color(0x222831);
    static final Color HOVER = new Color(0x232932);
    static final Color TEXT = new Color(0xE8EBF1);
    static final Color TEXT_SOFT = new Color(0xC9CFDA);
    static final Color MUTED = new Color(0x8D96A6);
    static final Color FAINT = new Color(0x606978);
    static final Color ACCENT = new Color(0x6E9BFF);
    static final Color ACCENT_HOVER = new Color(0x86ADFF);
    static final Color ACCENT_DARK = new Color(0x23304C);
    static final Color ACCENT_TEXT = new Color(0xAEC8FF);
    static final Color GREEN = new Color(0x71D79E);
    static final Color RED = new Color(0xF07F7F);
    static final Color AMBER = new Color(0xE8BE73);
    static final Color SELECTION = new Color(0x2E446C);
    static final Color DANGER = new Color(0xB84A4A);
    static final Color DANGER_HOVER = new Color(0xCF5B5B);

    // C++ 语法颜色：和深色底保持足够对比，同时不抢走断点/当前执行行的提示色。
    static final Color SYNTAX_KEYWORD = new Color(0xC792EA);
    static final Color SYNTAX_TYPE = new Color(0x82AAFF);
    static final Color SYNTAX_FUNCTION = new Color(0x56B6C2);
    static final Color SYNTAX_STRING = new Color(0x98C379);
    static final Color SYNTAX_COMMENT = new Color(0x6B7483);
    static final Color SYNTAX_NUMBER = new Color(0xD19A66);
    static final Color SYNTAX_PREPROCESSOR = new Color(0xE5C07B);
    static final Color DIAGNOSTIC_ERROR = new Color(0xF07178);

    private static final String UI_FAMILY = "Microsoft YaHei UI";
    private static final String MONO_FAMILY = "Consolas";
    // 表格/列表的渲染器每次绘制都会要字体；Font 不可变，按家族缓存一份就够。
    private static final Map<Integer, Font> UI_FONTS = new HashMap<>();
    private static final Map<Integer, Font> MONO_FONTS = new HashMap<>();

    static Font ui(int style, int size) {
        return cachedFont(UI_FONTS, UI_FAMILY, style, size);
    }

    static Font mono(int style, int size) {
        return cachedFont(MONO_FONTS, MONO_FAMILY, style, size);
    }

    private static Font cachedFont(Map<Integer, Font> cache, String family,
                                   int style, int size) {
        int key = (style << 10) | (size & 0x3FF);
        synchronized (cache) {
            return cache.computeIfAbsent(key, ignored -> new Font(family, style, size));
        }
    }

    static Border empty(int top, int left, int bottom, int right) {
        return new EmptyBorder(top, left, bottom, right);
    }

    static Color alpha(Color color, int alpha) {
        return new Color(color.getRed(), color.getGreen(), color.getBlue(),
                Math.max(0, Math.min(255, alpha)));
    }

    static Color blend(Color a, Color b, float ratio) {
        float r = Math.max(0f, Math.min(1f, ratio));
        return new Color(
                Math.round(a.getRed() * (1f - r) + b.getRed() * r),
                Math.round(a.getGreen() * (1f - r) + b.getGreen() * r),
                Math.round(a.getBlue() * (1f - r) + b.getBlue() * r));
    }

    /** 设置一些 Swing 默认外观，让工具提示和弹窗也接近深色主题。 */
    static void initDefaults() {
        UIManager.put("ToolTip.background", CARD_HEADER);
        UIManager.put("ToolTip.foreground", TEXT);
        UIManager.put("ToolTip.font", ui(Font.PLAIN, 12));
        UIManager.put("ToolTip.border", new EmptyBorder(5, 8, 5, 8));
        UIManager.put("OptionPane.messageFont", ui(Font.PLAIN, 13));
        UIManager.put("OptionPane.buttonFont", ui(Font.PLAIN, 12));
        UIManager.put("Label.font", ui(Font.PLAIN, 12));
        UIManager.put("Button.font", ui(Font.PLAIN, 12));
    }

    /** 为滚动面板换上细的深色滚动条。 */
    static void installScroll(JScrollPane scrollPane, Color trackColor) {
        scrollPane.getViewport().setBackground(trackColor);
        scrollPane.setBackground(trackColor);

        JScrollBar vertical = scrollPane.getVerticalScrollBar();
        vertical.setUI(new ThinScrollBarUI(trackColor));
        vertical.setPreferredSize(new Dimension(11, 0));
        vertical.setUnitIncrement(20);

        JScrollBar horizontal = scrollPane.getHorizontalScrollBar();
        horizontal.setUI(new ThinScrollBarUI(trackColor));
        horizontal.setPreferredSize(new Dimension(0, 11));
        horizontal.setUnitIncrement(24);
    }

    private static final class ThinScrollBarUI extends BasicScrollBarUI {
        private final Color trackColor;

        ThinScrollBarUI(Color trackColor) {
            this.trackColor = trackColor;
        }

        @Override
        protected JButton createDecreaseButton(int orientation) {
            return zeroButton();
        }

        @Override
        protected JButton createIncreaseButton(int orientation) {
            return zeroButton();
        }

        private JButton zeroButton() {
            JButton button = new JButton();
            Dimension zero = new Dimension(0, 0);
            button.setPreferredSize(zero);
            button.setMinimumSize(zero);
            button.setMaximumSize(zero);
            button.setBorder(new EmptyBorder(0, 0, 0, 0));
            return button;
        }

        @Override
        protected void paintTrack(Graphics g, JComponent c, Rectangle trackBounds) {
            g.setColor(trackColor);
            g.fillRect(trackBounds.x, trackBounds.y, trackBounds.width, trackBounds.height);
        }

        @Override
        protected void paintThumb(Graphics g, JComponent c, Rectangle thumbBounds) {
            if (thumbBounds.isEmpty() || !c.isEnabled()) {
                return;
            }
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            boolean active = isThumbRollover() || isDragging;
            g2.setColor(active ? new Color(0x53627B) : new Color(0x333C4A));
            int inset = 3;
            int width = Math.max(3, thumbBounds.width - inset * 2);
            int height = Math.max(3, thumbBounds.height - inset * 2);
            g2.fillRoundRect(thumbBounds.x + inset, thumbBounds.y + inset,
                    width, height, 8, 8);
            g2.dispose();
        }
    }
}
