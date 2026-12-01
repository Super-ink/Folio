import javax.swing.Action;
import javax.swing.JFrame;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import java.awt.event.ActionEvent;

/** 开发期用：验证括号自动补全、越过右半边、普通退格和撤销。 */
public final class AutoPairTest {
    private AutoPairTest() {
    }

    public static void main(String[] args) {
        int exit = 0;
        try {
            run();
            System.out.println("AutoPairTest: ALL PASSED");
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
        editor.enableAutoPairs();
        JFrame frame = new JFrame("auto-pair-test");
        SwingUtilities.invokeAndWait(() -> {
            frame.setContentPane(editor);
            frame.setSize(480, 260);
            frame.setVisible(true);
            editor.requestFocusInEditor();
        });
        Thread.sleep(300);
        try {
            reset(editor, "");
            setCaret(editor, 0);
            typed(editor, "(");
            check("()".equals(editor.getText()), "typing ( should insert both: " + editor.getText());
            check(caret(editor) == 1, "caret should be inside the pair: " + caret(editor));

            typed(editor, ")");
            check("()".equals(editor.getText()), "typing an existing ) should not duplicate");
            check(caret(editor) == 2, "caret should skip over )");

            typed(editor, "{");
            typed(editor, "}");
            typed(editor, "[");
            typed(editor, "]");
            check("(){}[]".equals(editor.getText()),
                    "all three pair types should work: " + editor.getText());
            check(caret(editor) == 6, "caret should end after all pairs");

            check(editor.getTextArea().getActionMap().get("editor-backspace-pair") == null,
                    "paired backspace action should not be bound");

            reset(editor, "()");
            setCaret(editor, 1);
            trigger(editor, "delete-previous");
            check(")".equals(editor.getText()),
                    "backspace inside a pair should delete only one char: " + editor.getText());
            check(caret(editor) == 0, "caret after normal backspace");

            reset(editor, "ab");
            setCaret(editor, 2);
            trigger(editor, "delete-previous");
            check("a".equals(editor.getText()), "normal backspace should still delete one char");

            reset(editor, "abc");
            SwingUtilities.invokeAndWait(() ->
                    editor.getTextArea().select(0, 3));
            typed(editor, "(");
            check("(".equals(editor.getText()),
                    "typing over a selection should not auto-pair: " + editor.getText());
            trigger(editor, "editor-undo");
            check("".equals(editor.getText()),
                    "first undo should remove the typed character: " + editor.getText());
            trigger(editor, "editor-undo");
            check("abc".equals(editor.getText()),
                    "second undo should restore the replaced selection: " + editor.getText());

            reset(editor, "(");
            check("(".equals(editor.getText()),
                    "programmatic setText must not auto-pair: " + editor.getText());

            reset(editor, "a\r\nb");
            check("a\nb".equals(editor.getText()),
                    "setText should normalize CRLF: " + visible(editor.getText()));
            reset(editor, "a\rb");
            check("a\nb".equals(editor.getText()),
                    "setText should normalize lone CR: " + visible(editor.getText()));
            reset(editor, "x");
            setCaret(editor, 1);
            typed(editor, "\r\n");
            check("x\n".equals(editor.getText()),
                    "inserted CRLF should normalize: " + visible(editor.getText()));

            reset(editor, "");
            setCaret(editor, 0);
            typed(editor, "a\nb");
            check("a\nb".equals(editor.getText()),
                    "getText should return document line endings: " + visible(editor.getText()));

            reset(editor, "old");
            editor.replaceTextKeepingUndo("(");
            check("(".equals(editor.getText()),
                    "loading a one-character template must not auto-pair: " + editor.getText());
            trigger(editor, "editor-undo");
            check("old".equals(editor.getText()),
                    "undo after template replacement should restore the old text: "
                            + editor.getText());

            reset(editor, "");
            setCaret(editor, 0);
            typed(editor, "(");
            check("()".equals(editor.getText()), "pair before undo");
            trigger(editor, "editor-undo");
            check("".equals(editor.getText()), "undo should remove the whole pair: "
                    + editor.getText());
            trigger(editor, "editor-redo");
            check("()".equals(editor.getText()), "redo should restore the pair: "
                    + editor.getText());

            // 用户报告：在 {|} 中间回车时，右括号应回到与 { 相同的缩进，而不是也缩进一级。
            reset(editor, "        {}");
            setCaret(editor, 9);
            trigger(editor, "editor-enter");
            String expected = "        {\n            \n        }";
            check(expected.equals(editor.getText()),
                    "enter between braces should align } with {:\n" + visible(editor.getText()));
            check(caret(editor) == 22, "caret should be on the inner indent line: " + caret(editor));
            typed(editor, "x");
            check("        {\n            x\n        }".equals(editor.getText()),
                    "typing on the new block line:\n" + visible(editor.getText()));

            // 模板尖括号：只在明确像模板/头文件时自动补，比较运算符保持原样。
            reset(editor, "vector");
            setCaret(editor, 6);
            typed(editor, "<");
            check("vector<>".equals(editor.getText()),
                    "vector< should auto-pair: " + editor.getText());
            check(caret(editor) == 7, "caret inside angle pair: " + caret(editor));
            typed(editor, "int");
            typed(editor, ">");
            check("vector<int>".equals(editor.getText()),
                    "typing > should skip the auto-paired >: " + editor.getText());
            check(caret(editor) == 11, "caret after angle pair: " + caret(editor));

            reset(editor, "vector");
            setCaret(editor, 6);
            typed(editor, "<");
            typed(editor, "vector");
            typed(editor, "<");
            check("vector<vector<>>".equals(editor.getText()),
                    "nested template should auto-pair: " + editor.getText());
            typed(editor, "int");
            typed(editor, ">");
            typed(editor, ">");
            check("vector<vector<int>>".equals(editor.getText()),
                    "nested closes should skip both auto-paired >: " + editor.getText());

            reset(editor, "sum");
            setCaret(editor, 3);
            typed(editor, "<");
            typed(editor, "10");
            check("sum<10".equals(editor.getText()),
                    "comparison sum<10 should not auto-pair: " + editor.getText());

            reset(editor, "a");
            setCaret(editor, 1);
            typed(editor, "<");
            typed(editor, "b");
            check("a<b".equals(editor.getText()),
                    "comparison a<b should not auto-pair: " + editor.getText());

            reset(editor, "cout ");
            setCaret(editor, 5);
            typed(editor, "<");
            typed(editor, "<");
            check("cout <<".equals(editor.getText()),
                    "stream << should not auto-pair: " + editor.getText());

            reset(editor, "#include ");
            setCaret(editor, 9);
            typed(editor, "<");
            check("#include <>".equals(editor.getText()),
                    "include < should auto-pair: " + editor.getText());
            typed(editor, "bits");
            typed(editor, ">");
            check("#include <bits>".equals(editor.getText()),
                    "typing > should close the include pair: " + editor.getText());

            reset(editor, "#include");
            setCaret(editor, 8);
            typed(editor, "<");
            check("#include<>".equals(editor.getText()),
                    "include< without a space should auto-pair: " + editor.getText());

            reset(editor, "\"\"");
            setCaret(editor, 1);
            typed(editor, "<");
            check("\"<\"".equals(editor.getText()),
                    "angle inside a string should not auto-pair: " + editor.getText());

            reset(editor, "Node");
            setCaret(editor, 4);
            typed(editor, "<");
            check("Node<>".equals(editor.getText()),
                    "custom type Node< should auto-pair: " + editor.getText());

            reset(editor, "");
            setCaret(editor, 0);
            typed(editor, "'");
            check("''".equals(editor.getText()), "single quotes should auto-pair");
            check(caret(editor) == 1, "caret inside single quotes");
            typed(editor, "'");
            check("''".equals(editor.getText()), "typing the closing single quote should skip");
            check(caret(editor) == 2, "caret after single-quoted pair");
            setCaret(editor, 1);
            trigger(editor, "delete-previous");
            check("'".equals(editor.getText()),
                    "backspace between single quotes should delete one char: " + editor.getText());

            reset(editor, "");
            setCaret(editor, 0);
            typed(editor, "\"");
            check("\"\"".equals(editor.getText()), "double quotes should auto-pair");
            check(caret(editor) == 1, "caret inside double quotes");
            typed(editor, "\"");
            check("\"\"".equals(editor.getText()), "typing the closing double quote should skip");
            setCaret(editor, 1);
            trigger(editor, "delete-previous");
            check("\"".equals(editor.getText()),
                    "backspace between double quotes should delete one char: " + editor.getText());

            reset(editor, "char c = ");
            setCaret(editor, editor.getText().length());
            typed(editor, "'");
            check("char c = ''".equals(editor.getText()),
                    "quote after code should auto-pair: " + editor.getText());
            typed(editor, "x");
            typed(editor, "'");
            check("char c = 'x'".equals(editor.getText()),
                    "closing char literal quote should skip: " + editor.getText());

            reset(editor, "// don");
            setCaret(editor, editor.getText().length());
            typed(editor, "'");
            check("// don'".equals(editor.getText()),
                    "apostrophe in a line comment should not auto-pair: " + editor.getText());

            reset(editor, "\"it");
            setCaret(editor, editor.getText().length());
            typed(editor, "'");
            check("\"it'".equals(editor.getText()),
                    "apostrophe inside a string should not auto-pair: " + editor.getText());

            reset(editor, "1");
            setCaret(editor, 1);
            typed(editor, "'");
            check("1'".equals(editor.getText()),
                    "digit separator quote should not auto-pair: " + editor.getText());

            reset(editor, "''");
            setCaret(editor, 1);
            typed(editor, "\\");
            typed(editor, "'");
            check("'\\''".equals(editor.getText()),
                    "escaped single quote should not skip the closing quote: "
                            + visible(editor.getText()));

            CodeEditor plain = new CodeEditor("", false, 13);
            plain.setText("");
            typed(plain, "(");
            check("(".equals(plain.getText()), "auto-pair must be opt-in");
        } finally {
            SwingUtilities.invokeAndWait(frame::dispose);
        }
    }

    private static void reset(CodeEditor editor, String text) throws Exception {
        SwingUtilities.invokeAndWait(() -> editor.setText(text));
    }

    private static void typed(CodeEditor editor, String text) throws Exception {
        // DefaultEditorKit 的字符输入最终走 replaceSelection，等价于真实键入。
        SwingUtilities.invokeAndWait(() -> editor.getTextArea().replaceSelection(text));
        SwingUtilities.invokeAndWait(() -> {
            // 让 DocumentFilter 里 invokeLater 的光标定位先执行。
        });
    }

    private static void setCaret(CodeEditor editor, int position) throws Exception {
        SwingUtilities.invokeAndWait(() -> editor.getTextArea().setCaretPosition(position));
    }

    private static int caret(CodeEditor editor) throws Exception {
        int[] result = new int[1];
        SwingUtilities.invokeAndWait(() -> result[0] = editor.getTextArea().getCaretPosition());
        return result[0];
    }

    private static void trigger(CodeEditor editor, String actionName) throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            Action action = editor.getTextArea().getActionMap().get(actionName);
            check(action != null, "missing action " + actionName);
            action.actionPerformed(new ActionEvent(editor, ActionEvent.ACTION_PERFORMED,
                    actionName));
        });
    }

    private static String visible(String text) {
        return text.replace(" ", "·").replace("\n", "⏎\n");
    }

    private static void check(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError("FAILED: " + message);
        }
    }
}
