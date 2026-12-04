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

    private static final int FADE_IN_MS = 300;
    private static final int MARK_START_MS = 140;
    private static final int MARK_DRAW_MS = 900;
    private static final int HOLD_MS = 1270;
    private static final int END_MS = 1500;
    /** 图标离屏渲染的倍率：画大一点再缩回来，边缘自然就柔了。 */
    private static final float MARK_SUPERSAMPLE = 2f;

    private final JFrame frame;
    private final BufferedImage aurora =
            new BufferedImage(BUFFER_W, BUFFER_H, BufferedImage.TYPE_INT_RGB);
    private final int[] pixels = new int[BUFFER_W * BUFFER_H];
    private Timer timer;
    private long startedAt;
    private boolean auroraReady;
    private java.awt.event.AWTEventListener skipListener;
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
        // 点一下就能跳过。既监听遮罩自己，也在 AWT 层兜底，
        // 免得鼠标事件被别的组件先吃掉。
        overlay.addMouseListener(new java.awt.event.MouseAdapter() {
            @Override
            public void mousePressed(java.awt.event.MouseEvent e) {
                overlay.finish();
            }
        });
        overlay.skipListener = event -> {
            if (event instanceof java.awt.event.MouseEvent mouse
                    && mouse.getID() == java.awt.event.MouseEvent.MOUSE_PRESSED) {
                overlay.finish();
            }
        };
        java.awt.Toolkit.getDefaultToolkit().addAWTEventListener(
                overlay.skipListener, java.awt.AWTEvent.MOUSE_EVENT_MASK);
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
        if (skipListener != null) {
            java.awt.Toolkit.getDefaultToolkit().removeAWTEventListener(skipListener);
            skipListener = null;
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

    private BufferedImage markLayerImage;

    /** 复用的图标离屏层；尺寸变化时重建。 */
    private BufferedImage markLayer(int px) {
        if (markLayerImage == null || markLayerImage.getWidth() != px) {
            markLayerImage = new BufferedImage(px, px, BufferedImage.TYPE_INT_ARGB);
        } else {
            Graphics2D clear = markLayerImage.createGraphics();
            clear.setComposite(AlphaComposite.Clear);
            clear.fillRect(0, 0, px, px);
            clear.dispose();
        }
        return markLayerImage;
    }

        /**
     * 把图标层缩到一半、做两遍 3×3 模糊再返回：内容小，代价可以忽略，
     * 放大回去就是一圈柔光。
     */
    private static BufferedImage softCopy(BufferedImage source, int size) {
        int small = Math.max(16, size / 2);
        BufferedImage tiny = new BufferedImage(small, small, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = tiny.createGraphics();
        try {
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION,
                    RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            g.drawImage(source, 0, 0, small, small, null);
        } finally {
            g.dispose();
        }
        int[] buf = tiny.getRGB(0, 0, small, small, null, 0, small);
        blurOnce(buf, small);
        blurOnce(buf, small);
        tiny.setRGB(0, 0, small, small, buf, 0, small);
        return tiny;
    }

    /** 就地做一遍 3×3 模糊（alpha 加权，避免透明边缘发黑）。 */
    private static void blurOnce(int[] pixels, int size) {
        int[] copy = pixels.clone();
        for (int y = 0; y < size; y++) {
            for (int x = 0; x < size; x++) {
                int a = 0;
                int r = 0;
                int g = 0;
                int b = 0;
                int n = 0;
                for (int dy = -1; dy <= 1; dy++) {
                    int yy = y + dy;
                    if (yy < 0 || yy >= size) {
                        continue;
                    }
                    for (int dx = -1; dx <= 1; dx++) {
                        int xx = x + dx;
                        if (xx < 0 || xx >= size) {
                            continue;
                        }
                        int argb = copy[yy * size + xx];
                        int alpha = (argb >>> 24) & 0xFF;
                        a += alpha;
                        r += ((argb >> 16) & 0xFF) * alpha / 255;
                        g += ((argb >> 8) & 0xFF) * alpha / 255;
                        b += (argb & 0xFF) * alpha / 255;
                        n++;
                    }
                }
                int alpha = a / n;
                if (alpha <= 0) {
                    pixels[y * size + x] = 0;
                    continue;
                }
                int rr = Math.min(255, r * 255 / a);
                int gg = Math.min(255, g * 255 / a);
                int bb = Math.min(255, b * 255 / a);
                pixels[y * size + x] = (alpha << 24) | (rr << 16) | (gg << 8) | bb;
            }
        }
    }
    /** AlphaComposite 的 alpha 必须在 0–1 之间。 */
    private static AlphaComposite composite(float alpha) {
        return AlphaComposite.SrcOver.derive(Math.max(0f, Math.min(1f, alpha)));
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
            double shown = markSize * (0.94 + 0.06 * appear);
            AffineTransform markTransform = g2.getTransform();

            // 先画在放大的离屏层里，再缩到目标尺寸贴上去：
            // 双线性缩小的过程顺便把硬边磨圆，跟极光的柔和感对得上。
            int layerPx = Math.max(96, (int) Math.round(markSize * MARK_SUPERSAMPLE));
            BufferedImage layer = markLayer(layerPx);
            Graphics2D lg = layer.createGraphics();
            try {
                lg.setRenderingHint(RenderingHints.KEY_ANTIALIASING,
                        RenderingHints.VALUE_ANTIALIAS_ON);
                lg.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL,
                        RenderingHints.VALUE_STROKE_PURE);
                lg.scale(layerPx / 100.0, layerPx / 100.0);
                OrigamiMark.paint(lg, drawProgress(), 1f);
            } finally {
                lg.dispose();
            }

            int size = (int) Math.round(shown);
            int x = (int) Math.round(w / 2.0 - size / 2.0);
            int y = (int) Math.round(h / 2.0 - size / 2.0);

            // 先铺一层模糊过的自己当柔光：边缘化开，和极光同一档软度。
            BufferedImage soft = softCopy(layer, size);
            int softSize = (int) Math.round(size * 1.08);
            g2.setComposite(composite(appear * 0.55f));
            g2.drawImage(soft, x - (softSize - size) / 2, y - (softSize - size) / 2,
                    softSize, softSize, null);

            // 本体压到 90% 不透明，硬边再退一点。
            g2.setComposite(composite(appear * 1.02f));
            g2.drawImage(layer, x, y, size, size, null);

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
