import javax.swing.ButtonGroup;
import javax.swing.DefaultListCellRenderer;
import javax.swing.DefaultListModel;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.JTextArea;
import javax.swing.ListSelectionModel;
import javax.swing.SwingConstants;
import javax.swing.border.CompoundBorder;
import javax.swing.border.EmptyBorder;
import javax.swing.border.LineBorder;
import javax.swing.border.MatteBorder;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.DefaultTableModel;
import javax.swing.table.JTableHeader;
import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.util.ArrayList;
import java.util.List;

/**
 * 右栏顶部的调试面板：头部控制 + 变量/断点/日志三个页签。
 * 只管显示和按钮回调，不持有 GDB 或 DebugSession。
 */
final class DebugPanel extends JPanel {
    enum Phase {
        IDLE, BUSY_OTHER, STARTING, RUNNING, PAUSED, STOPPING
    }

    interface Callbacks {
        void startOrContinue();

        void toggleBreakpoint();

        void stopDebug();

        void stepOver();

        void stepInto();

        void stepOut();
    }

    private static final String CARD_VARIABLES = "variables";
    private static final String CARD_BREAKPOINTS = "breakpoints";
    private static final String CARD_LOG = "log";

    private final RichView logView;
    private final JLabel statusLabel;
    private final BreakpointModel breakpoints;
    private final Callbacks callbacks;

    private final JPanel cardHost = new JPanel(new CardLayout());
    private final JPanel variableHost = new JPanel(new CardLayout());
    private DefaultTableModel variableTableModel;
    private JTable variableTable;
    private JTextArea variableDetail;
    private JScrollPane variableDetailScroll;
    private JLabel variableEmpty;
    private final DefaultListModel<String> breakpointRows = new DefaultListModel<>();
    private JList<String> breakpointList;
    private final JPanel breakpointHost = new JPanel(new CardLayout());
    private JLabel breakpointEmpty;
    private UiComponents.FlatButton removeBreakpointButton;
    private UiComponents.FlatButton clearBreakpointsButton;
    private final UiComponents.Tab variablesTab = new UiComponents.Tab("变量");
    private final UiComponents.Tab breakpointsTab = new UiComponents.Tab("断点");
    private final UiComponents.Tab logTab = new UiComponents.Tab("日志");

    private final UiComponents.FlatButton startButton;
    private final UiComponents.FlatButton breakpointButton;
    private final UiComponents.FlatButton continueButton;
    private final UiComponents.FlatButton nextButton;
    private final UiComponents.FlatButton stepInButton;
    private final UiComponents.FlatButton stepOutButton;
    private final UiComponents.FlatButton stopDebugButton;

    private Phase phase = Phase.IDLE;
    private boolean breakpointsEnabled = true;
    private List<Integer> breakpointLines = List.of();

    DebugPanel(RichView logView, JLabel statusLabel, BreakpointModel breakpoints,
               Callbacks callbacks) {
        super(new BorderLayout());
        this.logView = logView;
        this.statusLabel = statusLabel;
        this.breakpoints = breakpoints;
        this.callbacks = callbacks;
        setOpaque(false);

        startButton = UiComponents.iconButton(Icons.bug(Theme.ACCENT, 15),
                "开始调试（F5）", 27);
        startButton.addActionListener(e -> callbacks.startOrContinue());
        breakpointButton = UiComponents.iconButton(Icons.breakpoint(Theme.RED, 15),
                "在光标行切换断点（F9）", 27);
        breakpointButton.addActionListener(e -> callbacks.toggleBreakpoint());
        continueButton = UiComponents.iconButton(Icons.play(Theme.GREEN, 12),
                "继续运行（F5）", 27);
        continueButton.addActionListener(e -> callbacks.startOrContinue());
        nextButton = UiComponents.iconButton(Icons.stepOver(Theme.ACCENT, 15),
                "单步跳过（F10）", 27);
        nextButton.addActionListener(e -> callbacks.stepOver());
        stepInButton = UiComponents.iconButton(Icons.stepIn(Theme.GREEN, 15),
                "单步进入（F11）", 27);
        stepInButton.addActionListener(e -> callbacks.stepInto());
        stepOutButton = UiComponents.iconButton(Icons.stepOut(Theme.AMBER, 15),
                "单步跳出（Shift+F11）", 27);
        stepOutButton.addActionListener(e -> callbacks.stepOut());
        stopDebugButton = UiComponents.iconButton(Icons.stop(Theme.RED, 11),
                "停止调试（Esc）", 27);
        stopDebugButton.addActionListener(e -> callbacks.stopDebug());

        add(buildHeader(), BorderLayout.NORTH);
        add(buildBody(), BorderLayout.CENTER);
        breakpoints.addListener(this::refreshBreakpoints);
        refreshBreakpoints();
        applyPhase(Phase.IDLE);
        showLog();
    }

