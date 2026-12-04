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
            renderAuroraFrame(PHASE);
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

    private void renderAuroraFrame(double t) {
        // 预先按 x 算好三道极光光幕的中心高度与水平亮度波，内层 y 循环只做轻量乘加。
        double[] y1 = new double[BUFFER_W];
        double[] y2 = new double[BUFFER_W];
        double[] y3 = new double[BUFFER_W];
        double[] m1 = new double[BUFFER_W];
        double[] m2 = new double[BUFFER_W];
        double[] m3 = new double[BUFFER_W];

        for (int x = 0; x < BUFFER_W; x++) {
            double u = (double) x / (BUFFER_W - 1);
            // 光幕 1：青碧极光主带（左上方倾泻向中右）
            y1[x] = 0.24 + 0.11 * Math.sin(u * 3.2 + t * 0.55)
                    + 0.05 * Math.cos(u * 6.7 - t * 0.38);
            double shimmer1 = 0.84 + 0.16 * Math.sin(u * 17.0 + t * 0.9 + Math.sin(u * 4.5));
            m1[x] = (0.42 + 0.58 * (0.5 + 0.5 * Math.sin(u * 2.5 - t * 0.42))) * shimmer1;

            // 光幕 2：电光靛蓝流光带（贯通中上部）
            y2[x] = 0.36 + 0.13 * Math.cos(u * 2.7 - t * 0.48)
                    + 0.06 * Math.sin(u * 5.9 + t * 0.31);
            double shimmer2 = 0.85 + 0.15 * Math.cos(u * 14.0 - t * 0.75);
            m2[x] = (0.38 + 0.62 * (0.5 + 0.5 * Math.cos(u * 2.1 + t * 0.36))) * shimmer2;

            // 光幕 3：紫罗兰与微弱珊瑚霞光（右下方与中右呼吸游走）
            y3[x] = 0.64 + 0.12 * Math.sin(u * 2.9 - t * 0.41 + 1.2)
                    + 0.05 * Math.cos(u * 5.3 + t * 0.52);
            m3[x] = (0.32 + 0.68 * (0.5 + 0.5 * Math.sin(u * 2.2 - t * 0.29 + 2.1)))
                    * (0.35 + 0.65 * Math.pow(u, 0.75));
        }

        for (int y = 0; y < BUFFER_H; y++) {
            double v = (double) y / (BUFFER_H - 1);
            // 深邃午夜夜空底色：顶部更深、底部略带靛蓝
            double baseR = 9.0 + 5.0 * v;
            double baseG = 12.0 + 6.5 * v;
            double baseB = 20.0 + 11.0 * v;
            int rowOffset = y * BUFFER_W;

            for (int x = 0; x < BUFFER_W; x++) {
                // 非对称垂直衰减：下边缘相对凝练、上方余晖向上弥散，模拟真实极光帘幕。
                double d1 = v - y1[x];
                double w1 = curtainFalloff(d1, 0.20, 0.095) * m1[x] * 0.46;

                double d2 = v - y2[x];
                double w2 = curtainFalloff(d2, 0.24, 0.125) * m2[x] * 0.44;

                double d3 = v - y3[x];
                double w3 = curtainFalloff(d3, 0.26, 0.15) * m3[x] * 0.36;

                // 颜色混合（青碧 #1FE0BA、钴蓝 #5A8CFF、紫粉 #B27AFF / 微珊瑚）
                double u = (double) x / (BUFFER_W - 1);
                double r = baseR + w1 * (24.0 + 18.0 * u) + w2 * 78.0 + w3 * (168.0 + 52.0 * u);
                double gAcc = baseG + w1 * (212.0 - 25.0 * u) + w2 * 134.0 + w3 * (96.0 + 18.0 * u);
                double b = baseB + w1 * (186.0 + 36.0 * u) + w2 * 252.0 + w3 * (238.0 - 65.0 * u);

                // 柔和色调映射，防止叠加过曝。
                int ir = toneMap(r);
                int ig = toneMap(gAcc);
                int ib = toneMap(b);
                pixels[rowOffset + x] = (ir << 16) | (ig << 8) | ib;
            }
        }
        buffer.setRGB(0, 0, BUFFER_W, BUFFER_H, pixels, 0, BUFFER_W);
    }

    private static double curtainFalloff(double dy, double sigmaUp, double sigmaDown) {
        double sigma = dy < 0.0 ? sigmaUp : sigmaDown;
        double n = dy / sigma;
        double sq = n * n;
        if (sq > 9.0) {
            return 0.0;
        }
        return Math.exp(-sq);
    }

    private static int toneMap(double channel) {
        double normalized = channel / 255.0;
        double mapped = normalized / (1.0 + normalized * 0.28);
        int v = (int) Math.round(mapped * 255.0);
        return Math.max(0, Math.min(255, v));
    }
}
