package com.videosearch.android;

import android.graphics.Bitmap;

/**
 * 把一段文本画成二维码位图，供电视端「扫码输入」使用。
 * 使用自带的 QrCode 编码器，不依赖任何第三方库。
 */
public final class QrBitmap {

    private QrBitmap() {
    }

    /**
     * @param text   二维码内容（这里是手机要打开的输入页地址）
     * @param sizePx 期望边长（像素），实际边长会按二维码模块数取整
     * @param fg     前景色（深色模块）
     * @param bg     背景色（浅色模块与静默区）
     */
    public static Bitmap render(String text, int sizePx, int fg, int bg) {
        boolean[][] m = QrCode.buildAuto(text, 0);   // EC 级别 L，短地址足够
        int n = m.length;
        int quiet = 4;                               // 四周留 4 个模块的静默区，便于识别
        int total = n + quiet * 2;
        int scale = Math.max(2, sizePx / total);
        int dim = total * scale;
        int[] px = new int[dim * dim];
        for (int y = 0; y < dim; y++) {
            int mr = y / scale - quiet;
            for (int x = 0; x < dim; x++) {
                int mc = x / scale - quiet;
                boolean dark = mr >= 0 && mc >= 0 && mr < n && mc < n && m[mr][mc];
                px[y * dim + x] = dark ? fg : bg;
            }
        }
        Bitmap b = Bitmap.createBitmap(dim, dim, Bitmap.Config.ARGB_8888);
        b.setPixels(px, 0, dim, 0, 0, dim, dim);
        return b;
    }
}
