import javax.swing.ButtonModel;
import javax.swing.Icon;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JSplitPane;
import javax.swing.JToggleButton;
import javax.swing.SwingConstants;
import javax.swing.border.Border;
import javax.swing.border.EmptyBorder;
import javax.swing.plaf.basic.BasicSplitPaneDivider;
import javax.swing.plaf.basic.BasicSplitPaneUI;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.awt.LayoutManager;
import java.awt.RenderingHints;

/** 自绘的小组件和通用布局。 */
final class UiComponents {
    private UiComponents() {
    }

    /** 卡片圆角，编辑区内嵌圆角比它小一号。 */
    private static final int ARC = 12;
    private static final int INNER_ARC = 9;

    /** 圆角深色卡片。 */
    static final class Card extends JPanel implements Selectable {
        private boolean selected;

        Card(LayoutManager layout) {
            super(layout);
            setOpaque(false);
            setBorder(new EmptyBorder(0, 0, 0, 0));
        }

        @Override
        public void setSelectedLook(boolean selected) {
            if (this.selected != selected) {
                this.selected = selected;
                repaint();
            }
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            int w = getWidth();
            int h = getHeight();
            g2.setColor(Theme.CARD_GLASS);
            g2.fillRoundRect(0, 0, w, h, ARC, ARC);
            g2.setColor(Theme.CARD_GLASS_BORDER);
            g2.drawRoundRect(0, 0, w - 1, h - 1, ARC, ARC);
            if (selected) {
                g2.setColor(Theme.ACCENT);
                g2.setStroke(new java.awt.BasicStroke(1.6f));
                g2.drawRoundRect(1, 1, w - 3, h - 3, ARC, ARC);
            }
            g2.dispose();
        }
    }

    /** 能被"点中"的面板：点进去亮一圈蓝边，同一时刻只有一个亮着。 */
    interface Selectable {
        void setSelectedLook(boolean selected);
    }

    /** 右栏里的小节（调试 / 样例 / 输出）用的容器，亮边比卡片细一档。 */
    static final class Section extends JPanel implements Selectable {
        private boolean selected;

        Section(LayoutManager layout) {
            super(layout);
            setOpaque(false);
        }

        @Override
        public void setSelectedLook(boolean selected) {
            if (this.selected != selected) {
                this.selected = selected;
                repaint();
            }
        }

        @Override
        protected void paintComponent(Graphics g) {
            if (!selected) {
                return;
            }
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING,
                    RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setColor(Theme.alpha(Theme.ACCENT, 210));
            g2.setStroke(new java.awt.BasicStroke(1.4f));
            g2.drawRoundRect(1, 1, getWidth() - 3, getHeight() - 3, INNER_ARC, INNER_ARC);
            g2.dispose();
        }
    }

    /**
     * 记住"当前选中的是哪一块"。
     *
     * 鼠标按到哪、焦点落在哪个控件，就从那里往上找最近一块登记过的区域，
     * 把上一块灭掉、这一块点亮；没登记的地方（顶栏、标题栏）点了不改变选中。
     */
    static final class Selection {
        private static final java.util.List<Component> roots = new java.util.ArrayList<>();
        private static final java.util.List<Selectable> looks = new java.util.ArrayList<>();
        private static Selectable current;
        private static boolean installed;

        private Selection() {
        }

        static void register(Component root, Selectable look) {
            install();
            roots.add(root);
            looks.add(look);
        }

