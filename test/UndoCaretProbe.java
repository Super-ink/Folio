import javax.imageio.ImageIO;
import javax.swing.JFrame;
import javax.swing.JTextPane;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.text.Caret;
import javax.swing.text.DefaultCaret;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.Robot;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;
import java.io.FileOutputStream;
import java.io.PrintStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.concurrent.atomic.AtomicLong;

/** 开发期诊断：真实按键、事件顺序、caret 状态和逐帧截图。 */
public final class UndoCaretProbe {
    private static final AtomicLong SEQUENCE = new AtomicLong();
    private static PrintStream log;
    private static JFrame frame;
    private static CodeEditor editor;
    private static Robot robot;
    private static Path output;
    private static int captureIndex;

    private UndoCaretProbe() {
    }

    public static void main(String[] args) throws Exception {
        String variant = args.length > 0 ? args[0] : "probe";
        int rounds = args.length > 1 ? Integer.parseInt(args[1]) : 8;
        output = Path.of("build", "undo-probe-" + variant);
        Files.createDirectories(output);
        log = new PrintStream(new FileOutputStream(output.resolve("trace.log").toFile()), true,
                "UTF-8");
        Thread.setDefaultUncaughtExceptionHandler((thread, error) -> {
            log("UNCAUGHT thread=" + thread.getName() + " " + error);
            error.printStackTrace(log);
        });
        log("start " + LocalDateTime.now() + " java=" + System.getProperty("java.version"));
        robot = new Robot();
        SwingUtilities.invokeAndWait(() -> {
            try {
                UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName());
                Theme.initDefaults();
                if (variant.startsWith("mainframe")) {
                    Workspace workspace = new Workspace(output.resolve("workspace"));
                    MainFrame mainFrame = new MainFrame(workspace);
                    java.lang.reflect.Field field = MainFrame.class.getDeclaredField("codeEditor");
                    field.setAccessible(true);
                    editor = (CodeEditor) field.get(mainFrame);
                    frame = mainFrame;
                    frame.setAlwaysOnTop(true);
                    installTraceListeners(editor.getTextArea());
                    mainFrame.showFrame();
                } else {
                    editor = new CodeEditor("", false, 14);
                    editor.enableAutoPairs();
                    if (!variant.contains("no-syntax")) {
                        editor.enableSyntaxColors();
                    }
                    editor.enableSelectionOccurrences();
                    editor.enableBraceGuides();
                    editor.installSafeCaretKeys();
                    frame = new JFrame("Undo Caret Probe");
                    frame.setContentPane(editor);
                    frame.setSize(700, 500);
                    frame.setLocation(80, 80);
                    frame.setAlwaysOnTop(true);
                    installTraceListeners(editor.getTextArea());
                    frame.setVisible(true);
                }
                editor.requestFocusInEditor();
            } catch (Exception error) {
                throw new RuntimeException(error);
            }
        });
        robot.setAutoDelay(18);
        robot.setAutoWaitForIdle(true);
        Thread.sleep(800);
        clickEditor();
        for (int round = 1; round <= rounds; round++) {
            log("===== ROUND " + round + " =====");
            SwingUtilities.invokeAndWait(() -> {
                editor.setText("");
                editor.getTextArea().setCaretPosition(0);
            });
            Thread.sleep(150);
            clickEditor();
            for (int line = 1; line <= 5; line++) {
                key(KeyEvent.VK_1);
                if (line < 5) {
                    key(KeyEvent.VK_ENTER);
                }
                Thread.sleep(variant.contains("fast") ? 25 : 110);
            }
            state("typed round=" + round);
            capture("round-" + round + "-typed");
            for (int step = 1; step <= 10; step++) {
                log("SEND ctrl-z round=" + round + " step=" + step);
                robot.keyPress(KeyEvent.VK_CONTROL);
                robot.keyPress(KeyEvent.VK_Z);
                robot.keyRelease(KeyEvent.VK_Z);
                robot.keyRelease(KeyEvent.VK_CONTROL);
                Thread.sleep(variant.contains("fast") ? (step % 3 == 0 ? 35 : 8)
                        : (step % 3 == 0 ? 170 : 65));
                state("after ctrl-z round=" + round + " step=" + step);
                if (step == 2 || step == 4 || step == 6 || step == 8 || step == 10) {
                    capture("round-" + round + "-undo-" + step);
                }
            }
        }
        state("finished");
        SwingUtilities.invokeAndWait(() -> frame.dispose());
        log("done");
        System.exit(0);
    }

    private static void installTraceListeners(JTextPane area) {
        area.addCaretListener(event -> log("CARET dot=" + event.getDot()
                + " mark=" + event.getMark() + " " + quickState(area)));
        area.addPropertyChangeListener("caret", event -> log("PROPERTY caret old="
                + identity(event.getOldValue()) + " new=" + identity(event.getNewValue())
                + " " + quickState(area)));
        area.addPropertyChangeListener("editorKit", event -> log("PROPERTY editorKit old="
                + identity(event.getOldValue()) + " new=" + identity(event.getNewValue())));
        area.getDocument().addDocumentListener(new DocumentListener() {
            @Override
            public void insertUpdate(DocumentEvent event) {
                documentEvent("INSERT", event, area);
            }

            @Override
            public void removeUpdate(DocumentEvent event) {
                documentEvent("REMOVE", event, area);
            }

            @Override
            public void changedUpdate(DocumentEvent event) {
                documentEvent("CHANGE", event, area);
            }
        });
        area.getDocument().addUndoableEditListener(event -> log("UNDOABLE "
                + event.getEdit().getClass().getName() + " " + event.getEdit().getPresentationName()
                + " " + quickState(area)));
    }

    private static void documentEvent(String type, DocumentEvent event, JTextPane area) {
        log("DOCUMENT " + type + " offset=" + event.getOffset() + " length=" + event.getLength()
                + " " + quickState(area));
    }

    private static String quickState(JTextPane area) {
        Caret caret = area.getCaret();
        return "caret=" + identity(caret) + " dot=" + (caret == null ? -1 : caret.getDot())
                + " visible=" + (caret != null && caret.isVisible())
                + " active=" + (caret instanceof DefaultCaret defaultCaret && defaultCaret.isActive())
                + " focus=" + area.hasFocus() + " length=" + area.getDocument().getLength();
    }

    private static String identity(Object value) {
        return value == null ? "null" : value.getClass().getSimpleName() + "@"
                + Integer.toHexString(System.identityHashCode(value));
    }

    private static void clickEditor() throws Exception {
        int[] point = new int[2];
        SwingUtilities.invokeAndWait(() -> {
            editor.requestFocusInEditor();
            var location = editor.getTextArea().getLocationOnScreen();
            point[0] = location.x + 35;
            point[1] = location.y + 30;
        });
        robot.mouseMove(point[0], point[1]);
        robot.mousePress(InputEvent.BUTTON1_DOWN_MASK);
        robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
        Thread.sleep(100);
    }

    private static void key(int keyCode) {
        robot.keyPress(keyCode);
        robot.keyRelease(keyCode);
    }

    private static void state(String label) throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            JTextPane area = editor.getTextArea();
            String mapping;
            try {
                Rectangle2D rect = area.modelToView2D(area.getCaretPosition());
                mapping = rect == null ? "null" : rect.toString();
            } catch (Throwable error) {
                mapping = error.getClass().getName() + ": " + error.getMessage();
            }
            String view;
            try {
                view = identity(area.getUI().getRootView(area).getView(0));
            } catch (Throwable error) {
                view = error.toString();
            }
            log("STATE " + label + " " + quickState(area) + " mapping=" + mapping
                    + " view=" + view + " text=" + visible(editor.getText()));
        });
    }

    private static void capture(String name) throws Exception {
        int index = ++captureIndex;
        SwingUtilities.invokeAndWait(() -> {
            try {
                JTextPane area = editor.getTextArea();
                BufferedImage image = new BufferedImage(area.getWidth(), area.getHeight(),
                        BufferedImage.TYPE_INT_ARGB);
                Graphics2D graphics = image.createGraphics();
                area.printAll(graphics);
                graphics.dispose();
                ImageIO.write(image, "png", output.resolve(String.format("%02d-%s.png", index, name))
                        .toFile());
            } catch (Throwable error) {
                log("CAPTURE ERROR " + error);
                error.printStackTrace(log);
            }
        });
        Thread.sleep(310);
        state(name + " second-frame");
    }

    private static String visible(String text) {
        return text.replace("\\", "\\\\").replace("\r", "\\r").replace("\n", "\\n");
    }

    private static void log(String message) {
        long sequence = SEQUENCE.incrementAndGet();
        String line = String.format("%s %04d [%s] %s",
                DateTimeFormatter.ofPattern("HH:mm:ss.SSS").format(LocalDateTime.now()), sequence,
                Thread.currentThread().getName(), message);
        log.println(line);
        System.out.println(line);
    }
}
