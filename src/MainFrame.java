import javax.swing.AbstractAction;
import javax.swing.ButtonGroup;
import javax.swing.JComponent;
import javax.swing.JFileChooser;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.KeyStroke;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import javax.swing.WindowConstants;
import javax.swing.border.EmptyBorder;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.filechooser.FileNameExtensionFilter;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Desktop;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.GraphicsEnvironment;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.awt.Rectangle;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** 三栏主窗口：参考代码 / 编写代码 / 调试、样例输入与输出。 */
final class MainFrame extends JFrame {
    private static final DateTimeFormatter TIME_FORMAT = DateTimeFormatter.ofPattern("HH:mm:ss");
    private static final Color TRANSPARENT = new Color(0, 0, 0, 0);
    // 只给中间代码区显示行号；参考栏保持无行号，避免左侧题解被挤压。
    private static final boolean SHOW_LINE_NUMBERS = true;

    private final Workspace workspace;
    private final CodeEditor referenceEditor =
            new CodeEditor("把参考代码粘贴到这里…", false, 14);
    private final CodeEditor codeEditor;
    private final SamplePanel samplePanel = new SamplePanel();
    private final RichView debugView = new RichView();
    private final RichView outputView = new RichView();
    private final BreakpointModel breakpoints = new BreakpointModel();

    private final UiComponents.FlatButton runButton;
    private final UiComponents.FlatButton stopButton;
    private final UiComponents.FlatButton addSampleButton;
    private final UiComponents.FlatButton removeSampleButton;
    private final UiComponents.FlatButton clearSamplesButton;
    private final UiComponents.FlatButton dataButton;
    private final UiComponents.FlatButton saveAsButton;
    private final UiComponents.FlatButton checkButton;
    private final UiComponents.FlatButton formatButton;
    private final UiComponents.FlatButton templateButton;
    private final UiComponents.FlatButton lockButton;
    private File lastSaveDirectory;
    private String lastTemplateName;
    private final JLabel lockHint;
    private final JLabel statusLabel;
    private final Timer saveTimer;
    private final DebugPanel debugPanel;
    private final TemplateStore templates;
    private final SyntaxChecker syntaxChecker;

    private AuroraPanel auroraRoot;
    private JSplitPane columnSplit;
    private JSplitPane editorRunSplit;
    private JSplitPane debugSplit;
    private JSplitPane inputOutputSplit;

    private Runner runner;
    private DebugSession debugSession;
    private TemplateMenu activeTemplateMenu;
    private int debugGeneration;
    private boolean referenceLocked;
    private Mode mode = Mode.IDLE;
    private boolean splitsInitialized;
    private boolean saveErrorReported;

    /** 普通运行和调试共用一套显式状态，避免两个后台任务互相踩状态。 */
    private enum Mode {
        IDLE, RUNNING, DEBUG_STARTING, DEBUG_RUNNING, DEBUG_PAUSED, DEBUG_STOPPING
    }

