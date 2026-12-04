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
import java.awt.GraphicsEnvironment;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/** 深色主题的色板、字体和滚动条样式。 */
final class Theme {
    private Theme() {
    }

    // 深色配色：三层明度（窗口 < 卡片 < 编辑区），取自 Midnight 那套。
    static final Color BG = new Color(0x0F1117);
    static final Color CARD = new Color(0x151821);
    static final Color CARD_GLASS = new Color(17, 21, 31, 180);
    static final Color CARD_GLASS_BORDER = new Color(165, 195, 255, 26);
    static final Color CARD_HEADER = new Color(0x1A1E2A);
    static final Color EDITOR_BG = new Color(0x1A1E2A);
    static final Color EDITOR_GLASS = new Color(21, 25, 38, 224);
    static final Color EDITOR_GLASS_BORDER = new Color(145, 175, 235, 18);
    static final Color GUTTER_BG = new Color(0x171B26);
    static final Color GUTTER_GLASS = new Color(18, 22, 34, 150);
    static final Color BORDER = new Color(0x262B3A);
    // 面板内部的分隔线：几乎和卡片底色一致，只留结构不留"白线"。
    static final Color BORDER_SOFT = new Color(0x1C2130);
    static final Color HOVER = new Color(0x222736);
    static final Color TEXT = new Color(0xC9D1E0);
    static final Color TEXT_SOFT = new Color(0xB4BFD2);
    static final Color MUTED = new Color(0x7A8499);
    static final Color FAINT = new Color(0x4B5367);
    static final Color ACCENT = new Color(0x7AA2F7);
    static final Color ACCENT_HOVER = new Color(0x8FB3FF);
    static final Color ACCENT_DARK = new Color(0x2C3752);
    static final Color ACCENT_TEXT = new Color(0xA9C2FF);
    static final Color GREEN = new Color(0x9ECE6A);
    static final Color RED = new Color(0xF7768E);
    static final Color AMBER = new Color(0xE0AF68);
    static final Color SELECTION = new Color(0x2F3B5C);
    static final Color DANGER = new Color(0xC85A6E);
    static final Color DANGER_HOVER = new Color(0xE06A7E);

    // C++ 语法颜色：和深色底保持足够对比，同时不抢走断点/当前执行行的提示色。
    static final Color SYNTAX_KEYWORD = new Color(0xBB9AF7);
    static final Color SYNTAX_TYPE = new Color(0x2AC3DE);
    static final Color SYNTAX_FUNCTION = new Color(0x7AA2F7);
    static final Color SYNTAX_STRING = new Color(0x9ECE6A);
    static final Color SYNTAX_COMMENT = new Color(0x7A859F);
    static final Color SYNTAX_NUMBER = new Color(0xFF9E64);
    static final Color SYNTAX_PREPROCESSOR = new Color(0xE0AF68);
    static final Color DIAGNOSTIC_ERROR = new Color(0xF07178);

    static {
        registerBundledFont();
    }

    private static final String UI_FAMILY = pickFamily(
            "Microsoft YaHei UI", "Microsoft YaHei", "Segoe UI", Font.SANS_SERIF);
    // 等宽字体优先选中文对齐的家族；Cascadia / JetBrains 这类不含中文字形，
    // 在 JDK 下不会自动回退，中文会变成方框，所以不放进候选。
    private static final String MONO_FAMILY = pickFamily(
            "Sarasa Mono SC", "Maple Mono CN", "Maple Mono NF CN",
            "Consolas", Font.MONOSPACED);
    /** 等宽字体本身能否画中文：不能的话中文要单独换家族。 */
    private static final boolean MONO_CJK =
            new Font(MONO_FAMILY, Font.PLAIN, 12).canDisplay('中');

    /**
     * 随程序带了 Sarasa Mono SC（SIL OFL 1.1），装没装字体的人都能对齐中文。
     * jar 里没有这个文件时静默跳过，后面会退回系统字体。
     */
    private static void registerBundledFont() {
        try (java.io.InputStream in =
                     Theme.class.getResourceAsStream("/fonts/SarasaMonoSC-Regular.ttf")) {
            if (in == null) {
                return;
            }
            Font font = Font.createFont(Font.TRUETYPE_FONT, in);
            GraphicsEnvironment.getLocalGraphicsEnvironment().registerFont(font);
        } catch (java.io.IOException | java.awt.FontFormatException | RuntimeException ignored) {
            // 字体损坏或已被系统字体占用，退回系统候选即可。
        }
    }

    static boolean monoHandlesCjk() {
        return MONO_CJK;
    }

    /** 按顺序挑第一个系统里装了的字体家族。 */
    private static String pickFamily(String... families) {
        Set<String> installed = new HashSet<>(Arrays.asList(
                GraphicsEnvironment.getLocalGraphicsEnvironment().getAvailableFontFamilyNames()));
        for (String family : families) {
            if (installed.contains(family)) {
                return family;
            }
        }
        return families[families.length - 1];
    }
    // 表格/列表的渲染器每次绘制都会要字体；Font 不可变，按家族缓存一份就够。
    private static final Map<Integer, Font> UI_FONTS = new HashMap<>();
    private static final Map<Integer, Font> MONO_FONTS = new HashMap<>();

