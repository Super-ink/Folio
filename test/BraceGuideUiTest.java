import javax.imageio.ImageIO;
import javax.swing.JFrame;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.File;

/** 开发期用：验证大括号彩色竖虚线已经挂到编辑器上。 */
public final class BraceGuideUiTest {
    private BraceGuideUiTest() {
    }

    public static void main(String[] args) {
        int exit = 0;
        try {
            run();
            System.out.println("BraceGuideUiTest: ALL PASSED");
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
        editor.enableBraceGuides();
        JFrame frame = new JFrame("brace-guide-test");
        SwingUtilities.invokeAndWait(() -> {
            frame.setContentPane(editor);
            frame.setSize(620, 360);
            frame.setVisible(true);
        });
        try {
            String code = """
                    int main() {
                        for (int i = 0; i < 3; i++) {
                            if (i > 0) {
                                std::cout << i << std::endl;
                            }
                        }
                        return 0;
                    }
                    """;
            editor.setText(code);
            waitForGuides();
            check(editor.braceGuideCount() == 3,
                    "expected 3 brace guides, got " + editor.braceGuideCount());
            capture(frame, "build/ui-brace-guides.png");

            editor.setText("int main() {\n    return 0;\n}\n");
            waitForGuides();
            check(editor.braceGuideCount() == 1,
                    "guides should refresh after editing, got " + editor.braceGuideCount());

            // CRLF 留在文档里会让 modelToView2D 算错 x，竖虚线整体错位。
            String crlf = "int main() {\r\n    if (x) {\r\n        return 1;\r\n    }\r\n}\r\n";
            editor.setText(crlf);
            waitForGuides();
            check(editor.getText().equals(crlf.replace("\r\n", "\n")),
                    "brace guide editor should normalize CRLF");
            check(!editor.getText().contains("\r"),
                    "brace guide offsets must use document line endings, not JEditorPane.getText()");
            check(editor.braceGuideCount() == 2,
                    "expected 2 brace guides after CRLF paste, got " + editor.braceGuideCount());
        } finally {
            SwingUtilities.invokeAndWait(frame::dispose);
        }
    }

    private static void waitForGuides() throws Exception {
        Thread.sleep(200);
        SwingUtilities.invokeAndWait(() -> {
        });
        Thread.sleep(50);
        SwingUtilities.invokeAndWait(() -> {
        });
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
