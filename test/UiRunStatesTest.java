import javax.imageio.ImageIO;
import javax.swing.AbstractButton;
import javax.swing.Action;
import javax.swing.JLabel;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.File;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;

/** 开发期用：检查运行中、停止后和编译失败时界面是否正确。 */
public final class UiRunStatesTest {
    private UiRunStatesTest() {
    }

    public static void main(String[] args) throws Exception {
        Path data = Paths.get("build", "ui-state-data");
        deleteTree(data);
        Workspace workspace = new Workspace(data);
        String loopCode = """
                int main() {
                    volatile unsigned long long x = 0;
                    while (true) x++;
                }
                """;
        workspace.save("", loopCode, new ArrayList<>(List.of("")), false);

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
        RichView debugView = (RichView) field(frame, "debugView");
        RichView outputView = (RichView) field(frame, "outputView");
        CodeEditor codeEditor = (CodeEditor) field(frame, "codeEditor");
        AbstractButton stopButton = (AbstractButton) field(frame, "stopButton");
        JLabel statusLabel = (JLabel) field(frame, "statusLabel");
        Thread.sleep(600);

        SwingUtilities.invokeAndWait(frame::runAll);
        long deadline = System.currentTimeMillis() + 30000;
        while (System.currentTimeMillis() < deadline) {
            if (debugView.getText().contains("样例 1/1 运行中")) {
                break;
            }
            if (!frame.isBusy()) {
                break;
            }
            Thread.sleep(100);
        }
        check(frame.isBusy(), "run should still be in progress");
        check(stopButton.isVisible(), "stop button should be visible while running");
        Thread.sleep(250);
        capture(frame, "build/ui-running.png");

        SwingUtilities.invokeAndWait(() -> trigger(frame, "stop-run"));
        deadline = System.currentTimeMillis() + 10000;
        while (frame.isBusy() && System.currentTimeMillis() < deadline) {
            Thread.sleep(100);
        }
        check(!frame.isBusy(), "run should stop");
        Thread.sleep(400);
        check("已停止".equals(statusLabel.getText()), "status after stop: " + statusLabel.getText());
        check(outputView.getText().contains("停止"), "output should mention stop");
        check(!stopButton.isVisible(), "stop button should hide after finish");
        capture(frame, "build/ui-stopped.png");

        SwingUtilities.invokeAndWait(() -> {
            codeEditor.getTextArea().setText("int main() { this is broken }");
            frame.runAll();
        });
        deadline = System.currentTimeMillis() + 20000;
        while (frame.isBusy() && System.currentTimeMillis() < deadline) {
            Thread.sleep(100);
        }
        Thread.sleep(400);
        check("编译失败".equals(statusLabel.getText()),
                "status after compile error: " + statusLabel.getText());
        check(outputView.getText().contains("编译失败"), "output compile error");
        capture(frame, "build/ui-compile-error.png");

        SwingUtilities.invokeAndWait(frame::dispose);
        System.out.println("UiRunStatesTest: ALL PASSED");
        System.exit(0);
    }

    private static Object field(Object target, String name) {
        try {
            Field field = target.getClass().getDeclaredField(name);
            field.setAccessible(true);
            return field.get(target);
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    private static void trigger(MainFrame frame, String actionName) {
        Action action = frame.getRootPane().getActionMap().get(actionName);
        check(action != null, "missing action " + actionName);
        action.actionPerformed(new java.awt.event.ActionEvent(frame, 0, actionName));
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
