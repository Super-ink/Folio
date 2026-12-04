/**
 * 极光场的像素生成器。
 *
 * 逐像素算出三道极光帘幕叠在午夜底色上的颜色，写进调用方给的缓冲区。
 * 坐标全部归一化，所以同一套公式既能生成窗口背景（200×112），
 * 也能生成启动动画用的更大一点的低分辨率帧；拿到结果后双线性铺开即可。
 */
final class AuroraField {
    private AuroraField() {
    }

    /**
     * @param t      相位（秒级累计值），决定帘幕飘到哪里
     * @param w      缓冲区宽
     * @param h      缓冲区高
     * @param pixels 长度为 w*h 的输出，写 ARGB 里的 0xRRGGBB
     */
    static void render(double t, int w, int h, int[] pixels) {
        // 预先按 x 算好三道极光光幕的中心高度与水平亮度波，内层 y 循环只做轻量乘加。
        double[] y1 = new double[w];
        double[] y2 = new double[w];
        double[] y3 = new double[w];
        double[] m1 = new double[w];
        double[] m2 = new double[w];
        double[] m3 = new double[w];

        for (int x = 0; x < w; x++) {
            double u = (double) x / (w - 1);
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

        for (int y = 0; y < h; y++) {
            double v = (double) y / (h - 1);
            // 深邃午夜夜空底色：顶部更深、底部略带靛蓝
            double baseR = 9.0 + 5.0 * v;
            double baseG = 12.0 + 6.5 * v;
            double baseB = 20.0 + 11.0 * v;
            int rowOffset = y * w;

            for (int x = 0; x < w; x++) {
                // 非对称垂直衰减：下边缘相对凝练、上方余晖向上弥散，模拟真实极光帘幕。
                double d1 = v - y1[x];
                double w1 = curtainFalloff(d1, 0.20, 0.095) * m1[x] * 0.46;

                double d2 = v - y2[x];
                double w2 = curtainFalloff(d2, 0.24, 0.125) * m2[x] * 0.44;

                double d3 = v - y3[x];
                double w3 = curtainFalloff(d3, 0.26, 0.15) * m3[x] * 0.36;

                // 颜色混合（青碧 #1FE0BA、钴蓝 #5A8CFF、紫粉 #B27AFF / 微珊瑚）
                double u = (double) x / (w - 1);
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
        int value = (int) Math.round(mapped * 255.0);
        return Math.max(0, Math.min(255, value));
    }
}
