package com.videosearch.android;

import android.app.Activity;
import android.app.AlertDialog;
import android.graphics.Bitmap;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

/**
 * 「扫码输入」弹窗：电视端把输入框搬到手机上。
 *
 * 弹窗里显示一个二维码（内容是本机局域网地址），手机扫码后在手机上输入文字，
 * 点「发送到电视」，文字就会回填到电视上对应的输入框。
 */
public final class ScanInputDialog {

    /** 手机上把内容发过来之后回调，运行在 UI 线程 */
    public interface OnText {
        void onText(String text);
    }

    private ScanInputDialog() {
    }

    public static void show(final Activity a, final String fieldName, final OnText cb) {
        final String ip = Lan.ipv4();
        if (ip == null) {
            Toast.makeText(a, "没有检测到局域网地址，请确认本设备已连上网络（WiFi 或网线）",
                    Toast.LENGTH_LONG).show();
            return;
        }
        final TvInputServer srv = TvInputServer.get(a);
        int port = srv.start();
        if (port <= 0) {
            Toast.makeText(a, "本机扫码服务启动失败，请稍后再试", Toast.LENGTH_LONG).show();
            return;
        }
        final String url = "http://" + ip + ":" + port + "/";

        float d = a.getResources().getDisplayMetrics().density;
        int px = (int) (216 * d);
        Bitmap qr = QrBitmap.render(url, px, 0xFF000000, 0xFFFFFFFF);

        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        int pad = (int) (18 * d);
        box.setPadding(pad, pad, pad, pad);

        ImageView iv = new ImageView(a);
        iv.setImageBitmap(qr);
        iv.setAdjustViewBounds(true);
        LinearLayout.LayoutParams ip0 = new LinearLayout.LayoutParams(px, px);
        ip0.gravity = Gravity.CENTER_HORIZONTAL;
        iv.setLayoutParams(ip0);
        box.addView(iv);

        TextView t1 = new TextView(a);
        t1.setText("手机扫码，在手机上输入「" + (fieldName == null ? "" : fieldName) + "」后点「发送到电视」");
        t1.setTextSize(14);
        t1.setTextColor(0xFFE8ECF2);
        t1.setGravity(Gravity.CENTER);
        t1.setPadding(0, (int) (12 * d), 0, (int) (4 * d));
        box.addView(t1);

        TextView t2 = new TextView(a);
        t2.setText(url);
        t2.setTextSize(13);
        t2.setTextColor(0xFF3D6BFF);
        t2.setGravity(Gravity.CENTER);
        box.addView(t2);

        final TextView t3 = new TextView(a);
        t3.setText("等待手机输入…");
        t3.setTextSize(13);
        t3.setTextColor(0xFF8A93A3);
        t3.setGravity(Gravity.CENTER);
        t3.setPadding(0, (int) (8 * d), 0, 0);
        box.addView(t3);

        final AlertDialog dlg = new AlertDialog.Builder(a)
                .setTitle("扫码输入")
                .setView(box)
                .setNegativeButton("取消", null)
                .create();
        dlg.show();

        final long since = srv.seq();
        final Handler h = new Handler(Looper.getMainLooper());
        final Runnable[] holder = new Runnable[1];
        holder[0] = new Runnable() {
            @Override
            public void run() {
                if (!dlg.isShowing()) return;
                String got = srv.lastText();
                if (srv.seq() > since && got != null && !got.trim().isEmpty()) {
                    if (cb != null) cb.onText(got.trim());
                    dlg.dismiss();
                    return;
                }
                h.postDelayed(holder[0], 700);
            }
        };
        h.postDelayed(holder[0], 700);

        dlg.setOnDismissListener(dlg1 -> h.removeCallbacks(holder[0]));
        iv.setFocusable(true);
    }
}