        private static void install() {
            if (installed) {
                return;
            }
            installed = true;
            java.awt.Toolkit.getDefaultToolkit().addAWTEventListener(event -> {
                if (!(event instanceof java.awt.event.MouseEvent mouse)
                        || mouse.getID() != java.awt.event.MouseEvent.MOUSE_PRESSED
                        || !(mouse.getSource() instanceof Component source)) {
                    return;
                }
                javax.swing.JFrame frame = frameOf(source);
                if (frame == null) {
                    return;
                }
                // 按坐标找最深的那个组件再往上找区域：这样点标题栏、留白、
                // 按钮旁边的空隙都算"点在这一块里"，和亮边的范围一致。
                javax.swing.JRootPane root = frame.getRootPane();
                // 用屏幕绝对坐标反算，别用相对坐标：事件源是窗口时相对坐标里
                // 带着窗口边框的偏移，命中点会整体偏几个像素（点缝隙也会选中卡片）。
                Component deep = null;
                try {
                    java.awt.Point screen = mouse.getLocationOnScreen();
                    java.awt.Point point = new java.awt.Point(screen);
                    javax.swing.SwingUtilities.convertPointFromScreen(point, root);
                    deep = javax.swing.SwingUtilities.getDeepestComponentAt(
                            root, point.x, point.y);
                } catch (java.awt.IllegalComponentStateException ignored) {
                    // 组件还不在屏幕上（极少见），当作没点中。
                }
                selectFrom(deep == null ? root : deep, frame);
            }, java.awt.AWTEvent.MOUSE_EVENT_MASK);
        }

        private static javax.swing.JFrame frameOf(Component component) {
            java.awt.Window window = component instanceof java.awt.Window w
                    ? w : javax.swing.SwingUtilities.getWindowAncestor(component);
            return window instanceof javax.swing.JFrame frame ? frame : null;
        }

        /** 从点到的组件往上找最近一块登记过的区域；找不到就清空选中。 */
        private static void selectFrom(Component deep, javax.swing.JFrame frame) {
            Component node = deep;
            while (node != null) {
                int index = roots.indexOf(node);
                if (index >= 0) {
                    setCurrent(looks.get(index));
                    return;
                }
                if (node == frame) {
                    break;
                }
                node = node.getParent();
            }
            setCurrent(null);
        }

        private static void setCurrent(Selectable next) {
            if (next == current) {
                return;
            }
            if (current != null) {
                current.setSelectedLook(false);
            }
            current = next;
            if (current != null) {
                current.setSelectedLook(true);
            }
        }
    }

    /** 可自定配色的扁平按钮。 */
    static final class FlatButton extends JButton {
        private Color normalBg;
        private Color hoverBg;
        private Color enabledFg;
        private Color disabledFg = Theme.FAINT;
        private boolean outline;
        private int arc = 8;

        FlatButton(String text, Icon icon, Color background, Color foreground) {
            super(text, icon);
            normalBg = background;
            hoverBg = background.getAlpha() == 0
                    ? Theme.HOVER
                    : Theme.blend(background, Color.WHITE, 0.12f);
            enabledFg = foreground;
            setOpaque(false);
            setContentAreaFilled(false);
            setBorderPainted(false);
            setFocusPainted(false);
            setRolloverEnabled(true);
            setForeground(foreground);
            setFont(Theme.ui(Font.PLAIN, 12));
            setIconTextGap(7);
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            setBorder(new EmptyBorder(7, 13, 7, 13));
        }

        FlatButton outline() {
            outline = true;
            return this;
        }

        void setPalette(Color background, Color foreground) {
            this.normalBg = background;
            this.hoverBg = background.getAlpha() == 0
                    ? Theme.HOVER
                    : Theme.blend(background, Color.WHITE, 0.12f);
            this.enabledFg = foreground;
            setForeground(isEnabled() ? foreground : disabledFg);
            repaint();
        }

        void setArc(int arc) {
            this.arc = arc;
        }

        @Override
        public void setEnabled(boolean enabled) {
            super.setEnabled(enabled);
            setForeground(enabled ? enabledFg : disabledFg);
            setCursor(enabled
                    ? Cursor.getPredefinedCursor(Cursor.HAND_CURSOR)
                    : Cursor.getDefaultCursor());
            repaint();
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            ButtonModel model = getModel();

            Color fill;
            if (!isEnabled()) {
                fill = normalBg.getAlpha() == 0
                        ? new Color(0, 0, 0, 0)
                        : Theme.blend(normalBg, Theme.CARD, 0.68f);
            } else if (model.isPressed()) {
                fill = Theme.blend(hoverBg, Color.BLACK, 0.12f);
            } else if (model.isRollover()) {
                fill = hoverBg;
            } else {
                fill = normalBg;
            }

            if (fill.getAlpha() > 0) {
                g2.setColor(fill);
                g2.fillRoundRect(0, 0, getWidth(), getHeight(), arc, arc);
            }

            if (outline) {
                g2.setColor(isEnabled() ? Theme.BORDER : Theme.BORDER_SOFT);
                g2.drawRoundRect(0, 0, getWidth() - 1, getHeight() - 1, arc, arc);
            }
            g2.dispose();
            super.paintComponent(g);
        }
    }

