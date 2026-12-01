import javax.swing.AbstractAction;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.JScrollPane;
import javax.swing.KeyStroke;
import javax.swing.SwingConstants;
import javax.swing.border.EmptyBorder;
import javax.swing.border.LineBorder;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.util.List;

/**
 * 参考代码上方的模板下拉面板。
 *
 * 用自定义的深色行代替系统的 JMenuItem，避免 Windows LAF 的浅色菜单和这个主题冲突。
 * 行右侧的 × 是删除入口；底部是“保存当前参考为模板”。
 */
final class TemplateMenu extends JPopupMenu {
    interface Actions {
        void open(TemplateStore.Template template);

        void saveCurrent();

        void delete(TemplateStore.Template template);
    }

    private static final int POPUP_WIDTH = 264;
    private static final int ROW_HEIGHT = 29;
    private static final int MAX_VISIBLE_ROWS = 7;
    private static final Color TRANSPARENT = new Color(0, 0, 0, 0);

    private final Actions actions;

    TemplateMenu(List<TemplateStore.Template> templates, Actions actions) {
        this.actions = actions;
        setLayout(new BorderLayout());
        setOpaque(true);
        setBackground(Theme.CARD_HEADER);
        setBorder(new LineBorder(Theme.BORDER, 1));

        JPanel content = new JPanel(new BorderLayout());
        content.setOpaque(true);
        content.setBackground(Theme.CARD_HEADER);
        content.setBorder(new EmptyBorder(8, 8, 8, 8));

        JPanel header = new JPanel(new BorderLayout());
        header.setOpaque(false);
        JLabel title = new JLabel("参考模板");
        title.setFont(Theme.ui(Font.BOLD, 11));
        title.setForeground(Theme.MUTED);
        title.setBorder(new EmptyBorder(0, 5, 5, 5));
        header.add(title, BorderLayout.WEST);
        content.add(header, BorderLayout.NORTH);

        JPanel body = new JPanel(new BorderLayout(0, 5));
        body.setOpaque(false);
        body.add(buildTemplateList(templates), BorderLayout.CENTER);
        body.add(buildFooter(), BorderLayout.SOUTH);
        content.add(body, BorderLayout.CENTER);

        int height = content.getPreferredSize().height;
        content.setPreferredSize(new Dimension(POPUP_WIDTH, height));
        add(content, BorderLayout.CENTER);

        getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW)
                .put(KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), "template-menu-close");
        getActionMap().put("template-menu-close", new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent e) {
                setVisible(false);
            }
        });
    }

    private JComponent buildTemplateList(List<TemplateStore.Template> templates) {
        JPanel list = new JPanel();
        list.setLayout(new BoxLayout(list, BoxLayout.Y_AXIS));
        list.setOpaque(false);
        if (templates.isEmpty()) {
            JLabel empty = new JLabel("还没有保存的模板");
            empty.setFont(Theme.ui(Font.PLAIN, 11));
            empty.setForeground(Theme.FAINT);
            empty.setBorder(new EmptyBorder(7, 6, 7, 6));
            empty.setAlignmentX(Component.LEFT_ALIGNMENT);
            list.add(empty);
            return list;
        }

        for (TemplateStore.Template template : templates) {
            list.add(templateRow(template));
        }
        if (templates.size() <= MAX_VISIBLE_ROWS) {
            return list;
        }

        JScrollPane scroll = new JScrollPane(list,
                JScrollPane.VERTICAL_SCROLLBAR_AS_NEEDED,
                JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
        scroll.setBorder(null);
        scroll.setOpaque(true);
        scroll.getViewport().setOpaque(true);
        scroll.setPreferredSize(new Dimension(POPUP_WIDTH - 16,
                MAX_VISIBLE_ROWS * ROW_HEIGHT));
        Theme.installScroll(scroll, Theme.CARD_HEADER);
        return scroll;
    }

    private JComponent templateRow(TemplateStore.Template template) {
        JPanel row = new JPanel(new BorderLayout(2, 0));
        row.setOpaque(false);
        row.setAlignmentX(Component.LEFT_ALIGNMENT);
        // 留出垂直滚动条的位置，模板很多时 × 不会被挤到可视区外。
        row.setPreferredSize(new Dimension(POPUP_WIDTH - 32, ROW_HEIGHT));
        row.setMaximumSize(new Dimension(Integer.MAX_VALUE, ROW_HEIGHT));

        UiComponents.FlatButton open = new UiComponents.FlatButton(
                template.name(), null, TRANSPARENT, Theme.TEXT_SOFT);
        open.setFont(Theme.ui(Font.PLAIN, 12));
        open.setBorder(new EmptyBorder(4, 6, 4, 6));
        open.setHorizontalAlignment(SwingConstants.LEFT);
        open.setAlignmentX(Component.LEFT_ALIGNMENT);
        open.setToolTipText("打开模板「" + template.name() + "」");
        open.addActionListener(e -> {
            closeMenu();
            actions.open(template);
        });

        UiComponents.FlatButton delete = new UiComponents.FlatButton(
                "×", null, TRANSPARENT, Theme.FAINT);
        delete.setFont(Theme.ui(Font.BOLD, 14));
        delete.setBorder(new EmptyBorder(0, 4, 1, 4));
        delete.setPreferredSize(new Dimension(23, ROW_HEIGHT));
        delete.setMaximumSize(new Dimension(23, ROW_HEIGHT));
        delete.setToolTipText("删除模板「" + template.name() + "」");
        delete.addActionListener(e -> {
            closeMenu();
            actions.delete(template);
        });

        row.add(open, BorderLayout.CENTER);
        row.add(delete, BorderLayout.EAST);
        return row;
    }

    private JComponent buildFooter() {
        JPanel footer = new JPanel();
        footer.setLayout(new BoxLayout(footer, BoxLayout.Y_AXIS));
        footer.setOpaque(false);

        JPanel line = new JPanel();
        line.setOpaque(true);
        line.setBackground(Theme.BORDER_SOFT);
        line.setPreferredSize(new Dimension(1, 1));
        line.setMaximumSize(new Dimension(Integer.MAX_VALUE, 1));
        line.setAlignmentX(Component.LEFT_ALIGNMENT);

        UiComponents.FlatButton save = new UiComponents.FlatButton(
                "保存当前参考为模板…", Icons.plus(Theme.ACCENT_TEXT, 10),
                TRANSPARENT, Theme.ACCENT_TEXT);
        save.setFont(Theme.ui(Font.PLAIN, 11));
        save.setBorder(new EmptyBorder(5, 6, 5, 6));
        save.setIconTextGap(6);
        save.setHorizontalAlignment(SwingConstants.LEFT);
        save.setAlignmentX(Component.LEFT_ALIGNMENT);
        save.setMaximumSize(new Dimension(Integer.MAX_VALUE, 28));
        save.setToolTipText("把当前参考代码保存到 data/templates");
        save.addActionListener(e -> {
            closeMenu();
            actions.saveCurrent();
        });

        footer.add(Box.createVerticalStrut(4));
        footer.add(line);
        footer.add(Box.createVerticalStrut(4));
        footer.add(save);
        return footer;
    }

    private void closeMenu() {
        setVisible(false);
    }
}
