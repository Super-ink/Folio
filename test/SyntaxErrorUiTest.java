import javax.imageio.ImageIO;
import javax.swing.AbstractButton;
import javax.swing.JLabel;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import java.awt.Graphics2D;
import java.awt.event.MouseEvent;
import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;
import java.io.File;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;

/** 开发期用：验证“编译检查”按钮会产生语法错误波浪线，且不再自动检查。 */
public final class SyntaxErrorUiTest {
    private SyntaxErrorUiTest() {
    }

    public static void main(String[] args) {
        int exit = 0;
        try {
            run();
            System.out.println("SyntaxErrorUiTest: ALL PASSED");
        } catch (Throwable error) {
            error.printStackTrace();
            exit = 1;
        } finally {
            System.exit(exit);
        }
    }

    private static void run() throws Exception {
        Path data = Paths.get("build", "syntax-error-ui-data");
        deleteTree(data);
        Workspace workspace = new Workspace(data);
        String invalid = """
                #include <iostream>

                int main() {
                    int x = ;
                    std::cout << x << std::endl;
                    return 0;
                }
                """;
        String valid = """
                #include <iostream>

                int main() {
                    int x = 1;
                    std::cout << x << std::endl;
                    return 0;
                }
                """;
        workspace.save("", invalid, new ArrayList<>(List.of("")), false);

        MainFrame[] holder = new MainFrame[1];
        SwingUtilities.invokeAndWait(() -> {
            try {
                UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName());
                Theme.initDefaults();
                MainFrame frame = new MainFrame(workspace);
                frame.setSize(1440, 900);
                frame.setLocation(30, 30);
                holder[0] = frame;
                frame.showFrame();
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        });
        MainFrame frame = holder[0];
        CodeEditor editor = (CodeEditor) field(frame, "codeEditor");
        AbstractButton checkButton = (AbstractButton) field(frame, "checkButton");
        JLabel status = (JLabel) field(frame, "statusLabel");
        try {
            Thread.sleep(1500);
            check(editor.diagnostics().isEmpty(),
                    "syntax errors must not be checked automatically");

            SwingUtilities.invokeAndWait(() -> checkButton.doClick(0));
            List<CppDiagnostic> diagnostics = waitForDiagnostics(editor, true);
            check(!diagnostics.isEmpty(), "invalid code should produce diagnostics");
            CppDiagnostic first = diagnostics.get(0);
            check(first.line() == 4, "error should be reported on line 4: " + first.line());
            check(!first.message().isBlank(), "diagnostic message should not be blank");

            String tooltip = tooltipAt(editor, first.startOffset());
            check(tooltip != null && tooltip.contains("语法错误"),
                    "hover tooltip should describe the error: " + tooltip);
            Thread.sleep(350);
            capture(frame, "build/ui-syntax-error.png");

            SwingUtilities.invokeAndWait(() ->
                    editor.getTextArea().setText(valid));
            check(editor.diagnostics().isEmpty(),
                    "editing should clear stale diagnostics immediately");
            SwingUtilities.invokeAndWait(() -> checkButton.doClick(0));
            waitForStatus(status, "未发现编译错误");
            check(editor.diagnostics().isEmpty(),
                    "valid code should finish with no diagnostics");
            capture(frame, "build/ui-syntax-ok.png");
        } finally {
            SwingUtilities.invokeAndWait(frame::dispose);
        }
    }

    private static List<CppDiagnostic> waitForDiagnostics(CodeEditor editor, boolean nonEmpty)
            throws Exception {
        long deadline = System.currentTimeMillis() + 20_000;
        while (System.currentTimeMillis() < deadline) {
            List<CppDiagnostic> diagnostics = editor.diagnostics();
            if (nonEmpty == !diagnostics.isEmpty()) {
                return diagnostics;
            }
            Thread.sleep(100);
        }
        throw new AssertionError("FAILED: timed out waiting for diagnostics, nonEmpty=" + nonEmpty);
    }

    private static void waitForStatus(JLabel status, String prefix) throws Exception {
        long deadline = System.currentTimeMillis() + 20_000;
        while (System.currentTimeMillis() < deadline) {
            if (status.getText().startsWith(prefix)) {
                return;
            }
            Thread.sleep(100);
        }
        throw new AssertionError("FAILED: timed out waiting for status " + prefix
                + ", got " + status.getText());
    }

    private static String tooltipAt(CodeEditor editor, int offset) throws Exception {
        String[] result = new String[1];
        SwingUtilities.invokeAndWait(() -> {
            try {
                Rectangle2D rect = editor.getTextArea().modelToView2D(offset);
                if (rect == null) {
                    return;
                }
                MouseEvent event = new MouseEvent(editor.getTextArea(),
                        MouseEvent.MOUSE_MOVED, System.currentTimeMillis(), 0,
                        (int) Math.round(rect.getCenterX()), (int) Math.round(rect.getCenterY()),
                        0, false);
                result[0] = editor.getTextArea().getToolTipText(event);
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        });
        return result[0];
    }

    private static void capture(MainFrame frame, String file) throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            try {
                java.awt.Container content = frame.getContentPane();
                BufferedImage image = new BufferedImage(content.getWidth(), content.getHeight(),
                        BufferedImage.TYPE_INT_ARGB);
                Graphics2D g = image.createGraphics();
                content.printAll(g);
                g.dispose();
                ImageIO.write(image, "png", new File(file));
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        });
    }

    private static Object field(Object target, String name) {
        Class<?> type = target.getClass();
        while (type != null) {
            try {
                Field field = type.getDeclaredField(name);
                field.setAccessible(true);
                return field.get(target);
            } catch (NoSuchFieldException e) {
                type = type.getSuperclass();
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        }
        throw new RuntimeException("missing field " + name);
    }

    private static void check(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError("FAILED: " + message);
        }
    }

    private static void deleteTree(Path path) throws Exception {
        if (!Files.exists(path)) {
            return;
        }
        try (var stream = Files.walk(path)) {
            stream.sorted((a, b) -> b.getNameCount() - a.getNameCount())
                    .forEach(p -> {
                        try {
                            Files.deleteIfExists(p);
                        } catch (Exception ignored) {
                        }
                    });
        }
    }
}