    /**
     * 标签按钮。默认是「下划线」样式：选中只留一条强调色线，不做成方块按钮；
     * chip() 换成胶囊样式，给样例编号用。
     */
    static final class Tab extends JToggleButton {
        private boolean chip;

        Tab(String text) {
            super(text);
            setOpaque(false);
            setContentAreaFilled(false);
            setBorderPainted(false);
            setFocusPainted(false);
            setRolloverEnabled(true);
            setFont(Theme.ui(Font.PLAIN, 12));
            setForeground(Theme.MUTED);
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            setBorder(new EmptyBorder(5, 11, 6, 11));
        }

        Tab chip() {
            chip = true;
            setBorder(new EmptyBorder(4, 10, 4, 10));
            return this;
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            boolean selected = isSelected();
            boolean rollover = getModel().isRollover();
            int width = getWidth();
            int height = getHeight();

            if (chip) {
                if (selected) {
                    g2.setColor(Theme.ACCENT_DARK);
                    g2.fillRoundRect(0, 0, width, height, 6, 6);
                    setForeground(Theme.ACCENT_TEXT);
                } else if (rollover) {
                    g2.setColor(Theme.HOVER);
                    g2.fillRoundRect(0, 0, width, height, 6, 6);
                    setForeground(Theme.TEXT_SOFT);
                } else {
                    setForeground(Theme.MUTED);
                }
            } else {
                if (rollover && !selected) {
                    g2.setColor(Theme.alpha(Theme.HOVER, 165));
                    g2.fillRoundRect(1, 1, width - 2, height - 2, 6, 6);
                }
                setForeground(selected ? Theme.TEXT : rollover ? Theme.TEXT_SOFT : Theme.MUTED);
            }
            g2.dispose();
            super.paintComponent(g);

            if (!chip && selected) {
                Graphics2D line = (Graphics2D) g.create();
                line.setColor(Theme.ACCENT);
                line.fillRect(0, height - 2, width, 2);
                line.dispose();
            }
        }
    }

    /** 状态小方块（圆角），闲着是灰的、跑起来才有颜色。 */
    static Icon dot(Color color) {
        int size = 9;
        return new Icon() {
            @Override
            public void paintIcon(Component c, Graphics g, int x, int y) {
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g2.setColor(Theme.alpha(color, 40));
                g2.fillRoundRect(x, y, size, size, 4, 4);
                g2.setColor(color);
                g2.fillRoundRect(x + 2, y + 2, size - 4, size - 4, 2, 2);
                g2.dispose();
            }

            @Override
            public int getIconWidth() {
                return size;
            }

            @Override
            public int getIconHeight() {
                return size;
            }
        };
    }

    static JLabel label(String text, Font font, Color color) {
        JLabel label = new JLabel(text);
        label.setFont(font);
        label.setForeground(color);
        return label;
    }

