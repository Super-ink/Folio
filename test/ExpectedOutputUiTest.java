import javax.imageio.ImageIO;
import javax.swing.AbstractButton;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import javax.swing.text.AttributeSet;
import javax.swing.text.StyleConstants;
import javax.swing.text.StyledDocument;
import java.awt.Color;
import java.awt.Component;
import java.awt.Container;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.File;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;

/** 开发期用：验证预期输出编辑、AC 绿色提示和 WA 输出回显。 */
public final class ExpectedOutputUiTest {
    private ExpectedOutputUiTest() {
    }

    public static void main(String[] args) {
        int exit = 0;
        try {
            run();
            System.out.println("ExpectedOutputUiTest: ALL PASSED");
        } catch (Throwable error) {
            error.printStackTrace();
            exit = 1;
        } finally {
            System.exit(exit);
        }
    }

    private static void run() throws Exception {
        Path data = Paths.get("build", "expected-output-ui-data");
        deleteTree(data);
        Workspace workspace = new Workspace(data);
        String code = """
                #include <iostream>

                int main() {
                    int a = 0, b = 0;
                    std::cin >> a >> b;
                    std::cout << a + b << std::endl;
                    return 0;
                }
                """;
        workspace.save("", code, new ArrayList<>(List.of("3 5\n")),
                new ArrayList<>(List.of("8\n")), false);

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
        SamplePanel samplePanel = (SamplePanel) field(frame, "samplePanel");
        RichView outputView = (RichView) field(frame, "outputView");
        try {
            runAndWait(frame);
            String output = outputView.getText();
            check(output.contains("AC"), "correct output should show AC: " + output);
            check("AC".equals(styledTextAt(outputView, output.indexOf("AC"), 2)),
                    "output should contain AC token");
            check(Theme.GREEN.equals(foregroundAt(outputView, output.indexOf("AC"))),
                    "AC should be green");

            AbstractButton expectedTab = findButton(frame.getContentPane(), "预期输出");
            check(expectedTab != null, "expected-output mode tab should exist");
            SwingUtilities.invokeAndWait(expectedTab::doClick);
            check(samplePanel.isShowingExpected(), "clicking expected tab should switch editor mode");
            Thread.sleep(250);
            capture(frame, "build/ui-expected-ac.png");
            SwingUtilities.invokeAndWait(() -> {
                frame.setSize(1080, 680);
                frame.validate();
                frame.repaint();
            });
            Thread.sleep(300);
            capture(frame, "build/ui-expected-small.png");
            SwingUtilities.invokeAndWait(() -> {
                frame.setSize(1440, 900);
                frame.validate();
                frame.repaint();
            });
            Thread.sleep(250);

            CodeEditor expectedEditor = expectedEditor(samplePanel);
            SwingUtilities.invokeAndWait(() ->
                    expectedEditor.getTextArea().setText("9\n"));
            Thread.sleep(400);
            runAndWait(frame);
            output = outputView.getText();
            check(output.contains("WA"), "wrong output should show WA: " + output);
            check(output.contains("8"), "wrong output should still show actual result: " + output);
            check(Theme.RED.equals(foregroundAt(outputView, output.indexOf("WA"))),
                    "WA should be red");
            Thread.sleep(250);
            capture(frame, "build/ui-expected-wa.png");
        } finally {
            SwingUtilities.invokeAndWait(frame::dispose);
        }
    }

    private static void runAndWait(MainFrame frame) throws Exception {
        SwingUtilities.invokeAndWait(frame::runAll);
        long deadline = System.currentTimeMillis() + 60_000;
        while (frame.isBusy() && System.currentTimeMillis() < deadline) {
            Thread.sleep(100);
        }
        Thread.sleep(500);
        check(!frame.isBusy(), "run should finish");
    }

    private static String styledTextAt(RichView view, int offset, int length) throws Exception {
        String[] result = new String[1];
        SwingUtilities.invokeAndWait(() -> {
            try {
                StyledDocument doc = view.getStyledDocument();
                result[0] = doc.getText(offset, length);
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        });
        return result[0];
    }

    private static Color foregroundAt(RichView view, int offset) throws Exception {
        Color[] result = new Color[1];
        SwingUtilities.invokeAndWait(() -> {
            AttributeSet attrs = view.getStyledDocument().getCharacterElement(offset).getAttributes();
            result[0] = StyleConstants.getForeground(attrs);
        });
        return result[0];
    }

    private static CodeEditor expectedEditor(SamplePanel panel) throws Exception {
        Field samplesField = SamplePanel.class.getDeclaredField("samples");
        samplesField.setAccessible(true);
        List<?> samples = (List<?>) samplesField.get(panel);
        Object sample = samples.get(0);
        Field expectedField = sample.getClass().getDeclaredField("expected");
        expectedField.setAccessible(true);
        return (CodeEditor) expectedField.get(sample);
    }

    private static AbstractButton findButton(Container root, String text) {
        for (Component child : root.getComponents()) {
            if (child instanceof AbstractButton button && text.equals(button.getText())) {
                return button;
            }
            if (child instanceof Container container) {
                AbstractButton found = findButton(container, text);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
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
