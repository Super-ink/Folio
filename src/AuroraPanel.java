import javax.swing.JPanel;
import java.awt.Color;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.LayoutManager;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;

/**
 * 极光背景容器（静态）。
 *
 * 为兼容禁用硬件加速（d3d/opengl=false）的 Swing 软件渲染管线，
 * 极光场先在低分辨率离屏缓冲（200×112）中逐像素生成，再双线性插值铺满窗口：
 * 既能获得无色带的柔和光幕质感，又只在第一次绘制时算一遍。
 */
final class AuroraPanel extends JPanel {
    private static final int BUFFER_W = 200;
    private static final int BUFFER_H = 112;
    private static final double PHASE = 1.35;

    // 极微弱的星点（归一化坐标 + 相位），在放大后的极光之上保持 1px 清晰度。
    private static final double[][] STARS = {
            {0.08, 0.11, 0.2}, {0.16, 0.24, 1.4}, {0.23, 0.07, 2.7}, {0.31, 0.18, 0.9},
            {0.42, 0.09, 3.8}, {0.53, 0.21, 1.9}, {0.61, 0.06, 4.4}, {0.72, 0.16, 2.1},
            {0.81, 0.09, 5.1}, {0.91, 0.22, 0.6}, {0.12, 0.42, 3.2}, {0.37, 0.36, 4.9},
            {0.66, 0.34, 1.1}, {0.86, 0.39, 2.5}, {0.95, 0.12, 3.6}, {0.48, 0.13, 5.7}
    };

    private final BufferedImage buffer =
            new BufferedImage(BUFFER_W, BUFFER_H, BufferedImage.TYPE_INT_RGB);
    private final int[] pixels = new int[BUFFER_W * BUFFER_H];
    private boolean rendered;

    AuroraPanel(LayoutManager layout) {
        super(layout);
        setOpaque(true);
        setBackground(Theme.BG);
    }

    @Override
    protected void paintComponent(Graphics g) {
        if (!rendered) {
            renderAuroraFrame();
            rendered = true;
        }
        Graphics2D g2 = (Graphics2D) g.create();
        g2.setRenderingHint(RenderingHints.KEY_INTERPOLATION,
                RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        int w = getWidth();
        int h = getHeight();
        g2.drawImage(buffer, 0, 0, w, h, null);

        // 稀疏暗夜星尘，只在较暗的天区轻轻点亮。
        for (double[] star : STARS) {
            double twinkle = 0.55 + 0.45 * Math.sin(PHASE * 1.4 + star[2]);
            int alpha = (int) Math.round(14 + 22 * twinkle);
            g2.setColor(new Color(205, 224, 255, alpha));
            int sx = (int) Math.round(star[0] * w);
            int sy = (int) Math.round(star[1] * h);
            g2.fillRect(sx, sy, 1, 1);
        }
        g2.dispose();
    }

    private void renderAuroraFrame() {
        AuroraField.render(PHASE, BUFFER_W, BUFFER_H, pixels);
        buffer.setRGB(0, 0, BUFFER_W, BUFFER_H, pixels, 0, BUFFER_W);
    }
}
