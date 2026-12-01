import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Paths;

/** 开发期用：生成多尺寸图标预览和 ICO 素材。 */
public final class IconPreview {
    private IconPreview() {
    }

    public static void main(String[] args) throws Exception {
        Files.createDirectories(Paths.get("build/icons"));
        int[] sizes = {16, 24, 32, 48, 64, 128, 256};
        for (int size : sizes) {
            ImageIO.write(Icons.appImage(size), "png",
                    new File("build/icons/icon-" + size + ".png"));
        }

        BufferedImage sheet = new BufferedImage(1100, 360, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = sheet.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setColor(new Color(0x151A22));
        g.fillRect(0, 0, 1100, 180);
        g.setColor(new Color(0xF2F4F7));
        g.fillRect(0, 180, 1100, 180);
        g.setColor(new Color(0x8A93A3));
        g.setFont(new Font("Microsoft YaHei UI", Font.PLAIN, 12));
        int x = 30;
        for (int size : sizes) {
            int y1 = 90 - size / 2;
            int y2 = 270 - size / 2;
            ImageIO.write(Icons.appImage(size), "png", new File("build/icons/size-" + size + ".png"));
            BufferedImage icon = ImageIO.read(new File("build/icons/size-" + size + ".png"));
            g.drawImage(icon, x, y1, null);
            g.drawImage(icon, x, y2, null);
            g.setColor(new Color(0x8A93A3));
            g.drawString(size + "px", x, 350);
            x += Math.max(size, 64) + 28;
        }
        g.dispose();
        ImageIO.write(sheet, "png", new File("build/icon-preview.png"));
        System.setProperty("java.awt.headless", "true");
        System.out.println("icon previews written");
        System.exit(0);
    }
}
