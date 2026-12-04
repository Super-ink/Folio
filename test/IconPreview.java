import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;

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
        writeIco(sizes, new File("app.ico"));
        System.setProperty("java.awt.headless", "true");
        System.out.println("icon previews and app.ico written");
        System.exit(0);
    }

    private static void writeIco(int[] sizes, File outFile) throws Exception {
        List<byte[]> frames = new ArrayList<>(sizes.length);
        for (int size : sizes) {
            ByteArrayOutputStream baos = new ByteArrayOutputStream();
            ImageIO.write(Icons.appImage(size), "png", baos);
            frames.add(baos.toByteArray());
        }
        try (DataOutputStream out = new DataOutputStream(new FileOutputStream(outFile))) {
            // ICO header (little-endian)
            writeShortLE(out, 0);
            writeShortLE(out, 1);
            writeShortLE(out, sizes.length);

            int offset = 6 + 16 * sizes.length;
            for (int i = 0; i < sizes.length; i++) {
                int sz = sizes[i] >= 256 ? 0 : sizes[i];
                byte[] data = frames.get(i);
                out.writeByte(sz);
                out.writeByte(sz);
                out.writeByte(0);
                out.writeByte(0);
                writeShortLE(out, 1);
                writeShortLE(out, 32);
                writeIntLE(out, data.length);
                writeIntLE(out, offset);
                offset += data.length;
            }
            for (byte[] data : frames) {
                out.write(data);
            }
        }
    }

    private static void writeShortLE(DataOutputStream out, int v) throws Exception {
        out.writeByte(v & 0xFF);
        out.writeByte((v >>> 8) & 0xFF);
    }

    private static void writeIntLE(DataOutputStream out, int v) throws Exception {
        out.writeByte(v & 0xFF);
        out.writeByte((v >>> 8) & 0xFF);
        out.writeByte((v >>> 16) & 0xFF);
        out.writeByte((v >>> 24) & 0xFF);
    }
}