    void applyPhase(Phase next) {
        phase = next == null ? Phase.IDLE : next;
        boolean idle = phase == Phase.IDLE;
        boolean paused = phase == Phase.PAUSED;
        startButton.setVisible(idle);
        breakpointButton.setVisible(idle);
        continueButton.setVisible(paused);
        nextButton.setVisible(paused);
        stepInButton.setVisible(paused);
        stepOutButton.setVisible(paused);
        boolean debugging = phase == Phase.STARTING || phase == Phase.RUNNING
                || phase == Phase.PAUSED || phase == Phase.STOPPING;
        stopDebugButton.setVisible(debugging);
        stopDebugButton.setEnabled(phase != Phase.STOPPING);
        updateBreakpointButtons();
        if (startButton.getParent() != null) {
            startButton.getParent().revalidate();
            startButton.getParent().repaint();
        }
    }

    void setVariables(List<DebugSession.Variable> variables, String emptyText) {
        // 每步暂停都重建表格；按变量名恢复选中项，用户正在看的变量详情不会跳走。
        String previousName = selectedVariableName();
        variableTable.clearSelection();
        variableTableModel.setRowCount(0);
        if (variables != null) {
            for (DebugSession.Variable variable : variables) {
                // “•”标记当前暂停行上自动求值的表达式，和普通局部变量区分开。
                String name = variable.currentLine ? "• " + variable.name : variable.name;
                variableTableModel.addRow(new Object[]{
                        name, variable.value, variable.type});
            }
        }
        boolean empty = variableTableModel.getRowCount() == 0;
        ((CardLayout) variableHost.getLayout()).show(variableHost,
                empty ? "empty" : "table");
        variableEmpty.setText(emptyText == null || emptyText.isBlank()
                ? "当前作用域没有可显示的变量" : emptyText);
        if (!empty) {
            int restore = rowForName(previousName);
            variableTable.setRowSelectionInterval(restore >= 0 ? restore : 0,
                    restore >= 0 ? restore : 0);
            variableTable.scrollRectToVisible(variableTable.getCellRect(
                    restore >= 0 ? restore : 0, 0, true));
        } else {
            updateVariableDetail();
        }
    }

    private String selectedVariableName() {
        int row = variableTable == null ? -1 : variableTable.getSelectedRow();
        if (row < 0 || row >= variableTableModel.getRowCount()) {
            return null;
        }
        Object name = variableTableModel.getValueAt(row, 0);
        return name == null ? null : name.toString();
    }

    private int rowForName(String name) {
        if (name == null) {
            return -1;
        }
        for (int row = 0; row < variableTableModel.getRowCount(); row++) {
            Object value = variableTableModel.getValueAt(row, 0);
            if (name.equals(String.valueOf(value))) {
                return row;
            }
        }
        return -1;
    }

    void setBreakpointsEnabled(boolean enabled) {
        breakpointsEnabled = enabled;
        updateBreakpointButtons();
    }

    void showVariables() {
        selectCard(CARD_VARIABLES);
    }

    void showBreakpoints() {
        selectCard(CARD_BREAKPOINTS);
    }

    void showLog() {
        selectCard(CARD_LOG);
    }

    String currentCard() {
        return currentCardName;
    }

    private String currentCardName = CARD_LOG;

