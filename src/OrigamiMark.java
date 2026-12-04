import java.awt.AlphaComposite;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.LinearGradientPaint;
import java.awt.Paint;
import java.awt.RenderingHints;
import java.awt.geom.FlatteningPathIterator;
import java.awt.geom.Line2D;
import java.awt.geom.Path2D;
import java.awt.geom.PathIterator;
import java.awt.geom.Point2D;
import java.util.ArrayList;
import java.util.List;

/**
 * Folio 的折纸飞页标志，可以「一笔一笔画出来」。
 *
 * 照着 design/图标/folio-origami.svg 的五个面 + 两道高光，用 Graphics2D 重画：
 * 坐标仍是 SVG 的 0–100 空间，调用方自己缩放。
 * 每个面先沿着轮廓描线、再淡入填充，所以传进去一个 0–1 的进度就能演成绘制过程。
 */
final class OrigamiMark {
    /** 描线与填充各占一个面时长的比例。 */
    private static final float STROKE_SHARE = 0.62f;
    private static final float STROKE_WIDTH = 0.5f;
    /** 补缝时把面放大的比例。 */
    private static final float SEAM_EXPAND = 1.012f;

    private OrigamiMark() {
    }

    private record Facet(Path2D path, Paint paint, double[] points, double length) {
    }

    private static Facet[] facets;
    private static Line2D.Double[] highlights;

