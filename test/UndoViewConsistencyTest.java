import javax.swing.Action;
import javax.swing.JFrame;
import javax.swing.JTextPane;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import javax.swing.text.Caret;
import javax.swing.text.DefaultCaret;
import java.awt.Point;
import java.awt.event.ActionEvent;
import java.awt.geom.Rectangle2D;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

/** 开发期用：验证连续撤销后文本历史、光标和文本视图仍保持一致。 */
public final class UndoViewConsistencyTest {
    private UndoViewConsistencyTest() {
    }

    public static void main(String[] args) {
        int exit = 0;
        try {
            run();
            System.out.println("UndoViewConsistencyTest: ALL PASSED");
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
        AtomicReference<Throwable> edtFailure = new AtomicReference<>();
        Thread.setDefaultUncaughtExceptionHandler((thread, error) -> {
            if (thread.getName().startsWith("AWT-EventQueue")) {
                edtFailure.compareAndSet(null, error);
            }
        });

        CodeEditor editor = new CodeEditor("", false, 14);
        editor.enableAutoPairs();
        editor.enableSyntaxColors();
        editor.enableSelectionOccurrences();
        editor.enableBraceGuides();
        JFrame frame = new JFrame("undo-view-consistency-test");
        SwingUtilities.invokeAndWait(() -> {
            frame.setContentPane(editor);
            frame.setSize(600, 400);
            frame.setVisible(true);
            editor.requestFocusInEditor();
        });
        Thread.sleep(300);
        try {
            replacementUndo(editor);
            multilineUndoAndRedo(editor);
            editAfterUndo(editor);
            mixedHistory(editor);
            Thread.sleep(250);
            if (edtFailure.get() != null) {
                throw new AssertionError("EDT failed during undo/redo", edtFailure.get());
            }
        } finally {
            SwingUtilities.invokeAndWait(frame::dispose);
        }
    }

    private static void replacementUndo(CodeEditor editor) throws Exception {
        reset(editor, "abc");
        SwingUtilities.invokeAndWait(() -> editor.getTextArea().select(0, 3));
        typed(editor, "(");
        trigger(editor, "editor-undo");
        checkEditor(editor, "", 0);
        trigger(editor, "editor-undo");
        checkEditor(editor, "abc", 3);
        trigger(editor, "editor-redo");
        checkEditor(editor, "", 0);
        trigger(editor, "editor-redo");
        checkEditor(editor, "(", 1);
        trigger(editor, "editor-undo");
        trigger(editor, "editor-undo");
        checkEditor(editor, "abc", 3);
    }

    private static void multilineUndoAndRedo(CodeEditor editor) throws Exception {
        reset(editor, "");
        String fiveLines = "1\n1\n1\n1\n1";
        List<String> states = new ArrayList<>();
        states.add("");
        for (int line = 1; line <= 5; line++) {
            typed(editor, "1");
            states.add(fiveLines.substring(0, states.size()));
            if (line < 5) {
                typed(editor, "\n");
                states.add(fiveLines.substring(0, states.size()));
            }
        }
        checkEditor(editor, fiveLines, fiveLines.length());
        for (int step = 1; step < states.size(); step++) {
            trigger(editor, "editor-undo");
            String expected = states.get(states.size() - 1 - step);
            checkEditor(editor, expected, expected.length());
            Thread.sleep(step % 3 == 0 ? 120 : 20);
        }
        trigger(editor, "editor-undo");
        checkEditor(editor, "", 0);
        for (int step = 1; step < states.size(); step++) {
            trigger(editor, "editor-redo");
            String expected = states.get(step);
            checkEditor(editor, expected, expected.length());
            Thread.sleep(step % 3 == 0 ? 120 : 20);
        }
        checkEditor(editor, fiveLines, fiveLines.length());
    }

    private static void editAfterUndo(CodeEditor editor) throws Exception {
        reset(editor, "");
        typed(editor, "abc");
        typed(editor, "\n");
        typed(editor, "123");
        trigger(editor, "editor-undo");
        checkEditor(editor, "abc\n", 4);
        typed(editor, "xyz");
        checkEditor(editor, "abc\nxyz", 7);
        trigger(editor, "editor-redo");
        checkEditor(editor, "abc\nxyz", 7);
        trigger(editor, "editor-undo");
        checkEditor(editor, "abc\n", 4);
        trigger(editor, "editor-undo");
        checkEditor(editor, "abc", 3);
        trigger(editor, "editor-undo");
        checkEditor(editor, "", 0);
    }

    private static void mixedHistory(CodeEditor editor) throws Exception {
        reset(editor, "");
        List<String> fragments = List.of("int", " ", "value", " = ", "123", ";", "\n",
                "value", "++", ";", "\n", "return", " ", "value", ";", "\n",
                "x", "yz", "\n", "0");
        List<String> states = new ArrayList<>();
        states.add("");
        String current = "";
        for (String fragment : fragments) {
            typed(editor, fragment);
            current += fragment;
            states.add(current);
            checkEditor(editor, current, current.length());
            if (states.size() % 4 == 0) {
                Thread.sleep(110);
            }
        }
        for (int i = fragments.size(); i > 0; i--) {
            trigger(editor, "editor-undo");
            String expected = states.get(i - 1);
            checkEditor(editor, expected, expected.length());
            if (i % 4 == 0) {
                Thread.sleep(110);
            }
        }
        for (int i = 1; i < states.size(); i++) {
            trigger(editor, "editor-redo");
            String expected = states.get(i);
            checkEditor(editor, expected, expected.length());
            if (i % 4 == 0) {
                Thread.sleep(110);
            }
        }
    }

    private static void checkEditor(CodeEditor editor, String expectedText,
                                    int expectedCaret) throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            JTextPane area = editor.getTextArea();
            check(expectedText.equals(editor.getText()), "unexpected text: "
                    + visible(editor.getText()) + " expected=" + visible(expectedText));
            Caret caret = area.getCaret();
            check(caret != null, "caret object is missing");
            check(caret.getDot() == expectedCaret, "caret=" + caret.getDot()
                    + " expected=" + expectedCaret);
            check(!(caret instanceof DefaultCaret defaultCaret) || defaultCaret.isActive(),
                    "caret is inactive");
            int length = area.getDocument().getLength();
            try {
                for (int offset = 0; offset <= length; offset++) {
                    Rectangle2D rect = area.modelToView2D(offset);
                    check(rect != null && rect.getHeight() > 0,
                            "missing view for document offset " + offset + " of " + length);
                }
                if (length > 0) {
                    int offset = length - 1;
                    while (offset > 0 && editor.getText().charAt(offset) == '\n') {
                        offset--;
                    }
                    Rectangle2D character = area.modelToView2D(offset);
                    Point leftHalf = new Point((int) (character.getX() + character.getWidth() / 4),
                            (int) character.getCenterY());
                    int hit = area.viewToModel2D(leftHalf);
                    check(hit == offset, "character at " + offset
                            + " is not mouse-selectable, hit=" + hit);
                }
            } catch (Exception error) {
                throw new IllegalStateException("view mapping failed at caret "
                        + caret.getDot() + ", text=" + visible(editor.getText()), error);
            }
        });
    }

    private static void reset(CodeEditor editor, String text) throws Exception {
        SwingUtilities.invokeAndWait(() -> editor.setText(text));
        SwingUtilities.invokeAndWait(() -> {
        });
    }

    private static void typed(CodeEditor editor, String text) throws Exception {
        SwingUtilities.invokeAndWait(() -> editor.getTextArea().replaceSelection(text));
        SwingUtilities.invokeAndWait(() -> {
        });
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
