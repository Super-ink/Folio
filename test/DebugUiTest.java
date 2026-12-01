import javax.imageio.ImageIO;
import javax.swing.Action;
import javax.swing.AbstractButton;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JTable;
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
import java.util.concurrent.Callable;

/** 开发期用：真实 GDB 的完整 UI 调试流程（断点、变量、单步、输出、停止）。 */
public final class DebugUiTest {
    private DebugUiTest() {
    }

    public static void main(String[] args) throws Exception {
        Path data = Paths.get("build", "调试-ui-data");
        deleteTree(data);
        Workspace workspace = new Workspace(data);
        String code = """
                #include <iostream>

                int main() {
                    std::ios::sync_with_stdio(false);
                    int a = 0, b = 0;
                    std::cin >> a >> b;
                    int sum = a + b;
                    std::cout << "sum=" << sum << std::endl;
                    return 0;
                }
                """;
        workspace.save("", code, new ArrayList<>(List.of("3 5\n")), false);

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
        CodeEditor codeEditor = (CodeEditor) field(frame, "codeEditor");
        SamplePanel samplePanel = (SamplePanel) field(frame, "samplePanel");
        RichView debugView = (RichView) field(frame, "debugView");
        RichView outputView = (RichView) field(frame, "outputView");
        JLabel statusLabel = (JLabel) field(frame, "statusLabel");
        BreakpointModel breakpoints = (BreakpointModel) field(frame, "breakpoints");
        DebugPanel debugPanel = (DebugPanel) field(frame, "debugPanel");
        AbstractButton stopDebugButton = (AbstractButton) field(debugPanel, "stopDebugButton");
        Thread.sleep(800);

        SwingUtilities.invokeAndWait(() -> {
            codeEditor.getTextArea().setCaretPosition(codeEditor.lineStartOffset(7));
            trigger(frame, "toggle-breakpoint");
        });
        check(breakpoints.contains(7), "breakpoint should be set at line 7");
        check(codeEditor.getText().contains("int sum = a + b;"), "sanity: line 7 is sum");
        capture(frame, "build/ui-debug-idle.png");

        SwingUtilities.invokeAndWait(() -> trigger(frame, "debug-start-or-continue"));
        long deadline = System.currentTimeMillis() + 120_000;
        while (System.currentTimeMillis() < deadline) {
            if (statusLabel.getText().startsWith("已暂停")) {
                break;
            }
            if (!frame.isBusy()) {
                break;
            }
            Thread.sleep(120);
        }
        check(statusLabel.getText().startsWith("已暂停"),
                "debug should pause at breakpoint: " + statusLabel.getText());
        check(debugView.getText().contains("main.cpp:7"), "debug log should mention line 7");
        check(debugView.getText().contains("命中断点"), "debug log should mention breakpoint hit");
        Integer executionLine = (Integer) field(codeEditor, "executionLine");
        check(executionLine != null && executionLine == 7,
                "execution line highlight should be line 7: " + executionLine);
        List<List<String>> variables = readVariables(debugPanel);
        check(hasVariable(variables, "a", "3"), "a should be 3: " + variables);
        check(hasVariable(variables, "b", "5"), "b should be 5: " + variables);
        check(!codeEditor.isEditable(), "code editor should be read-only while debugging");
        Thread.sleep(350);
        capture(frame, "build/ui-debug-paused.png");

        int breakpointCount = breakpoints.size();
        SwingUtilities.invokeAndWait(() -> trigger(frame, "toggle-breakpoint"));
        check(breakpoints.size() == breakpointCount,
                "F9 must not change breakpoints while debugging");
        SwingUtilities.invokeAndWait(() -> {
            frame.setSize(1080, 680);
            frame.validate();
            frame.repaint();
        });
        Thread.sleep(400);
        capture(frame, "build/ui-debug-paused-small.png");
        SwingUtilities.invokeAndWait(() -> {
            frame.setSize(1440, 900);
            frame.validate();
            frame.repaint();
        });
        Thread.sleep(300);

        SwingUtilities.invokeAndWait(() -> trigger(frame, "debug-step-over"));
        deadline = System.currentTimeMillis() + 30_000;
        while (System.currentTimeMillis() < deadline) {
            Integer line = (Integer) field(codeEditor, "executionLine");
            if (line != null && line == 8) {
                break;
            }
            if (!frame.isBusy()) {
                break;
            }
            Thread.sleep(100);
        }
        Integer steppedLine = (Integer) field(codeEditor, "executionLine");
        check(steppedLine != null && steppedLine == 8,
                "step over should stop at line 8: " + steppedLine);
        List<List<String>> steppedVariables = readVariables(debugPanel);
        check(hasVariable(steppedVariables, "sum", "8"),
                "sum should be 8 after stepping: " + steppedVariables);
        Thread.sleep(300);
        capture(frame, "build/ui-debug-stepped.png");

        SwingUtilities.invokeAndWait(() -> trigger(frame, "debug-start-or-continue"));
        deadline = System.currentTimeMillis() + 30_000;
        while (frame.isBusy() && System.currentTimeMillis() < deadline) {
            Thread.sleep(100);
        }
        check(!frame.isBusy(), "debug should finish");
        check("调试完成".equals(statusLabel.getText()),
                "status after debug: " + statusLabel.getText());
        check(outputView.getText().contains("sum=8"), "final output should contain sum=8");
        check(codeEditor.isEditable(), "code editor should be editable again");
        check(breakpoints.contains(7), "breakpoints should survive a debug session");
        Thread.sleep(300);
        capture(frame, "build/ui-debug-finished.png");

        // 断点页签与“移除”按钮。
        SwingUtilities.invokeAndWait(debugPanel::showBreakpoints);
        Thread.sleep(300);
        capture(frame, "build/ui-debug-breakpoints.png");
        JList<?> breakpointList = (JList<?>) field(debugPanel, "breakpointList");
        AbstractButton removeBreakpoint = (AbstractButton) field(debugPanel, "removeBreakpointButton");
        SwingUtilities.invokeAndWait(() -> {
            breakpointList.setSelectedIndex(0);
            removeBreakpoint.doClick(0);
        });
        check(breakpoints.isEmpty(), "breakpoint list remove button should clear the model");

        // 编辑代码也必须清除断点，防止行号已经漂移。
        SwingUtilities.invokeAndWait(() -> {
            codeEditor.getTextArea().setCaretPosition(codeEditor.lineStartOffset(7));
            trigger(frame, "toggle-breakpoint");
        });
        check(breakpoints.contains(7), "breakpoint should be addable again");
        SwingUtilities.invokeAndWait(() -> codeEditor.getTextArea().setText(code + "\n"));
        Thread.sleep(300);
        check(breakpoints.isEmpty(), "editing code should clear breakpoints");

        // 再次调试并在暂停时点击调试面板的停止按钮（曾因匿名类递归栈溢出而无响应）。
        SwingUtilities.invokeAndWait(() -> {
            codeEditor.getTextArea().setCaretPosition(codeEditor.lineStartOffset(7));
            trigger(frame, "toggle-breakpoint");
            trigger(frame, "debug-start-or-continue");
        });
        deadline = System.currentTimeMillis() + 120_000;
        while (System.currentTimeMillis() < deadline) {
            if (statusLabel.getText().startsWith("已暂停")) {
                break;
            }
            if (!frame.isBusy()) {
                break;
            }
            Thread.sleep(120);
        }
        check(statusLabel.getText().startsWith("已暂停"),
                "second debug should pause: " + statusLabel.getText());
        check(stopDebugButton.isVisible() && stopDebugButton.isEnabled(),
                "debug stop button should be clickable while paused");
        SwingUtilities.invokeAndWait(() -> stopDebugButton.doClick(0));
        deadline = System.currentTimeMillis() + 20_000;
        while (frame.isBusy() && System.currentTimeMillis() < deadline) {
            Thread.sleep(100);
        }
        check(!frame.isBusy(), "stop button should finish the debug session");
        check("已停止".equals(statusLabel.getText()),
                "status after debug stop: " + statusLabel.getText());
        check(codeEditor.isEditable(), "code editor should recover after stopping debug");
        check(samplePanel.currentSampleContent().contains("3 5"),
                "sample should be preserved");
        Thread.sleep(300);
        capture(frame, "build/ui-debug-stopped.png");

        // Esc / stop-run 仍必须可用。
        SwingUtilities.invokeAndWait(() -> {
            codeEditor.getTextArea().setCaretPosition(codeEditor.lineStartOffset(7));
            trigger(frame, "debug-start-or-continue");
        });
        deadline = System.currentTimeMillis() + 120_000;
        while (System.currentTimeMillis() < deadline) {
            if (statusLabel.getText().startsWith("已暂停")) {
                break;
            }
            if (!frame.isBusy()) {
                break;
            }
            Thread.sleep(120);
        }
        check(statusLabel.getText().startsWith("已暂停"),
                "third debug should pause: " + statusLabel.getText());
        SwingUtilities.invokeAndWait(() -> trigger(frame, "stop-run"));
        deadline = System.currentTimeMillis() + 20_000;
        while (frame.isBusy() && System.currentTimeMillis() < deadline) {
            Thread.sleep(100);
        }
        check(!frame.isBusy(), "Esc should finish the debug session");
        check("已停止".equals(statusLabel.getText()),
                "status after Esc stop: " + statusLabel.getText());

        // 调试编译失败也要回到可编辑状态，并留下明确的日志。
        SwingUtilities.invokeAndWait(() -> {
            codeEditor.getTextArea().setText("int main() { this is broken }");
            trigger(frame, "debug-start-or-continue");
        });
        deadline = System.currentTimeMillis() + 60_000;
        while (frame.isBusy() && System.currentTimeMillis() < deadline) {
            Thread.sleep(100);
        }
        check(!frame.isBusy(), "debug compile failure should finish");
        check("调试编译失败".equals(statusLabel.getText()),
                "status after debug compile error: " + statusLabel.getText());
        check(debugView.getText().contains("调试编译失败"),
                "debug log should mention compile failure");
        check(codeEditor.isEditable(), "code editor should be editable after compile failure");

        SwingUtilities.invokeAndWait(() -> frame.dispose());
        System.out.println("DebugUiTest: ALL PASSED");
        System.exit(0);
    }

