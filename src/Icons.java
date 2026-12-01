import javax.swing.Icon;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.GradientPaint;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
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

    /** 应用标志：与界面同色系的蓝色渐变圆角块，深蓝代码括号与运行三角。 */
    static Icon appMark(int size) {
        return new Icon() {
            @Override
            public void paintIcon(java.awt.Component c, Graphics g, int x, int y) {
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g2.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
                g2.translate(x, y);
                float scale = size / 32f;
                g2.scale(scale, scale);

                // 与 Theme.ACCENT 同色系，无外框、无深色内面板
                g2.setPaint(new GradientPaint(0, 0, new Color(0x8DB5FF),
                        32, 32, new Color(0x4D7EF0)));
                g2.fillRoundRect(0, 0, 32, 32, 9, 9);

                // 深蓝色代码括号
                g2.setColor(new Color(0x0D1F3D));
                g2.setStroke(new BasicStroke(2.2f, BasicStroke.CAP_ROUND,
                        BasicStroke.JOIN_ROUND));
                Path2D left = new Path2D.Double();
                left.moveTo(9.0, 9.8);
                left.lineTo(5.4, 16.0);
                left.lineTo(9.0, 22.2);
                g2.draw(left);
                Path2D right = new Path2D.Double();
                right.moveTo(23.0, 9.8);
                right.lineTo(26.6, 16.0);
                right.lineTo(23.0, 22.2);
                g2.draw(right);

                // 运行三角也用同一深蓝色
                Path2D play = new Path2D.Double();
                play.moveTo(12.1, 9.6);
                play.lineTo(21.6, 16.0);
                play.lineTo(12.1, 22.4);
                play.closePath();
                g2.fill(play);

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
        java.awt.image.BufferedImage image = new java.awt.image.BufferedImage(
                size, size, java.awt.image.BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = image.createGraphics();
        appMark(size).paintIcon(null, g, 0, 0);
        g.dispose();
        return image;
    }
}
