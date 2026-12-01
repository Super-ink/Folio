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
import javax.swing.border.CompoundBorder;
import javax.swing.border.EmptyBorder;
import javax.swing.border.MatteBorder;
import javax.swing.plaf.basic.BasicSplitPaneDivider;
import javax.swing.plaf.basic.BasicSplitPaneUI;
import java.awt.BasicStroke;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Cursor;
import java.awt.Dimension;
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

    /** 圆角深色卡片。 */
    static final class Card extends JPanel {
        Card(LayoutManager layout) {
            super(layout);
            setOpaque(false);
            setBorder(new EmptyBorder(0, 0, 0, 0));
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setColor(Theme.CARD);
            g2.fillRoundRect(0, 0, getWidth(), getHeight(), 14, 14);
            g2.setColor(Theme.BORDER);
            g2.setStroke(new BasicStroke(1f));
            g2.drawRoundRect(0, 0, getWidth() - 1, getHeight() - 1, 14, 14);
            g2.dispose();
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

    /** 样例标签按钮。 */
    static final class Tab extends JToggleButton {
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
            setBorder(new EmptyBorder(5, 11, 5, 11));
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            if (isSelected()) {
                g2.setColor(Theme.ACCENT_DARK);
                g2.fillRoundRect(0, 0, getWidth(), getHeight(), 8, 8);
                g2.setColor(Theme.alpha(Theme.ACCENT, 95));
                g2.drawRoundRect(0, 0, getWidth() - 1, getHeight() - 1, 8, 8);
                setForeground(Theme.ACCENT_TEXT);
            } else if (getModel().isRollover()) {
                g2.setColor(Theme.HOVER);
                g2.fillRoundRect(0, 0, getWidth(), getHeight(), 8, 8);
                setForeground(Theme.TEXT_SOFT);
            } else {
                setForeground(Theme.MUTED);
            }
            g2.dispose();
            super.paintComponent(g);
        }
    }

    /** 小圆点，用于运行状态。 */
    static Icon dot(Color color) {
        int size = 9;
        return new Icon() {
            @Override
            public void paintIcon(Component c, Graphics g, int x, int y) {
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g2.setColor(Theme.alpha(color, 45));
                g2.fillOval(x, y, size, size);
                g2.setColor(color);
                g2.fillOval(x + 2, y + 2, size - 4, size - 4);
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
        header.setBorder(new EmptyBorder(12, 16, 10, 12));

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
        Border line = new MatteBorder(0, 0, 1, 0, Theme.BORDER_SOFT);
        header.setBorder(new CompoundBorder(line, new EmptyBorder(7, 12, 7, 8)));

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
        styleSplit(pane, Theme.BG, 10);
        return pane;
    }

    static JSplitPane verticalSplit(Component top, Component bottom) {
        JSplitPane pane = new JSplitPane(JSplitPane.VERTICAL_SPLIT, true, top, bottom);
        styleSplit(pane, Theme.CARD, 10);
        return pane;
    }

    private static void styleSplit(JSplitPane pane, Color background, int dividerSize) {
        final int orientation = pane.getOrientation();
        pane.setBorder(null);
        pane.setOpaque(true);
        pane.setBackground(background);
        pane.setDividerSize(dividerSize);
        pane.setContinuousLayout(true);
        pane.setUI(new BasicSplitPaneUI() {
            @Override
            public BasicSplitPaneDivider createDefaultDivider() {
                BasicSplitPaneDivider divider = new BasicSplitPaneDivider(this) {
                    @Override
                    public void paint(Graphics g) {
                        Graphics2D g2 = (Graphics2D) g.create();
                        g2.setColor(background);
                        g2.fillRect(0, 0, getWidth(), getHeight());
                        g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING,
                                RenderingHints.VALUE_ANTIALIAS_ON);
                        g2.setColor(Theme.BORDER);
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
        pane.setDividerLocation(0.5);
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
        body.setBorder(new EmptyBorder(0, 12, 12, 12));
        body.add(content, BorderLayout.CENTER);
        return body;
    }
}
