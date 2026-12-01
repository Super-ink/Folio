import javax.imageio.ImageIO;
import javax.swing.Action;
import javax.swing.AbstractButton;
import javax.swing.JLabel;
import javax.swing.JTable;
import javax.swing.JTextArea;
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

/** 开发期用：验证暂停行表达式（dp[l][r]）和变量完整值详情。 */
public final class DebugExpressionUiTest {
    private DebugExpressionUiTest() {
    }

    public static void main(String[] args) throws Exception {
        int exit = 0;
        try {
            run();
            System.out.println("DebugExpressionUiTest: ALL PASSED");
        } catch (Throwable error) {
            error.printStackTrace();
            exit = 1;
        } finally {
            System.exit(exit);
        }
    }

    private static void run() throws Exception {
        Path data = Paths.get("build", "debug-expression-ui-data");
        deleteTree(data);
        Workspace workspace = new Workspace(data);
        String code = """
                #include <bits/stdc++.h>
                using namespace std;
                int main() {
                    vector<vector<int>> dp = {{10, 20}, {30, 40}};
                    int l = 1, r = 0;
                    int picked = dp[l][r];
                    cout << picked << endl;
                    return 0;
                }
                """;
        workspace.save("", code, new ArrayList<>(List.of("")), false);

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
        DebugPanel debugPanel = (DebugPanel) field(frame, "debugPanel");
        JLabel status = (JLabel) field(frame, "statusLabel");
        AbstractButton stopButton = (AbstractButton) field(debugPanel, "stopDebugButton");
        Thread.sleep(800);

        SwingUtilities.invokeAndWait(() -> {
            codeEditor.getTextArea().setCaretPosition(codeEditor.lineStartOffset(6));
            trigger(frame, "toggle-breakpoint");
            trigger(frame, "debug-start-or-continue");
        });
        long deadline = System.currentTimeMillis() + 120_000;
        while (System.currentTimeMillis() < deadline
                && !status.getText().startsWith("已暂停") && frame.isBusy()) {
            Thread.sleep(100);
        }
        check(status.getText().startsWith("已暂停"),
                "debug should pause at line 6: " + status.getText());

        JTable table = (JTable) field(debugPanel, "variableTable");
        JTextArea detail = (JTextArea) field(debugPanel, "variableDetail");
        List<List<String>> rows = readTable(table);
        int expressionRow = rowStartingWith(rows, "• dp[l][r]");
        check(expressionRow >= 0,
                "dp[l][r] should be marked as a current-line expression: " + rows);
        check("30".equals(rows.get(expressionRow).get(1)),
                "dp[l][r] should evaluate to 30: " + rows.get(expressionRow));
        String detailText = detail.getText();
        check(detailText.contains("dp[l][r] = 30"),
                "detail should show the full current-line expression: " + detailText);
        Thread.sleep(300);
        capture(frame, "build/ui-debug-expressions.png");

        // 选中 vector 行，详情应包含完整元素，而不是只有长度摘要。
        int dpRow = rowExact(rows, "dp");
        check(dpRow >= 0, "dp vector row should be present: " + rows);
        SwingUtilities.invokeAndWait(() -> table.setRowSelectionInterval(dpRow, dpRow));
        String vectorDetail = detail.getText();
        check(vectorDetail.contains("10, 20") && vectorDetail.contains("30, 40"),
                "vector detail should show all elements: " + vectorDetail);

        // 切换到没有下标表达式的下一行，表达式行应该消失。
        SwingUtilities.invokeAndWait(() -> trigger(frame, "debug-step-over"));
        deadline = System.currentTimeMillis() + 30_000;
        while (System.currentTimeMillis() < deadline) {
            Integer line = (Integer) field(codeEditor, "executionLine");
            if (line != null && line == 7) {
                break;
            }
            Thread.sleep(100);
        }
        rows = readTable(table);
        check(rowStartingWith(rows, "• ") < 0,
                "line without indexed expressions should not keep stale expression rows: "
                        + rows);

        SwingUtilities.invokeAndWait(() -> stopButton.doClick(0));
        deadline = System.currentTimeMillis() + 20_000;
        while (frame.isBusy() && System.currentTimeMillis() < deadline) {
            Thread.sleep(100);
        }
        check(!frame.isBusy(), "stop button should finish the session");
        SwingUtilities.invokeAndWait(frame::dispose);
    }

    private static List<List<String>> readTable(JTable table) throws Exception {
        List<List<String>> rows = new ArrayList<>();
        SwingUtilities.invokeAndWait(() -> {
            for (int row = 0; row < table.getRowCount(); row++) {
                List<String> values = new ArrayList<>();
                for (int column = 0; column < table.getColumnCount(); column++) {
                    Object value = table.getValueAt(row, column);
                    values.add(value == null ? "" : value.toString());
                }
                rows.add(values);
            }
        });
        return rows;
    }

    private static int rowStartingWith(List<List<String>> rows, String prefix) {
        for (int i = 0; i < rows.size(); i++) {
            if (!rows.get(i).isEmpty() && rows.get(i).get(0).startsWith(prefix)) {
                return i;
            }
        }
        return -1;
    }

    private static int rowExact(List<List<String>> rows, String name) {
        for (int i = 0; i < rows.size(); i++) {
            if (!rows.get(i).isEmpty() && name.equals(rows.get(i).get(0))) {
                return i;
            }
        }
        return -1;
    }

    private static Object field(Object target, String name) throws Exception {
        Class<?> type = target.getClass();
        while (type != null) {
            try {
                Field field = type.getDeclaredField(name);
                field.setAccessible(true);
                return field.get(target);
            } catch (NoSuchFieldException e) {
                type = type.getSuperclass();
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