    private void selectCard(String card) {
        currentCardName = card;
        ((CardLayout) cardHost.getLayout()).show(cardHost, card);
        variablesTab.setSelected(CARD_VARIABLES.equals(card));
        breakpointsTab.setSelected(CARD_BREAKPOINTS.equals(card));
        logTab.setSelected(CARD_LOG.equals(card));
    }

    private JComponent buildHeader() {
        JPanel header = new JPanel(new GridBagLayout());
        header.setOpaque(false);
        header.setBorder(new CompoundBorder(
                new MatteBorder(0, 0, 1, 0, Theme.BORDER_SOFT),
                new EmptyBorder(6, 12, 6, 8)));

        JLabel title = UiComponents.label("调试",
                Theme.ui(Font.BOLD, 12), Theme.TEXT_SOFT);
        GridBagConstraints titleGc = new GridBagConstraints();
        titleGc.gridx = 0;
        titleGc.gridy = 0;
        titleGc.anchor = GridBagConstraints.WEST;
        header.add(title, titleGc);

        statusLabel.setFont(Theme.ui(Font.PLAIN, 11));
        GridBagConstraints statusGc = new GridBagConstraints();
        statusGc.gridx = 1;
        statusGc.gridy = 0;
        statusGc.weightx = 1;
        statusGc.fill = GridBagConstraints.HORIZONTAL;
        statusGc.anchor = GridBagConstraints.WEST;
        statusGc.insets = new Insets(0, 8, 0, 8);
        header.add(statusLabel, statusGc);

        JPanel controls = new JPanel(new FlowLayout(FlowLayout.RIGHT, 3, 0));
        controls.setOpaque(false);
        controls.add(startButton);
        controls.add(breakpointButton);
        controls.add(continueButton);
        controls.add(nextButton);
        controls.add(stepInButton);
        controls.add(stepOutButton);
        controls.add(stopDebugButton);
        GridBagConstraints controlsGc = new GridBagConstraints();
        controlsGc.gridx = 2;
        controlsGc.gridy = 0;
        controlsGc.anchor = GridBagConstraints.EAST;
        header.add(controls, controlsGc);
        return header;
    }

    private JComponent buildBody() {
        JPanel body = new JPanel(new BorderLayout(0, 4));
        body.setOpaque(false);
        body.setBorder(new EmptyBorder(5, 12, 10, 12));

        JPanel tabs = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        tabs.setOpaque(false);
        ButtonGroup group = new ButtonGroup();
        group.add(variablesTab);
        group.add(breakpointsTab);
        group.add(logTab);
        variablesTab.addActionListener(e -> showVariables());
        breakpointsTab.addActionListener(e -> showBreakpoints());
        logTab.addActionListener(e -> showLog());
        tabs.add(variablesTab);
        tabs.add(breakpointsTab);
        tabs.add(logTab);
        body.add(tabs, BorderLayout.NORTH);

        variableTableModel = new DefaultTableModel(
                new Object[]{"名称", "值", "类型"}, 0) {
            @Override
            public boolean isCellEditable(int row, int column) {
                return false;
            }
        };
        variableTable = buildVariableTable(variableTableModel);
        variableEmpty = buildEmptyLabel("开始调试并暂停后，这里会显示变量");
        variableHost.setOpaque(false);
        variableHost.add(buildVariableTableCard(), "table");
        variableHost.add(buildEmptyCard(variableEmpty), "empty");
        cardHost.setOpaque(false);
        cardHost.add(variableHost, CARD_VARIABLES);
        cardHost.add(buildBreakpointCard(), CARD_BREAKPOINTS);
        cardHost.add(buildLogScroll(), CARD_LOG);
        body.add(cardHost, BorderLayout.CENTER);
        return body;
    }