    /**
     * 在 0–100 的坐标系里画标志。
     *
     * @param progress 0 = 一笔未画，1 = 画完
     * @param alpha    整体不透明度（用来配合淡入）
     */
    static void paint(Graphics2D g, float progress, float alpha) {
        ensureBuilt();
        float p = Math.max(0f, Math.min(1f, progress));
        // 所有面共用同一条时间线：一起描轮廓，一起铺色。
        float drawn = Math.min(1f, p / STROKE_SHARE);
        float filled = Math.min(1f, Math.max(0f,
                (p - STROKE_SHARE * 0.72f) / (1f - STROKE_SHARE * 0.72f)));

        Graphics2D g2 = (Graphics2D) g.create();
        try {
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING,
                    RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL,
                    RenderingHints.VALUE_STROKE_PURE);
            BasicStroke outlineStroke = new BasicStroke(STROKE_WIDTH,
                    BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND);
            BasicStroke seamStroke = new BasicStroke(0.7f,
                    BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND);

            for (Facet facet : facets) {
                // 描线：沿着轮廓走一遍。颜色铺上去之后线条逐渐退场，
                // 不然画完会留一圈白边，看着发硬。
                float strokeAlpha = alpha * 0.85f * (1f - filled);
                if (drawn > 0f && strokeAlpha > 0.01f) {
                    g2.setComposite(composite(strokeAlpha));
                    g2.setStroke(outlineStroke);
                    g2.setColor(hex(0xF2F7FF));
                    strokePartial(g2, facet, drawn);
                }
                // 填充：描线过半后跟上。填完再沿着边描一圈同色，
                // 把相邻面之间那条抗锯齿留下的发丝缝补上。
                if (filled > 0f) {
                    g2.setComposite(composite(alpha * filled));
                    g2.setPaint(facet.paint());
                    g2.fill(facet.path());
                    if (filled > 0.6f) {
                        // 补缝：把同一个面放大千分之几再填一次。
                        // 用同色描边会在边上留一圈亮边，放大填充不会。
                        java.awt.geom.AffineTransform old = g2.getTransform();
                        g2.translate(50, 50);
                        g2.scale(SEAM_EXPAND, SEAM_EXPAND);
                        g2.translate(-50, -50);
                        g2.fill(facet.path());
                        g2.setTransform(old);
                    }
                }
            }

            // 折痕高光最后补上
            float lines = Math.max(0f, (p - 0.86f) / 0.14f);
            if (lines > 0f) {
                g2.setComposite(composite(alpha * lines));
                g2.setColor(new Color(1f, 1f, 1f, 0.24f));
                g2.draw(highlights[0]);
                g2.setColor(new Color(1f, 0.96f, 0.88f, 0.20f));
                g2.draw(highlights[1]);
            }
        } finally {
            g2.dispose();
        }
    }

    /** AlphaComposite 的 alpha 必须在 0–1，越界会直接抛异常把整帧画废。 */
    private static AlphaComposite composite(float alpha) {
        return AlphaComposite.SrcOver.derive(Math.max(0f, Math.min(1f, alpha)));
    }

    /** 只画轮廓的前 frac 段（按长度算）。 */
    private static void strokePartial(Graphics2D g, Facet facet, float frac) {
        double[] points = facet.points();
        double target = facet.length() * frac;
        double walked = 0;
        for (int i = 2; i < points.length; i += 2) {
            double x1 = points[i - 2];
            double y1 = points[i - 1];
            double x2 = points[i];
            double y2 = points[i + 1];
            double segment = Math.hypot(x2 - x1, y2 - y1);
            if (walked + segment <= target) {
                g.draw(new Line2D.Double(x1, y1, x2, y2));
                walked += segment;
            } else if (walked < target && segment > 0) {
                double t = (target - walked) / segment;
                g.draw(new Line2D.Double(x1, y1, x1 + (x2 - x1) * t, y1 + (y2 - y1) * t));
                break;
            } else {
                break;
            }
        }
    }

    private static void ensureBuilt() {
        if (facets != null) {
            return;
        }
        facets = new Facet[]{
                build(spine(), new LinearGradientPaint(
                        new Point2D.Double(38, 12), new Point2D.Double(58, 84),
                        new float[]{0f, 0.52f, 1f},
                        new Color[]{hex(0x9AE0FF), hex(0x5E8EFF), hex(0x5A54E8)})),
                build(lower(), new LinearGradientPaint(
                        new Point2D.Double(12, 55), new Point2D.Double(46, 88),
                        new float[]{0f, 1f},
                        new Color[]{hex(0x2E54B5), hex(0x5548E8)})),
                build(leftWing(), new LinearGradientPaint(
                        new Point2D.Double(12, 55), new Point2D.Double(44, 14),
                        new float[]{0f, 0.55f, 1f},
                        new Color[]{hex(0x1FD4F0), hex(0x38E4C8), hex(0x7CF0C2)})),
                build(seamShadow(), new LinearGradientPaint(
                        new Point2D.Double(46.5, 44), new Point2D.Double(54, 66),
                        new float[]{0f, 1f},
                        new Color[]{rgba(0x0E122A, 0.33f), rgba(0x0E122A, 0f)})),
                build(rightWing(), new LinearGradientPaint(
                        new Point2D.Double(46.5, 45), new Point2D.Double(89, 50),
                        new float[]{0f, 0.52f, 1f},
                        new Color[]{hex(0xFF6B8B), hex(0xFF8F6B), hex(0xFFC45E)}))
        };
        highlights = new Line2D.Double[]{
                new Line2D.Double(38.9, 13.6, 48.2, 39.2),
                new Line2D.Double(48.5, 44.3, 87.5, 33.2)
        };
    }

    /** 把曲线打散成折线，方便按长度取前一段来描。 */
    private static Facet build(Path2D path, Paint paint) {
        List<Double> flat = new ArrayList<>();
        PathIterator it = new FlatteningPathIterator(path.getPathIterator(null), 0.35);
        double[] coords = new double[6];
        double firstX = 0;
        double firstY = 0;
        while (!it.isDone()) {
            int type = it.currentSegment(coords);
            if (type == PathIterator.SEG_MOVETO) {
                firstX = coords[0];
                firstY = coords[1];
                flat.add(firstX);
                flat.add(firstY);
            } else if (type == PathIterator.SEG_LINETO) {
                flat.add(coords[0]);
                flat.add(coords[1]);
            } else if (type == PathIterator.SEG_CLOSE) {
                flat.add(firstX);
                flat.add(firstY);
            }
            it.next();
        }
        double[] points = new double[flat.size()];
        double total = 0;
        for (int i = 0; i < points.length; i++) {
            points[i] = flat.get(i);
            if (i >= 2 && i % 2 == 1) {
                total += Math.hypot(points[i] - points[i - 2], points[i - 1] - points[i - 3]);
            }
        }
        return new Facet(path, paint, points, total);
    }

    private static Path2D spine() {
        Path2D p = new Path2D.Double();
        p.moveTo(39.50, 15.99);
        p.quadTo(39.20, 12.60, 42.28, 14.05);
        p.lineTo(61.42, 23.05);
        p.quadTo(64.50, 24.50, 63.53, 27.76);
        p.lineTo(47.17, 82.94);
        p.quadTo(46.20, 86.20, 45.86, 82.82);
        p.lineTo(42.34, 47.38);
        p.quadTo(42.00, 44.00, 41.70, 40.61);
        p.closePath();
        return p;
    }

    private static Path2D lower() {
        Path2D p = new Path2D.Double();
        p.moveTo(12.23, 58.54);
        p.quadTo(10.50, 55.50, 13.79, 54.31);
        p.lineTo(43.21, 43.69);
        p.quadTo(46.50, 42.50, 46.50, 46.00);
        p.lineTo(46.50, 84.00);
        p.quadTo(46.50, 87.50, 43.28, 86.13);
        p.lineTo(26.22, 78.87);
        p.quadTo(23.00, 77.50, 21.27, 74.46);
        p.closePath();
        return p;
    }

    private static Path2D leftWing() {
        Path2D p = new Path2D.Double();
        p.moveTo(13.90, 54.31);
        p.quadTo(10.50, 55.50, 12.43, 52.46);
        p.lineTo(36.57, 14.54);
        p.quadTo(38.50, 11.50, 39.84, 14.84);
        p.lineTo(49.16, 38.16);
        p.quadTo(50.50, 41.50, 47.10, 42.69);
        p.closePath();
        return p;
    }

    private static Path2D seamShadow() {
        Path2D p = new Path2D.Double();
        p.moveTo(46.50, 44.00);
        p.lineTo(59.00, 41.00);
        p.lineTo(53.00, 66.50);
        p.lineTo(46.50, 64.50);
        p.closePath();
        return p;
    }

    private static Path2D rightWing() {
        Path2D p = new Path2D.Double();
        p.moveTo(46.50, 48.00);
        p.quadTo(46.50, 44.00, 50.36, 42.94);
        p.lineTo(86.14, 33.06);
        p.quadTo(90.00, 32.00, 88.12, 35.53);
        p.lineTo(71.88, 65.97);
        p.quadTo(70.00, 69.50, 66.14, 68.43);
        p.lineTo(50.36, 64.07);
        p.quadTo(46.50, 63.00, 46.50, 59.00);
        p.closePath();
        return p;
    }

    private static Color hex(int rgb) {
        return new Color(rgb);
    }

    private static Color rgba(int rgb, float alpha) {
        return new Color((rgb >> 16) & 0xFF, (rgb >> 8) & 0xFF, rgb & 0xFF,
                Math.round(alpha * 255));
    }
}
