import javax.swing.Action;
import javax.swing.JFrame;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import javax.swing.text.StyleConstants;
import javax.swing.text.StyledDocument;
import java.awt.Color;
import java.awt.event.ActionEvent;

/** 开发期用：验证 C++ 语法颜色，并确保着色不会污染撤销历史。 */
public final class SyntaxHighlightTest {
    private SyntaxHighlightTest() {
    }

    public static void main(String[] args) {
        int exit = 0;
        try {
            run();
            System.out.println("SyntaxHighlightTest: ALL PASSED");
        } catch (Throwable error) {
            error.printStackTrace();
            exit = 1;
        } finally {
            System.exit(exit);
        }
    }

    private static void run() throws Exception {
        UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName());
        Theme.initDefaults();
        CodeEditor editor = new CodeEditor("", false, 14);
        editor.enableSyntaxColors();
        JFrame frame = new JFrame("syntax-test");
        SwingUtilities.invokeAndWait(() -> {
            frame.setContentPane(editor);
            frame.setSize(640, 360);
            frame.setVisible(true);
        });
        String code = """
                #include <iostream>
                using namespace std;

                // 计算两个数
                int main() {
                    int a = 3, b = 5;
                    string name = "code";
                    int sum = a + b; /* block
                    comment */
                    if (sum > 0 && name.size() > 0) {
                        cout << "sum=" << sum << endl;
                    }
                    return 0;
                }
                """;
        try {
            editor.setText(code);
            waitForHighlight();

            checkColor(editor, code.indexOf("#include"), Theme.SYNTAX_PREPROCESSOR,
                    "preprocessor");
            checkColor(editor, code.indexOf("int main"), Theme.SYNTAX_TYPE, "int type");
            checkColor(editor, code.indexOf("main"), Theme.SYNTAX_FUNCTION, "function");
            checkColor(editor, code.indexOf("// 计算"), Theme.SYNTAX_COMMENT, "line comment");
            checkColor(editor, code.indexOf("\"code\""), Theme.SYNTAX_STRING, "string");
            checkColor(editor, code.indexOf("3, b"), Theme.SYNTAX_NUMBER, "number");
            checkColor(editor, code.indexOf("if ("), Theme.SYNTAX_KEYWORD, "keyword");
            checkColor(editor, code.indexOf("/* block"), Theme.SYNTAX_COMMENT, "block comment");
            checkColor(editor, code.indexOf("cout"), Theme.SYNTAX_TYPE, "cout type");

            // 语法着色产生的是字符属性，不应成为 Ctrl+Z 的一步。
            int end = code.length();
            SwingUtilities.invokeAndWait(() ->
                    editor.getTextArea().setCaretPosition(end));
            SwingUtilities.invokeAndWait(() ->
                    editor.getTextArea().replaceSelection("x"));
            waitForHighlight();
            Action undo = editor.getTextArea().getActionMap().get("editor-undo");
            check(undo != null, "undo action missing");
            SwingUtilities.invokeAndWait(() -> undo.actionPerformed(
                    new ActionEvent(editor, ActionEvent.ACTION_PERFORMED, "undo")));
            check(code.equals(editor.getText()),
                    "undo should remove only the typed character, not a syntax style edit: "
                            + tail(editor.getText()));

            editor.setText(code + "// added\n");
            waitForHighlight();
            checkColor(editor, code.length(), Theme.SYNTAX_COMMENT,
                    "comment after edit should be highlighted");
        } finally {
            SwingUtilities.invokeAndWait(frame::dispose);
        }
    }

    private static void checkColor(CodeEditor editor, int offset, Color expected, String what)
            throws Exception {
        Color[] actual = new Color[1];
        SwingUtilities.invokeAndWait(() -> {
            StyledDocument doc = editor.getTextArea().getStyledDocument();
            actual[0] = StyleConstants.getForeground(
                    doc.getCharacterElement(offset).getAttributes());
        });
        check(expected.equals(actual[0]),
                what + " color: expected " + expected + " but was " + actual[0]
                        + " at offset " + offset);
    }

    private static void waitForHighlight() throws Exception {
        Thread.sleep(300);
        SwingUtilities.invokeAndWait(() -> {
        });
        Thread.sleep(50);
        SwingUtilities.invokeAndWait(() -> {
        });
    }

    private static String tail(String text) {
        return text.length() <= 30 ? text : text.substring(text.length() - 30);
    }

    private static void check(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError("FAILED: " + message);
        }
    }
}