    MainFrame(Workspace workspace) throws IOException {
        this.workspace = workspace;
        this.templates = new TemplateStore(workspace.templatesDir());
        this.codeEditor = new CodeEditor("在这里编写 C++ 代码…", SHOW_LINE_NUMBERS, 14);
        Workspace.Data data = workspace.load();
        this.referenceLocked = data.referenceLocked;

        setTitle("Folio 纸");
        // 首帧还没画内容时先铺深色，避免启动动画退场后闪一下白底。
        setBackground(Theme.BG);
        setDefaultCloseOperation(WindowConstants.DO_NOTHING_ON_CLOSE);
        setMinimumSize(new Dimension(1080, 680));
        setSize(1440, 880);
        setIconImages(Arrays.asList(
                Icons.appImage(32), Icons.appImage(64), Icons.appImage(128)));
        Rectangle bounds = GraphicsEnvironment.getLocalGraphicsEnvironment()
                .getMaximumWindowBounds();
        if (bounds.width > 0 && bounds.height > 0) {
            int width = Math.min(1440, Math.max(900, bounds.width - 90));
            int height = Math.min(880, Math.max(620, bounds.height - 90));
            setSize(width, height);
        }
        setLocationRelativeTo(null);

        // 强调色偏亮，按钮文字用深色底（窗口底色）对比度才够。
        runButton = new UiComponents.FlatButton(
                "运行", Icons.play(Theme.BG, 12), Theme.ACCENT, Theme.BG);
        runButton.setFont(Theme.ui(Font.BOLD, 12));
        runButton.setBorder(new EmptyBorder(7, 14, 7, 13));
        runButton.setToolTipText("编译并运行全部样例（Ctrl+Enter）");
        runButton.addActionListener(e -> runAll());

        stopButton = new UiComponents.FlatButton(
                "停止", Icons.stop(Theme.MUTED, 11), TRANSPARENT, Theme.RED);
        stopButton.outline();
        stopButton.setFont(Theme.ui(Font.BOLD, 12));
        stopButton.setBorder(new EmptyBorder(6, 9, 6, 11));
        stopButton.setToolTipText("停止编译 / 运行（Esc）");
        stopButton.setEnabled(false);
        stopButton.setVisible(false);
        stopButton.addActionListener(e -> stopRun());

        addSampleButton = UiComponents.iconButton(Icons.plus(Theme.MUTED, 15),
                "新增一个样例", 27);
        addSampleButton.addActionListener(e -> {
            if (mode != Mode.IDLE) {
                return;
            }
            samplePanel.addSample();
            updateSampleControls();
        });

        removeSampleButton = UiComponents.iconButton(Icons.minus(Theme.MUTED, 15),
                "删除当前样例", 27);
        removeSampleButton.addActionListener(e -> {
            if (mode != Mode.IDLE) {
                return;
            }
            samplePanel.removeCurrentSample();
            updateSampleControls();
        });

        clearSamplesButton = new UiComponents.FlatButton(
                "清空", null, TRANSPARENT, Theme.MUTED);

        clearSamplesButton.setFont(Theme.ui(Font.PLAIN, 11));
        clearSamplesButton.setBorder(new EmptyBorder(5, 9, 5, 9));
        clearSamplesButton.setToolTipText("清空全部样例的输入和预期输出");
        clearSamplesButton.addActionListener(e -> {
            if (mode != Mode.IDLE) {
                return;
            }
            if (samplePanel.clearAllSamples()) {
                updateSampleControls();
            }
        });

        dataButton = new UiComponents.FlatButton(
                "数据目录", Icons.folder(Theme.MUTED, 14), TRANSPARENT, Theme.MUTED);
        dataButton.outline();
        dataButton.setFont(Theme.ui(Font.PLAIN, 11));
        dataButton.setBorder(new EmptyBorder(6, 10, 6, 11));
        dataButton.setToolTipText(workspace.dataDir().toString());
        dataButton.addActionListener(e -> openDataFolder());

        saveAsButton = new UiComponents.FlatButton(
                "另存为", Icons.download(Theme.MUTED, 14), TRANSPARENT, Theme.MUTED);
        saveAsButton.setFont(Theme.ui(Font.PLAIN, 11));
        saveAsButton.setBorder(new EmptyBorder(6, 9, 6, 11));
        saveAsButton.setToolTipText("把当前代码另存到其他文件夹（Ctrl+Shift+S）");
        saveAsButton.addActionListener(e -> saveCodeAs());

        checkButton = new UiComponents.FlatButton(
                "编译检查", null, TRANSPARENT, Theme.MUTED);
        checkButton.setFont(Theme.ui(Font.PLAIN, 11));
        checkButton.setBorder(new EmptyBorder(6, 9, 6, 9));
        checkButton.setToolTipText("检查编译错误，不运行程序");
        checkButton.addActionListener(e -> checkSyntaxNow());

        formatButton = new UiComponents.FlatButton(
                "整理格式", null, TRANSPARENT, Theme.MUTED);
        formatButton.setFont(Theme.ui(Font.PLAIN, 11));
        formatButton.setBorder(new EmptyBorder(6, 9, 6, 9));
        formatButton.setToolTipText("自动重排缩进和空格，不改变代码内容");
        formatButton.addActionListener(e -> formatCode());
        File documents = new File(System.getProperty("user.home"), "Documents");
        lastSaveDirectory = documents.isDirectory()
                ? documents : new File(System.getProperty("user.home"));

        templateButton = new UiComponents.FlatButton(
                "模板", Icons.chevronDown(Theme.MUTED, 9), TRANSPARENT, Theme.MUTED);
        templateButton.outline();
        templateButton.setFont(Theme.ui(Font.PLAIN, 10));
        templateButton.setIconTextGap(3);
        templateButton.setBorder(new EmptyBorder(5, 7, 5, 5));
        templateButton.setToolTipText("打开、保存或删除参考模板");
        templateButton.addActionListener(e -> showTemplateMenu());

        lockHint = new JLabel("可编辑");
        lockHint.setFont(Theme.ui(Font.PLAIN, 11));
        lockHint.setForeground(Theme.MUTED);
        lockHint.setBorder(new EmptyBorder(0, 0, 0, 2));

        lockButton = UiComponents.iconButton(Icons.unlock(Theme.MUTED, 16),
                "锁定参考代码，防止误改（Ctrl+L）", 30);
        lockButton.addActionListener(e -> toggleReferenceLock());

        statusLabel = new JLabel("就绪");
        statusLabel.setFont(Theme.ui(Font.PLAIN, 11));
        statusLabel.setForeground(Theme.MUTED);
        statusLabel.setIcon(UiComponents.dot(Theme.FAINT));
        statusLabel.setIconTextGap(5);

        debugPanel = new DebugPanel(debugView, statusLabel, breakpoints,
                new DebugPanel.Callbacks() {
                    @Override
                    public void startOrContinue() {
                        startOrContinueDebug();
                    }

                    @Override
                    public void toggleBreakpoint() {
                        toggleBreakpointAtCaret();
                    }

                    @Override
                    public void stopDebug() {
                        // 匿名类里不写 MainFrame.this 会递归调用自己，按钮点击只会栈溢出。
                        MainFrame.this.stopDebug();
                    }

                    @Override
                    public void stepOver() {
                        resumeDebug(DebugSession.Command.NEXT);
                    }

                    @Override
                    public void stepInto() {
                        resumeDebug(DebugSession.Command.STEP);
                    }

                    @Override
                    public void stepOut() {
                        resumeDebug(DebugSession.Command.FINISH);
                    }
                });

        saveTimer = new Timer(1100, e -> saveNow());
        saveTimer.setRepeats(false);

        setContentPane(buildRoot());

        referenceEditor.setText(data.reference);
        codeEditor.setText(data.code);
        codeEditor.enableCaretStatus();
        referenceEditor.enableAutoPairs();
        codeEditor.enableAutoPairs();
        referenceEditor.enableSyntaxColors();
        codeEditor.enableSyntaxColors();
        referenceEditor.enableSelectionOccurrences();
        codeEditor.enableSelectionOccurrences();
        referenceEditor.enableBraceGuides();
        codeEditor.enableBraceGuides();
        syntaxChecker = new SyntaxChecker(workspace, diagnostics -> {
            Runnable apply = () -> {
                codeEditor.setDiagnostics(diagnostics);
                if (mode == Mode.IDLE) {
                    if (diagnostics.isEmpty()) {
                        setStatus("未发现编译错误", Theme.GREEN);
                    } else {
                        setStatus("发现 " + diagnostics.size() + " 处编译错误", Theme.RED);
                    }
                }
            };
            if (SwingUtilities.isEventDispatchThread()) {
                apply.run();
            } else {
                SwingUtilities.invokeLater(apply);
            }
        });
        samplePanel.setSamples(data.samples, data.expectedOutputs);
        applyReferenceLock(data.referenceLocked, false);
        installDocumentTracking();
        breakpoints.addListener(this::refreshBreakpointHighlights);
        updateSampleControls();
        initializeDiagnostics();
        applySessionUi();

        addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(WindowEvent e) {
                closeApplication();
            }
        });
        bindShortcuts();
    }

    void showFrame() {
        setVisible(true);
        SwingUtilities.invokeLater(() -> {
            applyInitialDividers();
            // UI 的默认方向键 action 要在窗口显示后才齐备。
            codeEditor.installSafeCaretKeys();
            referenceEditor.installSafeCaretKeys();
            codeEditor.requestFocusInEditor();
        });
        // 在 150% 等显示缩放下，首帧偶尔可能有未重绘的行号栏，补一次整窗重绘。
        Timer repaintOnce = new Timer(140, e -> getContentPane().repaint());
        repaintOnce.setRepeats(false);
        repaintOnce.start();
    }

    boolean isBusy() {
        return mode != Mode.IDLE;
    }

    private boolean isDebugMode() {
        return mode == Mode.DEBUG_STARTING || mode == Mode.DEBUG_RUNNING
                || mode == Mode.DEBUG_PAUSED || mode == Mode.DEBUG_STOPPING;
    }

    private JComponent buildRoot() {
        auroraRoot = new AuroraPanel(new BorderLayout());
        auroraRoot.add(buildTopBar(), BorderLayout.NORTH);

        JPanel content = new JPanel(new BorderLayout());
        content.setOpaque(false);
        content.setBorder(new EmptyBorder(8, 10, 10, 10));

        JComponent referenceCard = buildReferenceCard();
        JComponent codeCard = buildCodeCard();
        JComponent runCard = buildRunCard();

        referenceCard.setMinimumSize(new Dimension(270, 300));
        codeCard.setMinimumSize(new Dimension(290, 300));
        runCard.setMinimumSize(new Dimension(330, 300));

        editorRunSplit = UiComponents.horizontalSplit(codeCard, runCard);
        editorRunSplit.setResizeWeight(0.54);
        columnSplit = UiComponents.horizontalSplit(referenceCard, editorRunSplit);
        columnSplit.setResizeWeight(0.32);

        content.add(columnSplit, BorderLayout.CENTER);
        auroraRoot.add(content, BorderLayout.CENTER);
        return auroraRoot;
    }

    private JComponent buildTopBar() {
        JPanel bar = new JPanel(new BorderLayout());
        bar.setOpaque(false);
        bar.setBorder(new EmptyBorder(9, 16, 9, 14));

        JPanel brand = new JPanel(new GridBagLayout());
        brand.setOpaque(false);

        JLabel mark = new JLabel(Icons.appMark(28));
        GridBagConstraints markGc = new GridBagConstraints();
        markGc.gridx = 0;
        markGc.gridy = 0;
        markGc.insets = new Insets(0, 0, 0, 10);
        markGc.anchor = GridBagConstraints.CENTER;
        brand.add(mark, markGc);

        JPanel titles = new JPanel();
        titles.setOpaque(false);
        titles.setLayout(new javax.swing.BoxLayout(titles, javax.swing.BoxLayout.Y_AXIS));
        JLabel title = new JLabel("Folio");
        title.setFont(Theme.ui(Font.BOLD, 15));
        title.setForeground(Theme.TEXT);
        title.setAlignmentX(LEFT_ALIGNMENT);
        JLabel subtitle = new JLabel("纸 · 参考 · 编写 · 自动运行");
        subtitle.setFont(Theme.ui(Font.PLAIN, 10));
        subtitle.setForeground(Theme.MUTED);
        subtitle.setAlignmentX(LEFT_ALIGNMENT);
        titles.add(title);
        titles.add(javax.swing.Box.createVerticalStrut(2));
        titles.add(subtitle);

        GridBagConstraints titleGc = new GridBagConstraints();
        titleGc.gridx = 1;
        titleGc.gridy = 0;
        titleGc.anchor = GridBagConstraints.WEST;
        brand.add(titles, titleGc);
        bar.add(brand, BorderLayout.WEST);

        JPanel right = new JPanel(new GridBagLayout());
        right.setOpaque(false);
        GridBagConstraints hintGc = new GridBagConstraints();
        hintGc.gridx = 0;
        hintGc.gridy = 0;
        hintGc.insets = new Insets(0, 0, 0, 6);
        hintGc.anchor = GridBagConstraints.CENTER;
        right.add(UiComponents.shortcut("Ctrl+Enter", "运行"), hintGc);
        GridBagConstraints hint2Gc = new GridBagConstraints();
        hint2Gc.gridx = 1;
        hint2Gc.gridy = 0;
        hint2Gc.insets = new Insets(0, 0, 0, 12);
        hint2Gc.anchor = GridBagConstraints.CENTER;
        right.add(UiComponents.shortcut("F5", "调试"), hint2Gc);
        GridBagConstraints buttonGc = new GridBagConstraints();
        buttonGc.gridx = 2;
        buttonGc.gridy = 0;
        buttonGc.anchor = GridBagConstraints.CENTER;
        right.add(dataButton, buttonGc);
        bar.add(right, BorderLayout.EAST);
        return bar;
    }

    private JComponent buildReferenceCard() {
        UiComponents.Card card = new UiComponents.Card(new BorderLayout());
        JPanel header = UiComponents.header("参考代码", "粘贴题解 / 标程",
                templateButton, lockHint, lockButton);
        card.add(header, BorderLayout.NORTH);
        card.add(UiComponents.cardBody(referenceEditor), BorderLayout.CENTER);
        UiComponents.Selection.register(card, card);
        return card;
    }

    private JComponent buildCodeCard() {
        UiComponents.Card card = new UiComponents.Card(new BorderLayout());
        JPanel header = UiComponents.header("编写代码", "C++17 · Tab 缩进 · F9 断点",
                formatButton, checkButton, saveAsButton);
        card.add(header, BorderLayout.NORTH);
        card.add(UiComponents.cardBody(codeEditor), BorderLayout.CENTER);
        UiComponents.Selection.register(card, card);
        return card;
    }

    private JComponent buildRunCard() {
        UiComponents.Card card = new UiComponents.Card(new BorderLayout());
        JPanel header = UiComponents.header("运行",
                "自动喂入样例 · 单个超时 " + Runner.timeoutSeconds() + " 秒",
                stopButton, runButton);
        card.add(header, BorderLayout.NORTH);

        // 调试区也包一层，好和样例、输出一样能被"点中"亮边。
        UiComponents.Section debugSection = new UiComponents.Section(new BorderLayout());
        debugSection.add(debugPanel, BorderLayout.CENTER);
        UiComponents.Selection.register(debugSection, debugSection);

        UiComponents.Tab inputModeTab = new UiComponents.Tab("输入");
        UiComponents.Tab expectedModeTab = new UiComponents.Tab("预期输出");
        inputModeTab.setToolTipText("编辑每个样例的标准输入");
        expectedModeTab.setToolTipText("编辑预期输出；留空则不判定 AC");
        ButtonGroup modeGroup = new ButtonGroup();
        modeGroup.add(inputModeTab);
        modeGroup.add(expectedModeTab);
        inputModeTab.setSelected(true);
        inputModeTab.addActionListener(e -> samplePanel.setShowExpected(false));
        expectedModeTab.addActionListener(e -> samplePanel.setShowExpected(true));
        JPanel modeSwitch = UiComponents.transparentPanel(new FlowLayout(FlowLayout.LEFT, 2, 0));
        modeSwitch.add(inputModeTab);
        modeSwitch.add(expectedModeTab);

        UiComponents.Section inputSection = buildRunSection(
                UiComponents.subHeader("样例", modeSwitch, addSampleButton, removeSampleButton,
                        clearSamplesButton),
                samplePanel);
        JLabel outputHint = UiComponents.label("按样例显示",
                Theme.ui(Font.PLAIN, 10), Theme.FAINT);
        UiComponents.Section outputSection = buildRunSection(
                UiComponents.subHeader("输出", outputHint),
                UiComponents.roundedSurface(wrapScroll(outputView)));
        UiComponents.Selection.register(inputSection, inputSection);
        UiComponents.Selection.register(outputSection, outputSection);

        debugSection.setMinimumSize(new Dimension(0, 125));
        inputSection.setMinimumSize(new Dimension(0, 140));
        outputSection.setMinimumSize(new Dimension(0, 100));

        inputOutputSplit = UiComponents.verticalSplit(inputSection, outputSection);
        inputOutputSplit.setResizeWeight(0.52);
        debugSplit = UiComponents.verticalSplit(debugSection, inputOutputSplit);
        debugSplit.setResizeWeight(0.35);

        JPanel body = new JPanel(new BorderLayout());
        body.setOpaque(false);
        body.setBorder(new EmptyBorder(0, 10, 10, 10));
        body.add(debugSplit, BorderLayout.CENTER);
        card.add(body, BorderLayout.CENTER);
        // 整张运行卡片也登记：点在标题栏或小节之间的空隙时亮整栏，
        // 点进调试/样例/输出时由更深的那一层接管（就近原则）。
        UiComponents.Selection.register(card, card);
        return card;
    }

    private UiComponents.Section buildRunSection(JPanel header, JComponent content) {
        UiComponents.Section section = new UiComponents.Section(new BorderLayout());
        section.add(header, BorderLayout.NORTH);
        JPanel wrapper = new JPanel(new BorderLayout());
        wrapper.setOpaque(false);
        wrapper.setBorder(new EmptyBorder(6, 10, 10, 10));
        wrapper.add(content, BorderLayout.CENTER);
        section.add(wrapper, BorderLayout.CENTER);
        return section;
    }

    private JScrollPane wrapScroll(JComponent view) {
        JScrollPane scroll = new JScrollPane(view);
        scroll.setBorder(new EmptyBorder(0, 0, 0, 0));
        Theme.installScroll(scroll, new Color(0, 0, 0, 0));
        return scroll;
    }

    private void applyInitialDividers() {
        if (splitsInitialized) {
            return;
        }
        splitsInitialized = true;
        columnSplit.setDividerLocation(0.32);
        debugSplit.setDividerLocation(0.35);
        inputOutputSplit.setDividerLocation(0.54);
        // 左栏分隔落位会触发一次布局；等这次布局完成后再设右侧分隔，
        // 否则 JSplitPane 会按布局前的临时宽度计算，编辑栏会意外变窄。
        SwingUtilities.invokeLater(() -> editorRunSplit.setDividerLocation(0.54));
    }

    private void initializeDiagnostics() {
        debugView.clearText();
        debugView.appendMuted("数据目录  " + workspace.dataDir() + "\n");
        Path gpp = Runner.findGpp();
        if (gpp == null) {
            debugView.appendError("未找到 g++。请安装 MSYS2 的 g++，并把 g++.exe 所在目录加入 PATH。\n");
            setStatus("未找到 g++", Theme.RED);
        } else {
            debugView.appendMuted("编译器    " + gpp + "\n");
            Path gdb = Toolchain.findGdb();
            if (gdb == null) {
                debugView.appendWarn("未找到 GDB。断点调试需要 MSYS2 的 gdb.exe。\n");
                debugView.appendMuted("可安装 mingw-w64-ucrt-x86_64-gdb，或设置 CPPSTUDIO_GDB。\n");
            } else {
                debugView.appendMuted("调试器    " + gdb + "\n");
            }
            setStatus("就绪", Theme.FAINT);
        }
        debugView.appendMuted("\nCtrl+Enter 运行 · F5 调试 · F9 断点 · Esc 停止 · Ctrl+L 锁定参考栏\n");
        outputView.clearText();
        outputView.setEmptyHint("运行后会在这里显示每个样例的标准输出。");
    }

    private void installDocumentTracking() {
        DocumentListener listener = new SimpleDocumentListener(() -> scheduleSave());
        referenceEditor.addDocumentListener(listener);
        trackCodeEditor(codeEditor);
        samplePanel.setOnChange(this::scheduleSave);
    }

    private void trackCodeEditor(CodeEditor editor) {
        editor.addDocumentListener(new SimpleDocumentListener(() -> scheduleSave()));
        editor.addDocumentListener(new SimpleDocumentListener(() -> {
            // 行号已经变化，旧断点不再可靠；首版直接清空，避免断点悄悄跑到别的行。
            if (!isDebugMode() && !breakpoints.isEmpty()) {
                breakpoints.clear();
            }
        }));
        editor.addDocumentListener(new SimpleDocumentListener(() -> {
            // 手动检查模式：代码一改，旧结果就不可靠了；清掉波浪线，等用户再次点“编译检查”。
            syntaxChecker.cancel();
            if (!editor.diagnostics().isEmpty()) {
                editor.setDiagnostics(List.of());
            }
            if (mode == Mode.IDLE) {
                String status = statusLabel.getText();
                if (status.startsWith("发现") || status.startsWith("未发现")
                        || status.startsWith("正在检查")) {
                    setStatus("已修改，未检查", Theme.FAINT);
                }
            }
        }));
    }

    private void scheduleSave() {
        if (saveTimer != null) {
            saveTimer.restart();
        }
    }

    private void saveNow() {
        saveTimer.stop();
        try {
            workspace.save(referenceEditor.getText(), codeEditor.getText(),
                    samplePanel.contents(), samplePanel.expectedContents(), referenceLocked);
            saveErrorReported = false;
        } catch (IOException e) {
            if (!saveErrorReported) {
                saveErrorReported = true;
                String message = "保存失败：" + e.getMessage();
                debugView.appendError(message + "\n");
                setStatus("保存失败", Theme.RED);
            }
        }
    }

    private void bindShortcuts() {
        bindKey(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, java.awt.event.InputEvent.CTRL_DOWN_MASK),
                "run-all", e -> runAll());
        bindKey(KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0),
                "stop-run", e -> stopActiveSession());
        bindKey(KeyStroke.getKeyStroke(KeyEvent.VK_L, java.awt.event.InputEvent.CTRL_DOWN_MASK),
                "toggle-lock", e -> toggleReferenceLock());
        bindKey(KeyStroke.getKeyStroke(KeyEvent.VK_S,
                        java.awt.event.InputEvent.CTRL_DOWN_MASK
                                | java.awt.event.InputEvent.SHIFT_DOWN_MASK),
                "save-code-as", e -> saveCodeAs());
        bindKey(KeyStroke.getKeyStroke(KeyEvent.VK_F5, 0),
                "debug-start-or-continue", e -> startOrContinueDebug());
        bindKey(KeyStroke.getKeyStroke(KeyEvent.VK_F9, 0),
                "toggle-breakpoint", e -> toggleBreakpointAtCaret());
        bindKey(KeyStroke.getKeyStroke(KeyEvent.VK_F10, 0),
                "debug-step-over", e -> resumeDebug(DebugSession.Command.NEXT));
        bindKey(KeyStroke.getKeyStroke(KeyEvent.VK_F11, 0),
                "debug-step-into", e -> resumeDebug(DebugSession.Command.STEP));
        bindKey(KeyStroke.getKeyStroke(KeyEvent.VK_F11, java.awt.event.InputEvent.SHIFT_DOWN_MASK),
                "debug-step-out", e -> resumeDebug(DebugSession.Command.FINISH));
    }

    private void bindKey(KeyStroke stroke, String name, java.util.function.Consumer<ActionEvent> action) {
        getRootPane().getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).put(stroke, name);
        getRootPane().getActionMap().put(name, new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent e) {
                action.accept(e);
            }
        });
    }

    private void toggleReferenceLock() {
        applyReferenceLock(!referenceLocked, true);
    }

    private void applyReferenceLock(boolean locked, boolean save) {
        referenceLocked = locked;
        referenceEditor.setEditable(!locked);
        lockHint.setText(locked ? "已锁定" : "可编辑");
        lockHint.setForeground(locked ? Theme.AMBER : Theme.MUTED);
        Color lockColor = locked ? Theme.AMBER : Theme.MUTED;
        lockButton.setIcon(locked ? Icons.lock(lockColor, 16) : Icons.unlock(lockColor, 16));
        lockButton.setPalette(locked ? Theme.ACCENT_DARK : TRANSPARENT, lockColor);
        lockButton.setToolTipText(locked
                ? "参考代码已锁定，点击解锁（Ctrl+L）"
                : "锁定参考代码，防止误改（Ctrl+L）");
        if (save) {
            saveNow();
        }
    }

    private void showTemplateMenu() {
        List<TemplateStore.Template> available;
        try {
            available = templates.load();
        } catch (IOException e) {
            String message = errorText(e);
            appendRunnerLog("读取参考模板失败：" + message, Runner.Level.ERROR);
            setStatus("模板读取失败", Theme.RED);
            return;
        }

        activeTemplateMenu = new TemplateMenu(available, new TemplateMenu.Actions() {
            @Override
            public void open(TemplateStore.Template template) {
                openTemplate(template);
            }

            @Override
            public void saveCurrent() {
                saveReferenceAsTemplate();
            }

            @Override
            public void delete(TemplateStore.Template template) {
                deleteTemplate(template);
            }
        });
        int x = Math.min(0,
                templateButton.getWidth() - activeTemplateMenu.getPreferredSize().width);
        activeTemplateMenu.show(templateButton, x, templateButton.getHeight() + 2);
    }

    private void openTemplate(TemplateStore.Template template) {
        referenceEditor.replaceTextKeepingUndo(template.content());
        referenceEditor.requestFocusInEditor();
        lastTemplateName = template.name();
        appendRunnerLog("已打开模板「" + template.name() + "」", Runner.Level.SUCCESS);
        setStatus("已打开模板", Theme.ACCENT);
    }

    private void saveReferenceAsTemplate() {
        String content = referenceEditor.getText();
        if (content.isBlank()) {
            appendRunnerLog("当前参考代码为空，未保存模板。", Runner.Level.WARN);
            setStatus("参考为空", Theme.AMBER);
            return;
        }

        String raw = Dialogs.prompt(this, "保存参考为模板",
                "给这份参考代码起一个名字。\n模板保存在 data/templates，同名时可以先确认覆盖。",
                lastTemplateName == null ? "" : lastTemplateName, "保存",
                text -> TemplateStore.validateName(TemplateStore.normalizeName(text)));
        if (raw == null) {
            return;
        }
        String name = TemplateStore.normalizeName(raw);
        if (templates.exists(name) && !Dialogs.confirm(this, "覆盖模板",
                "模板「" + name + "」已经存在。\n要继续覆盖吗？", "覆盖")) {
            return;
        }
        try {
            templates.save(name, content);
            lastTemplateName = name;
            appendRunnerLog("参考代码已保存为模板「" + name + "」", Runner.Level.SUCCESS);
            setStatus("模板已保存", Theme.GREEN);
        } catch (IOException | IllegalArgumentException e) {
            appendRunnerLog("保存模板失败：" + errorText(e), Runner.Level.ERROR);
            setStatus("模板保存失败", Theme.RED);
        }
    }

    private void deleteTemplate(TemplateStore.Template template) {
        if (!Dialogs.confirm(this, "删除模板",
                "确定删除模板「" + template.name() + "」吗？\n删除后无法恢复。", "删除")) {
            return;
        }
        try {
            templates.delete(template.name());
            appendRunnerLog("已删除模板「" + template.name() + "」", Runner.Level.MUTED);
            setStatus("已删除模板", Theme.AMBER);
        } catch (IOException | IllegalArgumentException e) {
            appendRunnerLog("删除模板失败：" + errorText(e), Runner.Level.ERROR);
            setStatus("模板删除失败", Theme.RED);
        }
    }

    private static String errorText(Exception error) {
        String message = error.getMessage();
        return message == null || message.isBlank()
                ? error.getClass().getSimpleName() : message;
    }

    private void updateSampleControls() {
        boolean busy = mode != Mode.IDLE;
        addSampleButton.setEnabled(!busy);
        removeSampleButton.setEnabled(!busy && samplePanel.sampleCount() > 1);
        clearSamplesButton.setEnabled(!busy);
    }

    /** 所有“哪些按钮能点、哪些区域只读”的规则集中在这里。 */
    private void applySessionUi() {
        boolean idle = mode == Mode.IDLE;
        boolean normalRunning = mode == Mode.RUNNING;
        boolean debugBusy = isDebugMode();

        runButton.setEnabled(idle);
        stopButton.setVisible(normalRunning);
        stopButton.setEnabled(normalRunning);
        if (normalRunning) {
            stopButton.setPalette(TRANSPARENT, Theme.RED);
            stopButton.setIcon(Icons.stop(Theme.RED, 11));
        } else {
            stopButton.setPalette(TRANSPARENT, Theme.MUTED);
            stopButton.setIcon(Icons.stop(Theme.MUTED, 11));
        }

        addSampleButton.setEnabled(idle);
        removeSampleButton.setEnabled(idle && samplePanel.sampleCount() > 1);
        clearSamplesButton.setEnabled(idle);
        checkButton.setEnabled(idle);
        formatButton.setEnabled(idle);
        samplePanel.setEditable(idle);
        codeEditor.setEditable(!debugBusy);

        DebugPanel.Phase phase;
        switch (mode) {
            case IDLE -> phase = DebugPanel.Phase.IDLE;
            case RUNNING -> phase = DebugPanel.Phase.BUSY_OTHER;
            case DEBUG_STARTING -> phase = DebugPanel.Phase.STARTING;
            case DEBUG_RUNNING -> phase = DebugPanel.Phase.RUNNING;
            case DEBUG_PAUSED -> phase = DebugPanel.Phase.PAUSED;
            case DEBUG_STOPPING -> phase = DebugPanel.Phase.STOPPING;
            default -> phase = DebugPanel.Phase.IDLE;
        }
        debugPanel.applyPhase(phase);
        debugPanel.setBreakpointsEnabled(idle);
        relayoutRunHeader();
    }

    private void relayoutRunHeader() {
        if (stopButton.getParent() != null) {
            stopButton.getParent().revalidate();
            stopButton.getParent().repaint();
        }
    }

    private void checkSyntaxNow() {
        if (mode != Mode.IDLE) {
            return;
        }
        String code = codeEditor.getText();
        if (code.isBlank()) {
            codeEditor.setDiagnostics(List.of());
            setStatus("没有代码可检查", Theme.AMBER);
            return;
        }
        if (Runner.findGpp() == null) {
            codeEditor.setDiagnostics(List.of());
            setStatus("未找到 g++，无法检查", Theme.RED);
            return;
        }
        codeEditor.setDiagnostics(List.of());
        setStatus("正在检查编译错误…", Theme.ACCENT);
        syntaxChecker.checkNow(code);
    }

    private void formatCode() {
        if (mode != Mode.IDLE) {
            return;
        }
        String code = codeEditor.getText();
        if (code.isBlank()) {
            setStatus("没有代码", Theme.AMBER);
            codeEditor.requestFocusInEditor();
            return;
        }
        String formatted = CppFormatter.format(code);
        if (formatted.equals(code)) {
            setStatus("格式已经整齐", Theme.MUTED);
            codeEditor.requestFocusInEditor();
            return;
        }
        // 整理不改变行数，断点可以按行号原样保留。
        Set<Integer> breakpointSnapshot = breakpoints.snapshot();
        codeEditor.applyFormatted(formatted);
        for (Integer line : breakpointSnapshot) {
            breakpoints.add(line);
        }
        setStatus("已整理格式", Theme.GREEN);
        codeEditor.requestFocusInEditor();
    }

    void runAll() {
        if (mode != Mode.IDLE) {
            return;
        }
        String code = codeEditor.getText();
        if (code.isBlank()) {
            debugView.appendWarn("\n当前没有代码，无法运行。\n");
            setStatus("没有代码", Theme.AMBER);
            codeEditor.requestFocusInEditor();
            return;
        }

        List<String> samples = samplePanel.contents();
        List<String> expectedOutputs = samplePanel.expectedContents();
        mode = Mode.RUNNING;
        applySessionUi();
        debugPanel.showLog();
        setStatus("运行中", Theme.ACCENT);

        debugView.clearText();
        outputView.clearText();
        saveNow();

        Runner.Listener listener = new Runner.Listener() {
            @Override
            public void log(String message, Runner.Level level) {
                SwingUtilities.invokeLater(() -> appendRunnerLog(message, level));
            }

            @Override
            public void sampleDone(Runner.SampleOutcome outcome) {
                int index = outcome.index - 1;
                String expected = index >= 0 && index < expectedOutputs.size()
                        ? expectedOutputs.get(index) : "";
                SwingUtilities.invokeLater(() -> appendSampleOutcome(outcome, expected));
            }

            @Override
            public void finished(Runner.Summary summary) {
                SwingUtilities.invokeLater(() -> handleRunnerFinished(summary));
            }
        };
        runner = new Runner(workspace, code, samples, listener);
        runner.start();
    }

    private void stopRun() {
        Runner current = runner;
        if (mode != Mode.RUNNING || current == null) {
            return;
        }
        current.stop();
        stopButton.setEnabled(false);
        stopButton.setIcon(Icons.stop(Theme.FAINT, 11));
        setStatus("正在停止", Theme.AMBER);
    }

    /** Esc 和旧的 stop-run 动作统一入口：按当前会话决定停普通运行还是调试。 */
    private void stopActiveSession() {
        if (mode == Mode.RUNNING) {
            stopRun();
        } else if (isDebugMode()) {
            stopDebug();
        }
    }

    private void startOrContinueDebug() {
        if (mode == Mode.DEBUG_PAUSED) {
            resumeDebug(DebugSession.Command.CONTINUE);
        } else if (mode == Mode.IDLE) {
            startDebug();
        }
    }

    private void startDebug() {
        if (mode != Mode.IDLE) {
            return;
        }
        String code = codeEditor.getText();
        if (code.isBlank()) {
            debugView.appendWarn("\n当前没有代码，无法调试。\n");
            debugPanel.showLog();
            setStatus("没有代码", Theme.AMBER);
            codeEditor.requestFocusInEditor();
            return;
        }

        saveNow();
        int sampleIndex = samplePanel.currentSampleIndex() + 1;
        String sample = samplePanel.currentSampleContent();
        Set<Integer> breakpointSnapshot = breakpoints.snapshot();
        int generation = ++debugGeneration;

        debugView.clearText();
        debugView.appendMuted("调试会话 · 使用样例 " + sampleIndex
                + " · 断点 " + breakpointSnapshot.size() + " 个\n\n");
        outputView.clearText();
        outputView.appendHeading("调试输出 · 样例 " + sampleIndex + "\n");
        outputView.appendMeta("stdout / stderr 在暂停或调试结束时刷新。\n\n");

        mode = Mode.DEBUG_STARTING;
        codeEditor.setExecutionLine(null);
        debugPanel.showLog();
        debugPanel.setVariables(List.of(), "正在准备调试…");
        setStatus("准备调试", Theme.ACCENT);
        applySessionUi();

        DebugSession.Listener listener = new DebugSession.Listener() {
            @Override
            public void log(String message, Runner.Level level) {
                SwingUtilities.invokeLater(() -> {
                    if (generation == debugGeneration) {
                        appendRunnerLog(message, level);
                    }
                });
            }

            @Override
            public void running(String message) {
                SwingUtilities.invokeLater(() -> {
                    if (generation == debugGeneration) {
                        handleDebugRunning(message);
                    }
                });
            }

            @Override
            public void paused(DebugSession.StopInfo info,
                               List<DebugSession.Variable> variables) {
                SwingUtilities.invokeLater(() -> {
                    if (generation == debugGeneration) {
                        handleDebugPaused(info, variables);
                    }
                });
            }

            @Override
            public void output(String stdout, String stderr) {
                SwingUtilities.invokeLater(() -> {
                    if (generation == debugGeneration) {
                        appendDebugOutput(stdout, stderr);
                    }
                });
            }

            @Override
            public void finished(DebugSession.Summary summary) {
                SwingUtilities.invokeLater(() -> {
                    if (generation == debugGeneration) {
                        handleDebugFinished(summary);
                    }
                });
            }
        };

        debugSession = new DebugSession(workspace, code, sample, breakpointSnapshot, listener);
        debugSession.start();
    }

    private void resumeDebug(DebugSession.Command command) {
        if (mode != Mode.DEBUG_PAUSED || debugSession == null) {
            return;
        }
        DebugSession session = debugSession;
        mode = Mode.DEBUG_RUNNING;
        codeEditor.setExecutionLine(null);
        debugPanel.setVariables(List.of(), "程序运行中…");
        debugPanel.showVariables();
        setStatus("调试运行中", Theme.ACCENT);
        applySessionUi();
        switch (command) {
            case CONTINUE -> session.continueRun();
            case NEXT -> session.stepOver();
            case STEP -> session.stepInto();
            case FINISH -> session.stepOut();
            default -> {
            }
        }
    }

    private void stopDebug() {
        if (!isDebugMode()) {
            return;
        }
        mode = Mode.DEBUG_STOPPING;
        setStatus("正在停止调试", Theme.AMBER);
        applySessionUi();
        DebugSession session = debugSession;
        if (session != null) {
            session.stop();
        } else {
            mode = Mode.IDLE;
            applySessionUi();
        }
    }

    private void handleDebugRunning(String message) {
        if (mode == Mode.IDLE || mode == Mode.DEBUG_STOPPING) {
            return;
        }
        mode = Mode.DEBUG_RUNNING;
        codeEditor.setExecutionLine(null);
        debugPanel.setVariables(List.of(), "程序运行中…");
        debugPanel.showVariables();
        setStatus(message == null || message.isBlank() ? "调试运行中" : message,
                Theme.ACCENT);
        applySessionUi();
    }

    private void handleDebugPaused(DebugSession.StopInfo info,
                                   List<DebugSession.Variable> variables) {
        if (mode == Mode.IDLE || mode == Mode.DEBUG_STOPPING) {
            return;
        }
        mode = Mode.DEBUG_PAUSED;
        if (info != null && info.isMainSource()) {
            codeEditor.setExecutionLine(info.line);
            codeEditor.scrollToLine(info.line);
        } else {
            codeEditor.setExecutionLine(null);
        }
        debugPanel.setVariables(variables, "当前作用域没有可显示的变量");
        debugPanel.showVariables();
        String location = info == null ? "已暂停"
                : info.isMainSource() ? "已暂停 · 第 " + info.line + " 行"
                : "已暂停 · " + info.function + "()";
        setStatus(location, Theme.ACCENT);
        applySessionUi();
    }

    private void appendDebugOutput(String stdout, String stderr) {
        if (stdout != null && !stdout.isEmpty()) {
            outputView.appendCode(ensureTrailingNewline(stdout));
        }
        if (stderr != null && !stderr.isEmpty()) {
            outputView.appendError(ensureTrailingNewline(stderr));
        }
    }

    private void handleDebugFinished(DebugSession.Summary summary) {
        debugSession = null;
        mode = Mode.IDLE;
        codeEditor.setExecutionLine(null);
        debugPanel.setVariables(List.of(), "开始调试并暂停后，这里会显示变量");
        debugPanel.showLog();
        applySessionUi();

        String duration = String.format(Locale.ROOT, "%.2f s", summary.millis / 1000.0);
        switch (summary.reason) {
            case SUCCESS -> {
                if (summary.exitCode == 0) {
                    debugView.appendSuccess("\n调试结束 · 退出码 0 · " + duration + "\n");
                    setStatus("调试完成", Theme.GREEN);
                } else {
                    debugView.appendWarn("\n调试结束 · 退出码 " + summary.exitCode
                            + " · " + duration + "\n");
                    setStatus("调试结束 · 退出码 " + summary.exitCode, Theme.AMBER);
                    outputView.appendWarn("\n程序退出码为 " + summary.exitCode + "。\n");
                }
            }
            case COMPILE_ERROR -> {
                debugView.appendError("\n调试编译未通过，程序未启动。\n");
                setStatus("调试编译失败", Theme.RED);
                outputView.clearText();
                outputView.appendError("调试编译失败\n");
                outputView.appendMuted("请查看「调试 · 日志」中的编译错误，修改代码后再试。\n");
            }
            case STOPPED -> {
                debugView.appendWarn("\n调试已停止 · " + duration + "\n");
                setStatus("已停止", Theme.AMBER);
            }
            case ERROR -> {
                String message = summary.message == null || summary.message.isBlank()
                        ? "未知错误" : summary.message;
                debugView.appendError("\n调试失败：" + message + "\n");
                setStatus("调试失败", Theme.RED);
                outputView.appendError("\n调试失败：" + message + "\n");
            }
        }
        outputView.appendSeparator();
    }

    private void toggleBreakpointAtCaret() {
        if (mode != Mode.IDLE) {
            return;
        }
        if (codeEditor.getText().isBlank()) {
            setStatus("没有代码", Theme.AMBER);
            codeEditor.requestFocusInEditor();
            return;
        }
        int line = codeEditor.getCaretLine();
        boolean added = breakpoints.toggle(line);
        setStatus((added ? "断点 · 第 " : "取消断点 · 第 ") + line + " 行",
                added ? Theme.ACCENT : Theme.MUTED);
    }

    private void refreshBreakpointHighlights() {
        codeEditor.setBreakpointLines(breakpoints.lines());
    }

    private void appendRunnerLog(String message, Runner.Level level) {
        if (message == null) {
            return;
        }
        debugView.appendMeta(LocalTime.now().format(TIME_FORMAT) + "  ");
        String text = message.endsWith("\n") ? message : message + "\n";
        switch (level) {
            case SUCCESS -> debugView.appendSuccess(text);
            case WARN -> debugView.appendWarn(text);
            case ERROR -> debugView.appendError(text);
            case MUTED -> debugView.appendMuted(text);
            default -> debugView.appendNormal(text);
        }
    }

    private void appendSampleOutcome(Runner.SampleOutcome outcome, String expected) {
        boolean hasExpected = OutputVerifier.hasExpected(expected);
        boolean accepted = OutputVerifier.accepted(expected, outcome.stdout,
                outcome.exitCode, outcome.timedOut, outcome.stopped, outcome.truncated);
        outputView.appendHeading("样例 " + outcome.index);
        if (accepted) {
            outputView.appendSuccess("  AC");
        } else if (hasExpected && !outcome.stopped) {
            outputView.appendError("  WA");
        }
        StringBuilder meta = new StringBuilder();
        meta.append("  ").append(outcome.millis).append(" ms");
        if (outcome.stopped) {
            meta.append(" · 已停止");
        } else if (outcome.timedOut) {
            meta.append(" · 超时");
        } else {
            meta.append(" · 退出码 ").append(outcome.exitCode);
        }
        outputView.appendMeta(meta + "\n");

        if (accepted) {
            // 判对时只显示绿色 AC，不再把实际输出铺在下面。
            outputView.appendSeparator();
            return;
        }

        if (outcome.stopped) {
            outputView.appendWarn("运行已停止，以下为已产生的输出。\n");
        }
        if (outcome.timedOut) {
            outputView.appendError("运行超过 " + Runner.timeoutSeconds()
                    + " 秒，进程已终止。\n");
        }

        if (!outcome.stdout.isEmpty()) {
            outputView.appendCode(ensureTrailingNewline(outcome.stdout));
        } else if (outcome.stderr.isEmpty()) {
            outputView.appendMuted("（无输出）\n");
        }

        if (!outcome.stderr.isEmpty()) {
            outputView.appendError("stderr:\n");
            outputView.appendError(ensureTrailingNewline(outcome.stderr));
        }
        if (!outcome.stopped && !outcome.timedOut && outcome.exitCode != 0) {
            outputView.appendError("进程退出码：" + outcome.exitCode + "\n");
        }
        if (outcome.truncated) {
            outputView.appendWarn("输出过长，只保留前 256 KB。\n");
        }
        outputView.appendSeparator();
    }

    private void handleRunnerFinished(Runner.Summary summary) {
        runner = null;
        mode = Mode.IDLE;
        applySessionUi();

        String duration = String.format(Locale.ROOT, "%.2f s", summary.millis / 1000.0);
        switch (summary.reason) {
            case SUCCESS -> {
                if (summary.failed == 0) {
                    debugView.appendSuccess("\n全部完成 · " + summary.total + " 个样例 · "
                            + duration + "\n");
                    setStatus("完成 · " + summary.total + " 个样例", Theme.GREEN);
                } else {
                    debugView.appendWarn("\n运行结束 · " + (summary.total - summary.failed)
                            + "/" + summary.total + " 个样例正常 · " + duration + "\n");
                    setStatus("完成 · " + summary.failed + " 个异常", Theme.AMBER);
                    outputView.appendWarn("部分样例运行异常，请检查上方的输出和退出码。\n");
                }
            }
            case COMPILE_ERROR -> {
                debugView.appendError("\n编译未通过，样例未运行。\n");
                setStatus("编译失败", Theme.RED);
                outputView.clearText();
                outputView.appendError("编译失败\n");
                outputView.appendMuted("请查看「调试」栏中的编译错误，修改代码后再运行。\n");
            }
            case STOPPED -> {
                debugView.appendWarn("\n已停止 · 已完成 " + summary.completed + "/"
                        + summary.total + " 个样例。\n");
                setStatus("已停止", Theme.AMBER);
                if (summary.completed == 0) {
                    outputView.appendWarn("运行已停止，尚未产生样例输出。\n");
                }
            }
            case ERROR -> {
                String fatal = summary.fatalMessage == null || summary.fatalMessage.isBlank()
                        ? "未知错误" : summary.fatalMessage;
                debugView.appendError("\n运行失败：" + fatal + "\n");
                setStatus("运行失败", Theme.RED);
                outputView.appendError("\n运行失败：" + fatal + "\n");
                outputView.appendMuted("请查看「调试」栏中的详细信息。\n");
            }
        }
    }

    private void setStatus(String text, Color color) {
        statusLabel.setText(text);
        statusLabel.setIcon(UiComponents.dot(color));
        statusLabel.setForeground(color);
    }

    private void openDataFolder() {
        try {
            Desktop desktop = Desktop.getDesktop();
            if (desktop.isSupported(Desktop.Action.OPEN)) {
                desktop.open(workspace.dataDir().toFile());
            } else {
                debugView.appendWarn("系统不支持直接打开文件夹：" + workspace.dataDir() + "\n");
            }
        } catch (Exception e) {
            debugView.appendError("无法打开数据目录：" + e.getMessage() + "\n");
        }
    }

    private void saveCodeAs() {
        JFileChooser chooser = new JFileChooser(lastSaveDirectory);
        chooser.setDialogTitle("代码另存为");
        chooser.setApproveButtonText("保存");
        chooser.setAcceptAllFileFilterUsed(true);
        chooser.setFileFilter(new FileNameExtensionFilter(
                "C++ 源文件 (*.cpp, *.cc, *.cxx)", "cpp", "cc", "cxx"));
        chooser.setSelectedFile(new File(lastSaveDirectory, "solution.cpp"));
        if (chooser.showSaveDialog(this) != JFileChooser.APPROVE_OPTION) {
            return;
        }

        File target = chooser.getSelectedFile();
        if (target == null) {
            return;
        }
        if (target.getName().lastIndexOf('.') < 0) {
            target = new File(target.getParentFile(), target.getName() + ".cpp");
        }
        if (target.exists()) {
            int choice = JOptionPane.showConfirmDialog(this,
                    "文件已存在：\n" + target.getAbsolutePath() + "\n要覆盖吗？",
                    "代码另存为", JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE);
            if (choice != JOptionPane.YES_OPTION) {
                return;
            }
        }

        try {
            Files.writeString(target.toPath(), codeEditor.getText(), StandardCharsets.UTF_8);
            lastSaveDirectory = target.getParentFile();
            debugView.appendMeta(LocalTime.now().format(TIME_FORMAT) + "  ");
            debugView.appendSuccess("代码已另存为：" + target.getAbsolutePath() + "\n");
        } catch (IOException e) {
            JOptionPane.showMessageDialog(this,
                    "保存失败：\n" + e.getMessage(),
                    "代码另存为", JOptionPane.ERROR_MESSAGE);
        }
    }

    private void closeApplication() {
        debugGeneration++;
        syntaxChecker.close();
        if (activeTemplateMenu != null) {
            activeTemplateMenu.setVisible(false);
        }
        Runner current = runner;
        if (current != null) {
            current.stop();
        }
        DebugSession debugging = debugSession;
        if (debugging != null) {
            debugging.shutdown();
        }
        saveNow();
        dispose();
        System.exit(0);
    }

    private static String ensureTrailingNewline(String text) {
        return text.endsWith("\n") ? text : text + "\n";
    }

    /** 只关心“内容变了”的 DocumentListener。 */
    private static final class SimpleDocumentListener implements DocumentListener {
        private final Runnable action;

        SimpleDocumentListener(Runnable action) {
            this.action = action;
        }

        @Override
        public void insertUpdate(DocumentEvent e) {
            action.run();
        }

        @Override
        public void removeUpdate(DocumentEvent e) {
            action.run();
        }

        @Override
        public void changedUpdate(DocumentEvent e) {
            // 语法着色会设置字符属性并触发 changedUpdate；这不是文本变化，不应触发自动保存。
        }
    }
}
