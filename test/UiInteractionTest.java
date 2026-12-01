import javax.imageio.ImageIO;
import javax.swing.AbstractButton;
import javax.swing.Action;
import javax.swing.ActionMap;
import javax.swing.JLabel;
import javax.swing.JScrollPane;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.File;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;

/** 开发期用：验证锁定、样例增删、自动保存，并检查中文与滚动后的行号。 */
public final class UiInteractionTest {
    private UiInteractionTest() {
    }

    public static void main(String[] args) throws Exception {
        Path data = Paths.get("build", "ui-test-data");
        deleteTree(data);
        Workspace workspace = new Workspace(data);

        String reference = """
                #include <bits/stdc++.h>
                using namespace std;

                // 参考写法
                int main() {
                    long long a, b;
                    cin >> a >> b;
                    cout << a + b << '\\n';
                }
                """;
        String code = """
                #include <bits/stdc++.h>
                using namespace std;

                // 读取两个整数，输出它们的和
                int main() {
                    ios::sync_with_stdio(false);
                    cin.tie(nullptr);

                    long long a, b;
                    cin >> a >> b; // 支持 64 位整数
                    cout << a + b << '\\n';
                    return 0;
                }
                """;
        workspace.save(reference, code, new ArrayList<>(List.of("3 5\n", "100 200\n")), false);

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
        Thread.sleep(900);

        CodeEditor referenceEditor = (CodeEditor) field(frame, "referenceEditor");
        CodeEditor codeEditor = (CodeEditor) field(frame, "codeEditor");
        SamplePanel samplePanel = (SamplePanel) field(frame, "samplePanel");
        JLabel lockHint = (JLabel) field(frame, "lockHint");
        AbstractButton addSampleButton = (AbstractButton) field(frame, "addSampleButton");
        AbstractButton removeSampleButton = (AbstractButton) field(frame, "removeSampleButton");
        AbstractButton clearSamplesButton = (AbstractButton) field(frame, "clearSamplesButton");

        check(referenceEditor.isEditable(), "reference should start editable");
        SwingUtilities.invokeAndWait(() -> trigger(frame, "toggle-lock"));
        check(!referenceEditor.isEditable(), "reference should be locked");
        check("已锁定".equals(lockHint.getText()), "lock hint should change");
        Thread.sleep(300);
        capture(frame, "build/ui-locked.png");

        SwingUtilities.invokeAndWait(() -> invoke(frame, "saveNow"));
        Workspace.Data savedLock = workspace.load();
        check(savedLock.referenceLocked, "lock state should persist");

        SwingUtilities.invokeAndWait(() -> trigger(frame, "toggle-lock"));
        check(referenceEditor.isEditable(), "reference should unlock");

        int before = samplePanel.sampleCount();
        SwingUtilities.invokeAndWait(() -> {
            for (int i = 0; i < 7; i++) {
                addSampleButton.doClick(0);
            }
        });
        int after = samplePanel.sampleCount();
        check(after == before + 7, "add sample count");
        Thread.sleep(350);
        capture(frame, "build/ui-many-samples.png");

        check(removeSampleButton.isEnabled(), "remove button should be enabled with many samples");
        SwingUtilities.invokeAndWait(() -> removeSampleButton.doClick(0));
        check(samplePanel.sampleCount() == before + 6, "remove empty sample count");
        Thread.sleep(1400);

        String chineseCode = codeEditor.getText() + "\n// 下面是很多行，用来检查行号栏滚动时是否对齐。\n";
        StringBuilder many = new StringBuilder(chineseCode);
        for (int i = 0; i < 45; i++) {
            many.append("// 第 ").append(i + 1).append(" 行注释\n");
        }
        SwingUtilities.invokeAndWait(() -> {
            codeEditor.getTextArea().setText(many.toString());
            codeEditor.getTextArea().setCaretPosition(many.length());
        });
        Thread.sleep(1500);
        String savedCode = Files.readString(data.resolve("solution.cpp"), StandardCharsets.UTF_8);
        check(savedCode.contains("读取两个整数"), "auto save should persist Chinese code");
        check(savedCode.contains("第 45 行注释"), "auto save should persist full editor content");
        try (var files = Files.list(data.resolve("samples"))) {
            long sampleFiles = files.filter(p -> p.toString().endsWith(".in")).count();
            check(sampleFiles == before + 6, "stale sample files should be removed on save");
        }

        SwingUtilities.invokeAndWait(() -> {
            try {
                Field scrollField = CodeEditor.class.getDeclaredField("scroll");
                scrollField.setAccessible(true);
                JScrollPane scroll = (JScrollPane) scrollField.get(codeEditor);
                scroll.getVerticalScrollBar().setValue(scroll.getVerticalScrollBar().getMaximum());
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        });
        Thread.sleep(500);
        capture(frame, "build/ui-scrolled.png");

        // 用空样例测试按钮；有内容时的确认框走 Dialogs.confirm，单独人工验证。
        SwingUtilities.invokeAndWait(() -> samplePanel.setSamples(List.of(""), List.of("")));
        SwingUtilities.invokeAndWait(() -> {
            for (int i = 0; i < 3; i++) {
                addSampleButton.doClick(0);
            }
        });
        check(clearSamplesButton.isEnabled(), "clear samples button should be enabled when idle");
        SwingUtilities.invokeAndWait(() -> clearSamplesButton.doClick(0));
        check(samplePanel.sampleCount() == 1,
                "clear samples should reset to one sample, got " + samplePanel.sampleCount());
        check(samplePanel.currentSampleContent().isEmpty(),
                "cleared sample should be empty");

        SwingUtilities.invokeAndWait(() -> frame.dispose());
        System.out.println("UiInteractionTest: ALL PASSED");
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

    private static void invoke(Object target, String name) {
        try {
            Method method = target.getClass().getDeclaredMethod(name);
            method.setAccessible(true);
            method.invoke(target);
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    private static void trigger(MainFrame frame, String actionName) {
        ActionMap map = frame.getRootPane().getActionMap();
        Action action = map.get(actionName);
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
