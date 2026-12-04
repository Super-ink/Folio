import javax.swing.JComponent;
import javax.swing.JFrame;
import javax.swing.Timer;
import java.awt.AlphaComposite;
import java.awt.Color;
import java.awt.Composite;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RadialGradientPaint;
import java.awt.RenderingHints;
import java.awt.geom.AffineTransform;
import java.awt.geom.Ellipse2D;
import java.awt.image.BufferedImage;

/**
 * 启动动画：盖在主窗口上的一层全屏遮罩。
 *
 * 它不另开窗口，所以主窗口一出现就拿到焦点；动画在低分辨率缓冲里逐帧生成极光，
 * 中间的折纸标志一笔一笔画出来，最后淡黑撤掉，露出底下的界面。
 * 用 {@code -Dfolio.splash=off} 可以关掉。
 */
final class LaunchOverlay extends JComponent {
    private static final int BUFFER_W = 240;
    private static final int BUFFER_H = 135;
    private static final int TICK_MS = 50;
    /** 极光只算一帧：开场动画很短，没必要为它每帧重算。 */
    private static final double PHASE = 1.35;

    private static final int FADE_IN_MS = 260;
    private static final int MARK_START_MS = 120;
    private static final int MARK_DRAW_MS = 720;
    private static final int HOLD_MS = 900;
    private static final int END_MS = 1180;

    private final JFrame frame;
    private final BufferedImage aurora =
            new BufferedImage(BUFFER_W, BUFFER_H, BufferedImage.TYPE_INT_RGB);
    private final int[] pixels = new int[BUFFER_W * BUFFER_H];
    private Timer timer;
    private long startedAt;
    private boolean auroraReady;
    private boolean fadingOut;

    private LaunchOverlay(JFrame frame) {
        this.frame = frame;
        setOpaque(true);
        // 不给底色的话，显示窗口的第一帧会先露出 L&F 的浅色底，闪一下白。
        setBackground(Theme.BG);
        setFocusable(false);
    }

    /** 盖到主窗口上；返回 null 表示这次不播动画。 */
    static LaunchOverlay install(JFrame frame) {
        if ("off".equalsIgnoreCase(System.getProperty("folio.splash", "on"))) {
            return null;
        }
        LaunchOverlay overlay = new LaunchOverlay(frame);
        frame.setGlassPane(overlay);
        overlay.setVisible(true);
        return overlay;
    }

    /** 主窗口显示之后再调用：时钟从现在开始，前面没有别的窗口打扰。 */
    void start() {
        startedAt = System.nanoTime();
        timer = new Timer(TICK_MS, e -> tick());
        timer.start();
    }

    private long elapsed() {
        if (startedAt == 0L) {
            return 0L;
        }
        return (System.nanoTime() - startedAt) / 1_000_000L;
    }

    private void tick() {
        long now = elapsed();
        if (now >= HOLD_MS) {
            fadingOut = true;
        }
        if (now >= END_MS) {
            finish();
            return;
        }
        repaint();
    }

    private void finish() {
        if (timer != null) {
            timer.stop();
        }
        setVisible(false);
        frame.setGlassPane(new JComponent() {
        });
    }

    private float fadeIn() {
        return Math.min(1f, elapsed() / (float) FADE_IN_MS);
    }

    private float fadeOut() {
        if (!fadingOut) {
            return 0f;
        }
        return Math.min(1f, (elapsed() - HOLD_MS) / (float) (END_MS - HOLD_MS));
    }

    private float drawProgress() {
        long now = elapsed() - MARK_START_MS;
        return Math.max(0f, Math.min(1f, now / (float) MARK_DRAW_MS));
    }

    /** 简单缓出，让淡入不那么僵。 */
    private static float ease(float t) {
        float inverse = 1f - t;
        return 1f - inverse * inverse * inverse;
    }

    @Override
    protected void paintComponent(Graphics g) {
        Graphics2D g2 = (Graphics2D) g.create();
        try {
            g2.setRenderingHint(RenderingHints.KEY_INTERPOLATION,
                    RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING,
                    RenderingHints.VALUE_ANTIALIAS_ON);
            int w = getWidth();
            int h = getHeight();

            if (!auroraReady) {
                AuroraField.render(PHASE, BUFFER_W, BUFFER_H, pixels);
                aurora.setRGB(0, 0, BUFFER_W, BUFFER_H, pixels, 0, BUFFER_W);
                auroraReady = true;
            }
            g2.drawImage(aurora, 0, 0, w, h, null);

            float appear = ease(fadeIn());
            Composite original = g2.getComposite();

            // 一圈很淡的光晕，让标志不像贴纸。
            int glowSize = (int) (Math.min(w, h) * 0.46);
            g2.setComposite(AlphaComposite.SrcOver.derive(0.55f * appear));
            g2.setPaint(new RadialGradientPaint(
                    new java.awt.geom.Point2D.Float(w / 2f, h / 2f),
                    glowSize / 2f, new float[]{0f, 0.55f, 1f},
                    new Color[]{new Color(122, 162, 247, 66),
                            new Color(94, 142, 255, 26),
                            new Color(0, 0, 0, 0)}));
            g2.fill(new Ellipse2D.Float(w / 2f - glowSize / 2f, h / 2f - glowSize / 2f,
                    glowSize, glowSize));

            // 标志：一笔一笔画出来（描轮廓 → 铺色），同时跟着整体淡入。
            double markSize = Math.min(w, h) * 0.26;
            double scale = (0.94 + 0.06 * appear) * markSize / 100.0;
            AffineTransform markTransform = g2.getTransform();
            g2.translate(w / 2.0, h / 2.0);
            g2.scale(scale, scale);
            g2.translate(-50, -50);
            OrigamiMark.paint(g2, drawProgress(), Math.min(1f, appear * 1.15f));

            float out = fadeOut();
            if (out > 0f) {
                // 退场遮罩必须回到屏幕坐标系再画，否则会跟着图标的缩放被裁掉一半。
                g2.setTransform(markTransform);
                g2.setComposite(original);
                g2.setColor(new Color(0f, 0f, 0f, Math.min(1f, out)));
                g2.fillRect(0, 0, w, h);
            }
        } finally {
            g2.dispose();
        }
    }
}
