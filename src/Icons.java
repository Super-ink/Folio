import javax.swing.Icon;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.GradientPaint;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.LinearGradientPaint;
import java.awt.RenderingHints;
import java.awt.geom.Line2D;
import java.awt.geom.Path2D;
import java.awt.geom.RoundRectangle2D;

/** 程序里的小图标全部用 Graphics2D 画，避免依赖图片文件。 */
final class Icons {
    private Icons() {
    }

    private interface Painter {
        void paint(Graphics2D g);
    }

    private static Icon icon(int size, Painter painter) {
        return new Icon() {
            @Override
            public void paintIcon(java.awt.Component c, Graphics g, int x, int y) {
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g2.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
                g2.translate(x, y);
                double scale = size / 16.0;
                g2.scale(scale, scale);
                painter.paint(g2);
                g2.dispose();
            }

            @Override
            public int getIconWidth() {
                return size;
            }

            @Override
            public int getIconHeight() {
                return size;
            }
        };
    }

    private static void stroke(Graphics2D g, Color color) {
        g.setColor(color);
        g.setStroke(new BasicStroke(1.55f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
    }

    static Icon play(Color color, int size) {
        return icon(size, g -> {
            g.setColor(color);
            Path2D p = new Path2D.Double();
            p.moveTo(4.8, 3.3);
            p.lineTo(12.7, 8.0);
            p.lineTo(4.8, 12.7);
            p.closePath();
            g.fill(p);
        });
    }

    static Icon stop(Color color, int size) {
        return icon(size, g -> {
            g.setColor(color);
            g.fill(new RoundRectangle2D.Double(4.2, 4.2, 7.6, 7.6, 2.2, 2.2));
        });
    }

    static Icon plus(Color color, int size) {
        return icon(size, g -> {
            stroke(g, color);
            g.drawLine(8, 3, 8, 13);
            g.drawLine(3, 8, 13, 8);
        });
    }

    static Icon minus(Color color, int size) {
        return icon(size, g -> {
            stroke(g, color);
            g.drawLine(3, 8, 13, 8);
        });
    }

    /** 小下拉箭头，用于模板菜单。 */
    static Icon chevronDown(Color color, int size) {
        return icon(size, g -> {
            stroke(g, color);
            Path2D p = new Path2D.Double();
            p.moveTo(4.2, 6.2);
            p.lineTo(8.0, 10.0);
            p.lineTo(11.8, 6.2);
            g.draw(p);
        });
    }

    static Icon download(Color color, int size) {
        return icon(size, g -> {
            stroke(g, color);
            g.drawLine(8, 2, 8, 10);
            g.drawLine(4, 7, 8, 10);
            g.drawLine(12, 7, 8, 10);
            g.drawLine(3, 11, 3, 13);
            g.drawLine(3, 13, 13, 13);
            g.drawLine(13, 13, 13, 11);
        });
    }

    static Icon folder(Color color, int size) {
        return icon(size, g -> {
            stroke(g, color);
            Path2D p = new Path2D.Double();
            p.moveTo(2.2, 12.2);
            p.lineTo(2.2, 4.4);
            p.lineTo(6.1, 4.4);
            p.lineTo(7.5, 6.0);
            p.lineTo(13.8, 6.0);
            p.lineTo(13.8, 12.2);
            p.closePath();
            g.draw(p);
        });
    }

    /** 调试断点：实心圆点。 */
    static Icon breakpoint(Color color, int size) {
        return icon(size, g -> {
            g.setColor(color);
            g.fill(new java.awt.geom.Ellipse2D.Double(3.8, 3.8, 8.4, 8.4));
            g.setColor(Theme.alpha(color, 70));
            g.fill(new java.awt.geom.Ellipse2D.Double(1.8, 1.8, 12.4, 12.4));
            g.setColor(color);
            g.fill(new java.awt.geom.Ellipse2D.Double(4.2, 4.2, 7.6, 7.6));
        });
    }

    /** 开始调试：小虫子，和普通运行的三角区分开。 */
    static Icon bug(Color color, int size) {
        return icon(size, g -> {
            stroke(g, color);
            g.draw(new java.awt.geom.Ellipse2D.Double(4.8, 5.2, 6.4, 7.6));
            g.draw(new java.awt.geom.Ellipse2D.Double(5.8, 2.6, 4.4, 3.4));
            g.drawLine(8, 3, 7, 1);
            g.drawLine(8, 3, 9, 1);
            g.drawLine(5, 7, 2, 6);
            g.drawLine(5, 9, 2, 11);
            g.drawLine(11, 7, 14, 6);
            g.drawLine(11, 9, 14, 11);
            g.drawLine(6, 13, 5, 14);
            g.drawLine(10, 13, 11, 14);
        });
    }

    /** 单步跳过：越过一个点的弧形箭头。 */
    static Icon stepOver(Color color, int size) {
        return icon(size, g -> {
            stroke(g, color);
            Path2D p = new Path2D.Double();
            p.moveTo(2.2, 11.0);
            p.curveTo(4.0, 4.2, 10.2, 3.6, 13.0, 7.0);
            g.draw(p);
            Path2D head = new Path2D.Double();
            head.moveTo(10.3, 6.9);
            head.lineTo(13.1, 7.1);
            head.lineTo(12.1, 4.5);
            g.draw(head);
            g.setColor(color);
            g.fill(new java.awt.geom.Ellipse2D.Double(6.6, 11.5, 2.8, 2.8));
        });
    }

    /** 单步进入：向下进入一行。 */
    static Icon stepIn(Color color, int size) {
        return icon(size, g -> {
            stroke(g, color);
            g.drawLine(8, 2, 8, 9);
            g.drawLine(5, 7, 8, 9);
            g.drawLine(11, 7, 8, 9);
            g.drawLine(3, 13, 13, 13);
        });
    }

    /** 单步跳出：从一行向上离开。 */
    static Icon stepOut(Color color, int size) {
        return icon(size, g -> {
            stroke(g, color);
            g.drawLine(8, 13, 8, 6);
            g.drawLine(5, 9, 8, 6);
            g.drawLine(11, 9, 8, 6);
            g.drawLine(3, 3, 13, 3);
        });
    }

    static Icon lock(Color color, int size) {
        return icon(size, g -> {
            stroke(g, color);
            Path2D shackle = new Path2D.Double();
            shackle.moveTo(4.8, 7.3);
            shackle.lineTo(4.8, 5.4);
            shackle.curveTo(4.8, 2.9, 11.2, 2.9, 11.2, 5.4);
            shackle.lineTo(11.2, 7.3);
            g.draw(shackle);
            g.draw(new RoundRectangle2D.Double(3.4, 7.2, 9.2, 6.2, 2.0, 2.0));
            g.drawLine(8, 9, 8, 11);
        });
    }

    static Icon unlock(Color color, int size) {
        return icon(size, g -> {
            stroke(g, color);
            Path2D shackle = new Path2D.Double();
            shackle.moveTo(4.8, 7.3);
            shackle.lineTo(4.8, 5.4);
            shackle.curveTo(4.8, 2.9, 10.9, 2.7, 12.3, 4.7);
            g.draw(shackle);
            g.draw(new RoundRectangle2D.Double(3.4, 7.2, 9.2, 6.2, 2.0, 2.0));
            g.drawLine(8, 9, 8, 11);
        });
    }

    /** 应用标志：自由轮廓的四面折纸飞页（青绿 × 天蓝 × 深靛 × 珊瑚橙撞色渐变）。 */
    static Icon appMark(int size) {
        return new Icon() {
            @Override
            public void paintIcon(java.awt.Component c, Graphics g, int x, int y) {
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g2.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
                g2.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
                g2.translate(x, y);
                g2.scale(size / 100.0, size / 100.0);
                paintAppMarkVector(g2);
                g2.dispose();
            }

            @Override
            public int getIconWidth() {
                return size;
            }

            @Override
            public int getIconHeight() {
                return size;
            }
        };
    }

    static java.awt.image.BufferedImage appImage(int size) {
        // 4x 超采样并渐进缩放到目标尺寸，保证 16/24/32px 小图边缘丝滑清晰
        int ss = Math.max(size * 4, 256);
        java.awt.image.BufferedImage hi = new java.awt.image.BufferedImage(
                ss, ss, java.awt.image.BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = hi.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
        g.scale(ss / 100.0, ss / 100.0);
        paintAppMarkVector(g);
        g.dispose();

        if (ss == size) {
            return hi;
        }
        java.awt.image.BufferedImage cur = hi;
        int cw = ss;
        while (cw / 2 >= size && cw > size * 2) {
            int nw = cw / 2;
            cur = scaleImage(cur, nw, nw);
            cw = nw;
        }
        return scaleImage(cur, size, size);
    }

    private static java.awt.image.BufferedImage scaleImage(
            java.awt.image.BufferedImage src, int w, int h) {
        java.awt.image.BufferedImage dst = new java.awt.image.BufferedImage(
                w, h, java.awt.image.BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = dst.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION,
                RenderingHints.VALUE_INTERPOLATION_BICUBIC);
        g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
        g.drawImage(src, 0, 0, w, h, null);
        g.dispose();
        return dst;
    }

    private static void paintAppMarkVector(Graphics2D g) {
        // 画家算法叠层：底层折面略微内收于上层折面之下，避免任何缩放倍率下接缝露底。
        // 1. 中央高脊折面（天蓝 -> 钴蓝 -> 靛紫）
        Path2D spine = roundedPolygon(new double[][]{
                {39.2, 12.6},
                {64.5, 24.5},
                {46.2, 86.2},
                {42.0, 44.0}
        }, 3.4);
        g.setPaint(new LinearGradientPaint(38f, 12f, 58f, 84f,
                new float[]{0f, 0.52f, 1f},
                new Color[]{new Color(0x9AE0FF), new Color(0x5E8EFF), new Color(0x5A54E8)}));
        g.fill(spine);

        // 2. 左下底折面（深皇家蓝 -> 深靛紫）
        Path2D lowFold = roundedPolygon(new double[][]{
                {10.5, 55.5},
                {46.5, 42.5},
                {46.5, 87.5},
                {23.0, 77.5}
        }, 3.5);
        g.setPaint(new LinearGradientPaint(12f, 55f, 46f, 88f,
                new float[]{0f, 1f},
                new Color[]{new Color(0x2E54B5), new Color(0x5548E8)}));
        g.fill(lowFold);

        // 3. 左上飞翼（电光青 -> 薄荷翡翠）
        Path2D leftWing = roundedPolygon(new double[][]{
                {10.5, 55.5},
                {38.5, 11.5},
                {50.5, 41.5}
        }, 3.6);
        g.setPaint(new LinearGradientPaint(12f, 55f, 44f, 14f,
                new float[]{0f, 0.55f, 1f},
                new Color[]{new Color(0x1FD4F0), new Color(0x38E4C8), new Color(0x7CF0C2)}));
        g.fill(leftWing);

        // 右翼投射到中央折脊上的柔和折影
        Path2D wingShadow = new Path2D.Double();
        wingShadow.moveTo(46.5, 44.0);
        wingShadow.lineTo(59.0, 41.0);
        wingShadow.lineTo(53.0, 66.5);
        wingShadow.lineTo(46.5, 64.5);
        wingShadow.closePath();
        g.setPaint(new LinearGradientPaint(46.5f, 44f, 54f, 66f,
                new float[]{0f, 1f},
                new Color[]{new Color(14, 18, 42, 85), new Color(14, 18, 42, 0)}));
        g.fill(wingShadow);

        // 4. 右前展翼（珊瑚粉 -> 蜜桃橙 -> 暖琥珀）
        Path2D rightWing = roundedPolygon(new double[][]{
                {46.5, 44.0},
                {90.0, 32.0},
                {70.0, 69.5},
                {46.5, 63.0}
        }, 4.0);
        g.setPaint(new LinearGradientPaint(46.5f, 45f, 89f, 50f,
                new float[]{0f, 0.52f, 1f},
                new Color[]{new Color(0xFF6B8B), new Color(0xFF8F6B), new Color(0xFFC45E)}));
        g.fill(rightWing);

        // 主折痕微弱高光，增强折纸立体感
        g.setStroke(new BasicStroke(1.0f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g.setColor(new Color(255, 255, 255, 100));
        g.draw(new Line2D.Double(38.9, 13.6, 48.2, 39.2));
        g.setColor(new Color(255, 245, 225, 75));
        g.draw(new Line2D.Double(48.5, 44.3, 87.5, 33.2));
    }

    private static Path2D roundedPolygon(double[][] pts, double radius) {
        Path2D path = new Path2D.Double();
        int n = pts.length;
        for (int i = 0; i < n; i++) {
            double[] prev = pts[(i - 1 + n) % n];
            double[] curr = pts[i];
            double[] next = pts[(i + 1) % n];
            double dx1 = prev[0] - curr[0];
            double dy1 = prev[1] - curr[1];
            double len1 = Math.hypot(dx1, dy1);
            double dx2 = next[0] - curr[0];
            double dy2 = next[1] - curr[1];
            double len2 = Math.hypot(dx2, dy2);
            double r1 = Math.min(radius, len1 * 0.42);
            double r2 = Math.min(radius, len2 * 0.42);
            double x1 = curr[0] + dx1 / len1 * r1;
            double y1 = curr[1] + dy1 / len1 * r1;
            double x2 = curr[0] + dx2 / len2 * r2;
            double y2 = curr[1] + dy2 / len2 * r2;
            if (i == 0) {
                path.moveTo(x1, y1);
            } else {
                path.lineTo(x1, y1);
            }
            path.quadTo(curr[0], curr[1], x2, y2);
        }
        path.closePath();
        return path;
    }
}