    @SuppressWarnings("unchecked")
    private static List<List<String>> readVariables(Object debugPanel) throws Exception {
        JTable table = (JTable) field(debugPanel, "variableTable");
        return onEdt(() -> {
            List<List<String>> rows = new ArrayList<>();
            for (int row = 0; row < table.getRowCount(); row++) {
                List<String> values = new ArrayList<>();
                for (int column = 0; column < table.getColumnCount(); column++) {
                    Object value = table.getValueAt(row, column);
                    values.add(value == null ? "" : value.toString());
                }
                rows.add(values);
            }
            return rows;
        });
    }

    private static boolean hasVariable(List<List<String>> rows, String name, String value) {
        for (List<String> row : rows) {
            if (row.size() >= 2 && name.equals(row.get(0)) && value.equals(row.get(1))) {
                return true;
            }
        }
        return false;
    }

    private static <T> T onEdt(Callable<T> action) throws Exception {
        Object[] result = new Object[1];
        Throwable[] error = new Throwable[1];
        SwingUtilities.invokeAndWait(() -> {
            try {
                result[0] = action.call();
            } catch (Throwable t) {
                error[0] = t;
            }
        });
        if (error[0] != null) {
            throw new RuntimeException(error[0]);
        }
        @SuppressWarnings("unchecked")
        T value = (T) result[0];
        return value;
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