    private JTable buildVariableTable(DefaultTableModel model) {
        JTable table = new JTable(model);
        table.setBackground(Theme.EDITOR_BG);
        table.setForeground(Theme.TEXT_SOFT);
        table.setFont(Theme.mono(Font.PLAIN, 12));
        table.setRowHeight(22);
        table.setShowGrid(false);
        table.setIntercellSpacing(new Dimension(0, 0));
        table.setFillsViewportHeight(true);
        table.setSelectionBackground(Theme.SELECTION);
        table.setSelectionForeground(Theme.TEXT);
        table.setAutoResizeMode(JTable.AUTO_RESIZE_LAST_COLUMN);
        table.getColumnModel().getColumn(0).setPreferredWidth(105);
        table.getColumnModel().getColumn(1).setPreferredWidth(230);
        table.getColumnModel().getColumn(2).setPreferredWidth(85);
        table.setDefaultRenderer(Object.class, new VariableCellRenderer());
        table.getSelectionModel().addListSelectionListener(e -> {
            if (!e.getValueIsAdjusting()) {
                updateVariableDetail();
            }
        });

        JTableHeader header = table.getTableHeader();
        header.setReorderingAllowed(false);
        header.setBackground(Theme.CARD_HEADER);
        header.setForeground(Theme.MUTED);
        header.setFont(Theme.ui(Font.BOLD, 11));
        header.setPreferredSize(new Dimension(0, 24));
        header.setDefaultRenderer(new DefaultTableCellRenderer() {
            @Override
            public Component getTableCellRendererComponent(JTable source, Object value,
                                                           boolean selected, boolean focused,
                                                           int row, int column) {
                JLabel label = (JLabel) super.getTableCellRendererComponent(source, value,
                        selected, focused, row, column);
                label.setOpaque(true);
                label.setBackground(Theme.CARD_HEADER);
                label.setForeground(Theme.MUTED);
                label.setFont(Theme.ui(Font.BOLD, 11));
                label.setBorder(new EmptyBorder(0, 8, 0, 4));
                return label;
            }
        });
        return table;
    }

    private JScrollPane buildVariableScroll(JTable table) {
        JScrollPane scroll = new JScrollPane(table);
        scroll.setBorder(new LineBorder(Theme.BORDER_SOFT, 1));
        scroll.getViewport().setBackground(Theme.EDITOR_BG);
        Theme.installScroll(scroll, Theme.EDITOR_BG);
        return scroll;
    }

    private JComponent buildVariableTableCard() {
        JPanel card = new JPanel(new BorderLayout(0, 4));
        card.setOpaque(false);
        card.add(buildVariableScroll(variableTable), BorderLayout.CENTER);
        card.add(buildVariableDetail(), BorderLayout.SOUTH);
        // 窗口压到最小时，把空间优先留给变量表；详情仍可通过单元格 tooltip 查看。
        card.addComponentListener(new ComponentAdapter() {
            @Override
            public void componentResized(ComponentEvent e) {
                boolean enough = card.getHeight() >= 150;
                if (variableDetailScroll != null
                        && variableDetailScroll.isVisible() != enough) {
                    variableDetailScroll.setVisible(enough);
                    card.revalidate();
                    card.repaint();
                }
            }
        });
        return card;
    }

    /** 选中变量后在这里显示完整值，避免 vector 等聚合类型被表格截断。 */
    private JComponent buildVariableDetail() {
        variableDetail = new JTextArea(2, 1);
        variableDetail.setEditable(false);
        variableDetail.setLineWrap(true);
        variableDetail.setWrapStyleWord(false);
        // 值里可能有中文（string 变量），必须用带中文字形的界面字体。
        variableDetail.setFont(Theme.ui(Font.PLAIN, 11));
        variableDetail.setBackground(Theme.EDITOR_BG);
        variableDetail.setForeground(Theme.MUTED);
        variableDetail.setCaretColor(Theme.ACCENT);
        variableDetail.setBorder(new EmptyBorder(4, 8, 4, 8));
        variableDetail.setText("选中变量查看完整值");

        JScrollPane scroll = new JScrollPane(variableDetail);
        scroll.setBorder(new LineBorder(Theme.BORDER_SOFT, 1));
        scroll.getViewport().setBackground(Theme.EDITOR_BG);
        scroll.setPreferredSize(new Dimension(0, 62));
        Theme.installScroll(scroll, Theme.EDITOR_BG);
        variableDetailScroll = scroll;
        return scroll;
    }

