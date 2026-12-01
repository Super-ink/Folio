import javax.imageio.ImageIO;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;

/** 开发期用：用固定内容跑一遍真实编译，再把界面画成 PNG 检查布局。 */
public final class ScreenshotTool {
    private ScreenshotTool() {
    }

    public static void main(String[] args) throws Exception {
        Path data = Paths.get("build", "screenshot-data");
        deleteTree(data);
        Workspace workspace = new Workspace(data);

        String reference = """
                #include <bits/stdc++.h>
                using namespace std;

                int main() {
                    long long a, b;
                    cin >> a >> b;
                    cout << a + b << '\\n';
                    return 0;
                }
                """;
        String code = """
                #include <bits/stdc++.h>
                using namespace std;

                int main() {
                    ios::sync_with_stdio(false);
                    cin.tie(nullptr);

                    long long a, b;
                    cin >> a >> b;
                    cout << a + b << '\\n';
                    return 0;
                }
                """;
        List<String> samples = new ArrayList<>();
        samples.add("3 5\n");
        samples.add("100 200\n");
        samples.add("0 0\n");
        workspace.save(reference, code, samples, false);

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

        Thread.sleep(1200);
        capture(holder[0], "build/ui-initial.png");

        SwingUtilities.invokeAndWait(() -> holder[0].runAll());
        long deadline = System.currentTimeMillis() + 25000;
        while (holder[0].isBusy() && System.currentTimeMillis() < deadline) {
            Thread.sleep(200);
        }
        Thread.sleep(1200);
        capture(holder[0], "build/ui-run.png");

        SwingUtilities.invokeAndWait(() -> {
            holder[0].setSize(1080, 680);
            holder[0].validate();
            holder[0].repaint();
        });
        Thread.sleep(500);
        capture(holder[0], "build/ui-small.png");

        SwingUtilities.invokeAndWait(() -> holder[0].dispose());
        System.out.println("screenshots written to build/");
        System.exit(0);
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