    static Font ui(int style, int size) {
        return cachedFont(UI_FONTS, UI_FAMILY, style, size);
    }

    static Font mono(int style, int size) {
        return cachedFont(MONO_FONTS, MONO_FAMILY, style, size);
    }

    /**
     * 中文回退字体。等宽物理字体（Consolas 等）没有中文字形，
     * JDK 也不会自动替我们挑字，所以中文要显式换到界面字体上画。
     */
    static String cjkFamily() {
        return UI_FAMILY;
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

    /** 为滚动面板换上细的深色滚动条。传入全透明 trackColor 时同步启用透明视口。 */
    static void installScroll(JScrollPane scrollPane, Color trackColor) {
        boolean transparent = trackColor.getAlpha() < 255;
        scrollPane.setOpaque(!transparent);
        scrollPane.getViewport().setOpaque(!transparent);
        if (transparent) {
            scrollPane.getViewport().setScrollMode(javax.swing.JViewport.SIMPLE_SCROLL_MODE);
        } else {
            scrollPane.getViewport().setBackground(trackColor);
            scrollPane.setBackground(trackColor);
        }

        JScrollBar vertical = scrollPane.getVerticalScrollBar();
        // 透明模式下滚动条自己不画底，也不能让 L&F 的浅色默认背景透出来。
        vertical.setOpaque(!transparent);
        scrollPane.getHorizontalScrollBar().setOpaque(!transparent);
        ThinScrollBarUI verticalUi = new ThinScrollBarUI(trackColor);
        vertical.setUI(verticalUi);
        vertical.setPreferredSize(new Dimension(11, 0));
        vertical.setUnitIncrement(20);

        JScrollBar horizontal = scrollPane.getHorizontalScrollBar();
        ThinScrollBarUI horizontalUi = new ThinScrollBarUI(trackColor);
        horizontal.setUI(horizontalUi);
        horizontal.setPreferredSize(new Dimension(0, 11));
        horizontal.setUnitIncrement(24);

        installHoverReveal(scrollPane, verticalUi, horizontalUi);
    }

    /**
     * 滚动条平时不画滑块，鼠标进了面板才浮出来。
     * 这样没有滚动条的面板（左栏参考代码）和有滚动条的面板看起来是一套东西，
     * 编辑区四周也不会多出"两条浅线"。
     */
    private static void installHoverReveal(JScrollPane pane,
                                           ThinScrollBarUI... uis) {
        MouseAdapter reveal = new MouseAdapter() {
            @Override
            public void mouseEntered(MouseEvent e) {
                apply(true);
            }

            @Override
            public void mouseExited(MouseEvent e) {
                // 从文字挪到滑块上时也会触发 exited，指针还在面板里就别收起来。
                if (pane.getMousePosition() == null) {
                    apply(false);
                }
            }

            private void apply(boolean visible) {
                for (ThinScrollBarUI ui : uis) {
                    ui.setHoverVisible(visible);
                }
            }
        };
        if (pane.getViewport().getView() instanceof JComponent view) {
            view.addMouseListener(reveal);
        }
        pane.getVerticalScrollBar().addMouseListener(reveal);
        pane.getHorizontalScrollBar().addMouseListener(reveal);
    }

    private static final class ThinScrollBarUI extends BasicScrollBarUI {
        private final Color trackColor;
        private boolean hoverVisible;

        ThinScrollBarUI(Color trackColor) {
            this.trackColor = trackColor;
        }

        void setHoverVisible(boolean visible) {
            if (hoverVisible != visible) {
                hoverVisible = visible;
                if (scrollbar != null) {
                    scrollbar.repaint();
                }
            }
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
            if (trackColor.getAlpha() > 0) {
                g.setColor(trackColor);
                g.fillRect(trackBounds.x, trackBounds.y, trackBounds.width, trackBounds.height);
            }
        }

        @Override
        protected void paintThumb(Graphics g, JComponent c, Rectangle thumbBounds) {
            if (thumbBounds.isEmpty() || !c.isEnabled()) {
                return;
            }
            boolean active = isThumbRollover() || isDragging;
            // 鼠标不在面板里就完全不画，静止时编辑区四周是干净的。
            if (!hoverVisible && !active) {
                return;
            }
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setColor(active ? new Color(0x4B5673) : new Color(0x333B4D));
            int inset = 3;
            int width = Math.max(3, thumbBounds.width - inset * 2);
            int height = Math.max(3, thumbBounds.height - inset * 2);
            g2.fillRoundRect(thumbBounds.x + inset, thumbBounds.y + inset,
                    width, height, 8, 8);
            g2.dispose();
        }
    }
}