    private void updateVariableDetail() {
        if (variableDetail == null) {
            return;
        }
        int row = variableTable.getSelectedRow();
        if (row < 0 || row >= variableTableModel.getRowCount()) {
            variableDetail.setForeground(Theme.MUTED);
            variableDetail.setText("选中变量查看完整值");
            variableDetail.setCaretPosition(0);
            return;
        }
        Object name = variableTableModel.getValueAt(row, 0);
        Object value = variableTableModel.getValueAt(row, 1);
        Object type = variableTableModel.getValueAt(row, 2);
        String text = String.valueOf(name) + " = " + String.valueOf(value);
        if (type != null && !String.valueOf(type).isBlank()) {
            text += "\n类型：" + type;
        }
        variableDetail.setForeground(Theme.TEXT_SOFT);
        variableDetail.setText(text);
        variableDetail.setCaretPosition(0);
    }

    private JComponent buildBreakpointCard() {
        JPanel body = new JPanel(new BorderLayout(0, 4));
        body.setOpaque(false);

        breakpointList = new JList<>(breakpointRows);
        breakpointList.setBackground(Theme.EDITOR_BG);
        breakpointList.setForeground(Theme.TEXT_SOFT);
        breakpointList.setSelectionBackground(Theme.SELECTION);
        breakpointList.setSelectionForeground(Theme.TEXT);
        // “第 / 行”含中文，Consolas 没有这些字形，列表必须用界面字体。
        breakpointList.setFont(Theme.ui(Font.PLAIN, 12));
        breakpointList.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        breakpointList.setCellRenderer(new BreakpointRenderer());
        breakpointList.addListSelectionListener(e -> updateBreakpointButtons());

        JScrollPane scroll = new JScrollPane(breakpointList);
        scroll.setBorder(new LineBorder(Theme.BORDER_SOFT, 1));
        scroll.getViewport().setBackground(Theme.EDITOR_BG);
        Theme.installScroll(scroll, Theme.EDITOR_BG);

        breakpointEmpty = buildEmptyLabel("还没有断点 · 在代码行按 F9 添加");
        breakpointHost.setOpaque(false);
        breakpointHost.add(scroll, "list");
        breakpointHost.add(buildEmptyCard(breakpointEmpty), "empty");

        body.add(breakpointHost, BorderLayout.CENTER);

        JPanel footer = new JPanel(new BorderLayout());
        footer.setOpaque(false);
        JLabel hint = UiComponents.label("F9 在光标行切换 · 调试中不可修改",
                Theme.ui(Font.PLAIN, 10), Theme.FAINT);
        footer.add(hint, BorderLayout.WEST);

        JPanel actions = new JPanel(new FlowLayout(FlowLayout.RIGHT, 4, 0));
        actions.setOpaque(false);
        removeBreakpointButton = smallButton("移除");
        removeBreakpointButton.setToolTipText("移除选中的断点");
        removeBreakpointButton.addActionListener(e -> removeSelectedBreakpoint());
        clearBreakpointsButton = smallButton("清空");
        clearBreakpointsButton.setToolTipText("清空全部断点");
        clearBreakpointsButton.addActionListener(e -> breakpoints.clear());
        actions.add(removeBreakpointButton);
        actions.add(clearBreakpointsButton);
        footer.add(actions, BorderLayout.EAST);
        body.add(footer, BorderLayout.SOUTH);
        return body;
    }

    private JScrollPane buildLogScroll() {
        JScrollPane scroll = new JScrollPane(logView);
        scroll.setBorder(new LineBorder(Theme.BORDER_SOFT, 1));
        Theme.installScroll(scroll, Theme.EDITOR_BG);
        return scroll;
    }

    private void refreshBreakpoints() {
        breakpointLines = new ArrayList<>(breakpoints.lines());
        breakpointRows.clear();
        for (Integer line : breakpointLines) {
            breakpointRows.addElement("第 " + line + " 行");
        }
        ((CardLayout) breakpointHost.getLayout()).show(breakpointHost,
                breakpointLines.isEmpty() ? "empty" : "list");
        breakpointsTab.setText(breakpointLines.isEmpty()
                ? "断点" : "断点 " + breakpointLines.size());
        updateBreakpointButtons();
    }