    /** 卡片顶部标题栏。 */
    static JPanel header(String title, String subtitle, JComponent... controls) {
        JPanel header = new JPanel(new GridBagLayout());
        header.setOpaque(false);
        header.setBorder(new EmptyBorder(11, 14, 9, 10));

        JPanel titles = new JPanel();
        titles.setOpaque(false);
        titles.setLayout(new javax.swing.BoxLayout(titles, javax.swing.BoxLayout.Y_AXIS));
        JLabel titleLabel = new JLabel(title);
        titleLabel.setFont(Theme.ui(Font.BOLD, 14));
        titleLabel.setForeground(Theme.TEXT);
        titleLabel.setAlignmentX(Component.LEFT_ALIGNMENT);
        titles.add(titleLabel);
        if (subtitle != null && !subtitle.isEmpty()) {
            JLabel subtitleLabel = new JLabel(subtitle);
            subtitleLabel.setFont(Theme.ui(Font.PLAIN, 11));
            subtitleLabel.setForeground(Theme.MUTED);
            subtitleLabel.setAlignmentX(Component.LEFT_ALIGNMENT);
            titles.add(javax.swing.Box.createVerticalStrut(2));
            titles.add(subtitleLabel);
        }

        GridBagConstraints gc = new GridBagConstraints();
        gc.gridx = 0;
        gc.gridy = 0;
        gc.weightx = 1;
        gc.fill = GridBagConstraints.HORIZONTAL;
        gc.anchor = GridBagConstraints.WEST;
        header.add(titles, gc);

        JPanel right = new JPanel(new GridBagLayout());
        right.setOpaque(false);
        int index = 0;
        for (JComponent control : controls) {
            GridBagConstraints c = new GridBagConstraints();
            c.gridx = index++;
            c.gridy = 0;
            c.insets = new Insets(0, 5, 0, 0);
            c.anchor = GridBagConstraints.CENTER;
            right.add(control, c);
        }
        GridBagConstraints rightGc = new GridBagConstraints();
        rightGc.gridx = 1;
        rightGc.gridy = 0;
        rightGc.weightx = 0;
        rightGc.anchor = GridBagConstraints.EAST;
        header.add(right, rightGc);
        return header;
    }

    /** 右侧运行栏内部的紧凑标题。 */
    static JPanel subHeader(String title, JComponent... controls) {
        JPanel header = new JPanel(new GridBagLayout());
        header.setOpaque(false);
        header.setBorder(new EmptyBorder(6, 10, 6, 8));

        JLabel label = new JLabel(title);
        label.setFont(Theme.ui(Font.BOLD, 12));
        label.setForeground(Theme.TEXT_SOFT);
        GridBagConstraints titleGc = new GridBagConstraints();
        titleGc.gridx = 0;
        titleGc.gridy = 0;
        titleGc.weightx = 1;
        titleGc.anchor = GridBagConstraints.WEST;
        header.add(label, titleGc);

        JPanel right = new JPanel(new GridBagLayout());
        right.setOpaque(false);
        int index = 0;
        for (JComponent control : controls) {
            GridBagConstraints c = new GridBagConstraints();
            c.gridx = index++;
            c.gridy = 0;
            c.insets = new Insets(0, 4, 0, 0);
            c.anchor = GridBagConstraints.CENTER;
            right.add(control, c);
        }
        GridBagConstraints rightGc = new GridBagConstraints();
        rightGc.gridx = 1;
        rightGc.gridy = 0;
        rightGc.anchor = GridBagConstraints.EAST;
        header.add(right, rightGc);
        return header;
    }

    static FlatButton iconButton(Icon icon, String tooltip, int size) {
        FlatButton button = new FlatButton(null, icon, new Color(0, 0, 0, 0), Theme.MUTED);
        button.setPreferredSize(new Dimension(size, size));
        button.setMinimumSize(new Dimension(size, size));
        button.setMaximumSize(new Dimension(size, size));
        button.setBorder(new EmptyBorder(5, 5, 5, 5));
        button.setIconTextGap(0);
        button.setToolTipText(tooltip);
        return button;
    }

