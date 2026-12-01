import javax.imageio.ImageIO;
import javax.swing.JFrame;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import javax.swing.text.Highlighter;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.File;

/** 开发期用：选中内容后应高亮文档中其他完全相同的出现位置。 */
public final class OccurrenceHighlightTest {
    private OccurrenceHighlightTest() {
    }

    public static void main(String[] args) {
        int exit = 0;
        try {
            run();
            System.out.println("OccurrenceHighlightTest: ALL PASSED");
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
        editor.enableSelectionOccurrences();
        JFrame frame = new JFrame("occurrence-test");
        SwingUtilities.invokeAndWait(() -> {
            frame.setContentPane(editor);
            frame.setSize(560, 300);
            frame.setVisible(true);
        });
        try {
            String code = """
                    int sum = 0;
                    sum = sum + 1;
                    int total = sum;
                    """;
            editor.setText(code);

            int first = code.indexOf("sum");
            int second = code.indexOf("sum", first + 1);
            int third = code.indexOf("sum", second + 1);
            int fourth = code.indexOf("sum", third + 1);
            select(editor, first, first + 3);
            waitForRefresh();
            Highlighter.Highlight[] highlights = highlights(editor);
            check(editor.occurrenceHighlightCount() == 3,
                    "expected 3 occurrence highlights, got " + editor.occurrenceHighlightCount());
            check(containsRange(highlights, second, second + 3),
                    "second sum should be highlighted");
            check(containsRange(highlights, third, third + 3),
                    "third sum should be highlighted");
            check(containsRange(highlights, fourth, fourth + 3),
                    "fourth sum should be highlighted");
            capture(frame, "build/ui-occurrences.png");

            int zero = code.indexOf('0');
            select(editor, zero, zero + 1);
            waitForRefresh();
            check(editor.occurrenceHighlightCount() == 0,
                    "no match should clear highlights");

            select(editor, 0, code.indexOf('\n') + 1);
            waitForRefresh();
            check(editor.occurrenceHighlightCount() == 0,
                    "multi-line selection should not create occurrence highlights");

            int eol = code.indexOf('\n');
            select(editor, eol, eol);
            waitForRefresh();
            check(editor.occurrenceHighlightCount() == 0,
                    "clearing selection should clear highlights");
        } finally {
            SwingUtilities.invokeAndWait(frame::dispose);
        }
    }

    private static void select(CodeEditor editor, int start, int end) throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            editor.getTextArea().select(start, end);
            editor.requestFocusInEditor();
        });
    }

    private static void waitForRefresh() throws Exception {
        Thread.sleep(150);
        SwingUtilities.invokeAndWait(() -> {
        });
        Thread.sleep(30);
        SwingUtilities.invokeAndWait(() -> {
        });
    }

    private static Highlighter.Highlight[] highlights(CodeEditor editor) {
        return editor.getTextArea().getHighlighter().getHighlights();
    }

    private static boolean containsRange(Highlighter.Highlight[] highlights, int start, int end) {
        for (Highlighter.Highlight highlight : highlights) {
            if (highlight.getStartOffset() == start && highlight.getEndOffset() == end) {
                return true;
            }
        }
        return false;
    }

    private static void capture(JFrame frame, String file) throws Exception {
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
}