    private void updateBreakpointButtons() {
        boolean editable = phase == Phase.IDLE && breakpointsEnabled;
        int selected = breakpointList == null ? -1 : breakpointList.getSelectedIndex();
        if (removeBreakpointButton != null) {
            removeBreakpointButton.setEnabled(editable && selected >= 0);
        }
        if (clearBreakpointsButton != null) {
            clearBreakpointsButton.setEnabled(editable && !breakpointLines.isEmpty());
        }
    }

    private void removeSelectedBreakpoint() {
        int selected = breakpointList.getSelectedIndex();
        if (selected < 0 || selected >= breakpointLines.size()
                || phase != Phase.IDLE || !breakpointsEnabled) {
            return;
        }
        breakpoints.remove(breakpointLines.get(selected));
    }

    private static UiComponents.FlatButton smallButton(String text) {
        UiComponents.FlatButton button = new UiComponents.FlatButton(text, null,
                new Color(0, 0, 0, 0), Theme.MUTED);
        button.outline();
        button.setFont(Theme.ui(Font.PLAIN, 10));
        button.setBorder(new EmptyBorder(2, 8, 2, 8));
        button.setArc(6);
        return button;
    }

    private JLabel buildEmptyLabel(String text) {
        JLabel label = new JLabel(text, SwingConstants.CENTER);
        label.setFont(Theme.ui(Font.PLAIN, 11));
        label.setForeground(Theme.MUTED);
        label.setBorder(new EmptyBorder(12, 10, 12, 10));
        return label;
    }

    private JComponent buildEmptyCard(JLabel label) {
        JPanel panel = new JPanel(new GridBagLayout());
        panel.setOpaque(true);
        panel.setBackground(Theme.EDITOR_BG);
        panel.setBorder(new LineBorder(Theme.BORDER_SOFT, 1));
        panel.add(label);
        return panel;
    }

    /** 表格单元格：值列用等宽字体，类型列弱化，悬停可看完整值。 */
    private static final class VariableCellRenderer extends DefaultTableCellRenderer {
        @Override
        public Component getTableCellRendererComponent(JTable table, Object value,
                                                       boolean selected, boolean focused,
                                                       int row, int column) {
            JLabel label = (JLabel) super.getTableCellRendererComponent(table, value,
                    selected, focused, row, column);
            String text = value == null ? "" : value.toString();
            boolean lineExpression = column == 0 && text.startsWith("• ");
            label.setOpaque(true);
            label.setBackground(selected ? Theme.SELECTION : Theme.EDITOR_BG);
            label.setForeground(selected ? Theme.TEXT
                    : lineExpression ? Theme.GREEN
                    : column == 0 ? Theme.ACCENT_TEXT
                    : column == 2 ? Theme.MUTED : Theme.TEXT_SOFT);
            // 变量值可能是带中文的字符串，JLabel 没有 JTextPane 的字体回退，改用界面字体。
            label.setFont(Theme.ui(lineExpression ? Font.BOLD : Font.PLAIN, 12));
            label.setBorder(new EmptyBorder(0, 8, 0, 6));
            setToolTipText(lineExpression
                    ? "当前行表达式：" + text.substring(2) : (value == null ? null : text));
            return label;
        }
    }

    private static final class BreakpointRenderer extends DefaultListCellRenderer {
        @Override
        public Component getListCellRendererComponent(JList<?> list, Object value,
                                                      int index, boolean selected,
                                                      boolean focused) {
            JLabel label = (JLabel) super.getListCellRendererComponent(list, value,
                    index, selected, focused);
            label.setOpaque(true);
            label.setBackground(selected ? Theme.SELECTION : Theme.EDITOR_BG);
            label.setForeground(selected ? Theme.TEXT : Theme.RED);
            label.setFont(Theme.ui(Font.PLAIN, 12));
            label.setBorder(new EmptyBorder(3, 8, 3, 8));
            return label;
        }
    }
}