    static JSplitPane horizontalSplit(Component left, Component right) {
        JSplitPane pane = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, true, left, right);
        styleSplit(pane, 10);
        return pane;
    }

    static JSplitPane verticalSplit(Component top, Component bottom) {
        JSplitPane pane = new JSplitPane(JSplitPane.VERTICAL_SPLIT, true, top, bottom);
        styleSplit(pane, 10);
        return pane;
    }

    private static void styleSplit(JSplitPane pane, int dividerSize) {
        final int orientation = pane.getOrientation();
        pane.setBorder(null);
        pane.setOpaque(false);
        pane.setDividerSize(dividerSize);
        pane.setContinuousLayout(true);
        pane.setUI(new BasicSplitPaneUI() {
            @Override
            public BasicSplitPaneDivider createDefaultDivider() {
                BasicSplitPaneDivider divider = new BasicSplitPaneDivider(this) {
                    @Override
                    public void paint(Graphics g) {
                        Graphics2D g2 = (Graphics2D) g.create();
                        g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING,
                                RenderingHints.VALUE_ANTIALIAS_ON);
                        g2.setColor(Theme.alpha(Color.WHITE, 26));
                        if (orientation == JSplitPane.HORIZONTAL_SPLIT) {
                            int x = getWidth() / 2;
                            g2.fillRoundRect(x - 1, getHeight() / 2 - 12, 2, 24, 2, 2);
                        } else {
                            int y = getHeight() / 2;
                            g2.fillRoundRect(getWidth() / 2 - 12, y - 1, 24, 2, 2, 2);
                        }
                        g2.dispose();
                    }
                };
                divider.setBorder(null);
                return divider;
            }
        });
        // setUI 的 installDefaults 会把 L&F 的 1px SplitPane.border 装回来，这里再清一次。
        pane.setBorder(null);
        pane.setDividerLocation(0.5);
    }

    /** 快捷键胶囊 + 说明文字，例如 [Ctrl+Enter] 运行。 */
    static JPanel shortcut(String keys, String action) {
        JPanel panel = transparentPanel(new FlowLayout(FlowLayout.LEFT, 5, 0));
        panel.add(kbd(keys));
        panel.add(label(action, Theme.ui(Font.PLAIN, 11), Theme.FAINT));
        return panel;
    }

    /** 键帽样式的小胶囊。 */
    static JLabel kbd(String text) {
        JLabel key = new JLabel(text) {
            @Override
            protected void paintComponent(Graphics g) {
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING,
                        RenderingHints.VALUE_ANTIALIAS_ON);
                g2.setColor(Theme.alpha(Color.WHITE, 9));
                g2.fillRoundRect(0, 0, getWidth(), getHeight(), 6, 6);
                g2.setColor(Theme.BORDER_SOFT);
                g2.drawRoundRect(0, 0, getWidth() - 1, getHeight() - 1, 6, 6);
                g2.dispose();
                super.paintComponent(g);
            }
        };
        key.setOpaque(false);
        key.setFont(Theme.ui(Font.PLAIN, 10));
        key.setForeground(Theme.MUTED);
        key.setBorder(new EmptyBorder(2, 6, 2, 6));
        return key;
    }

    static JLabel centeredLabel(String text) {
        JLabel label = new JLabel(text, SwingConstants.CENTER);
        label.setFont(Theme.ui(Font.PLAIN, 12));
        label.setForeground(Theme.MUTED);
        return label;
    }

    static JPanel transparentPanel(LayoutManager layout) {
        JPanel panel = new JPanel(layout);
        panel.setOpaque(false);
        return panel;
    }

    static JPanel cardBody(JComponent content) {
        JPanel body = transparentPanel(new BorderLayout());
        body.setBorder(new EmptyBorder(0, 10, 10, 10));
        body.add(roundedSurface(content), BorderLayout.CENTER);
        return body;
    }

    static JPanel roundedSurface(JComponent content) {
        return new RoundedClip(content, Theme.EDITOR_GLASS, Theme.EDITOR_GLASS_BORDER, INNER_ARC);
    }

    /** 把编辑区/输出区裁成半透明圆角玻璃面板，避免方块直角顶破卡片圆角。 */
    private static final class RoundedClip extends JPanel {
        private final Color fill;
        private final Color border;
        private final int arc;

        RoundedClip(JComponent content, Color fill, Color border, int arc) {
            super(new BorderLayout());
            this.fill = fill;
            this.border = border;
            this.arc = arc;
            setOpaque(false);
            setBorder(new EmptyBorder(1, 1, 1, 1));
            add(content, BorderLayout.CENTER);
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING,
                    RenderingHints.VALUE_ANTIALIAS_ON);
            int w = getWidth();
            int h = getHeight();
            g2.setColor(fill);
            g2.fillRoundRect(0, 0, w, h, arc, arc);
            if (border != null && border.getAlpha() > 0) {
                g2.setColor(border);
                g2.drawRoundRect(0, 0, w - 1, h - 1, arc, arc);
            }
            g2.dispose();
        }

        @Override
        protected void paintChildren(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING,
                    RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setClip(new java.awt.geom.RoundRectangle2D.Float(
                    0, 0, getWidth(), getHeight(), arc, arc));
            super.paintChildren(g2);
            g2.dispose();
        }
    }
}
