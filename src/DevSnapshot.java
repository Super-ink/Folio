import javax.swing.JFrame;
import javax.swing.Timer;
import java.awt.Component;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import javax.imageio.ImageIO;

/**
 * 开发期的离屏截图钩子：只有带 {@code -Dfolio.snapshot=<目录>} 启动时才生效。
 *
 * 定时看一眼 {@code <目录>/shot.request}，发现就把窗口内容画进 {@code <目录>/shot.png}。
 * 用的是 Swing 自己的绘制，所以不置顶、不抢焦点，窗口被别的程序挡住也能截。
 */
final class DevSnapshot {
    private static final int POLL_MS = 400;

    private DevSnapshot() {
    }

    static void install(JFrame frame) {
        String dir = System.getProperty("folio.snapshot");
        if (dir == null || dir.isBlank()) {
            return;
        }
        Path base;
        try {
            base = Path.of(dir).toAbsolutePath();
            Files.createDirectories(base);
        } catch (RuntimeException | IOException error) {
            return;
        }
        Path request = base.resolve("shot.request");
        Path output = base.resolve("shot.png");

        Timer timer = new Timer(POLL_MS, event -> {
            if (!Files.exists(request)) {
                return;
            }
            try {
                Files.deleteIfExists(request);
            } catch (IOException ignored) {
            }
            capture(frame, output);
        });
        timer.setRepeats(true);
        timer.start();
    }

    private static void capture(JFrame frame, Path output) {
        Component content = frame.getContentPane();
        int width = content.getWidth();
        int height = content.getHeight();
        if (width <= 0 || height <= 0) {
            return;
        }
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = image.createGraphics();
        try {
            g.setColor(Theme.BG);
            g.fillRect(0, 0, width, height);
            content.paintAll(g);
        } finally {
            g.dispose();
        }
        try {
            ImageIO.write(image, "png", output.toFile());
        } catch (IOException ignored) {
        }
    }
}
