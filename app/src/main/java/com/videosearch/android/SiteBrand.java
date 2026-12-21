package com.videosearch.android;

import android.app.Activity;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Handler;
import android.os.Looper;
import android.widget.ImageView;
import android.widget.TextView;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 站点品牌自动同步。
 * 只要在设置页填好服务器地址（IP）与端口，应用就会自动从服务器后台的「系统设置」里
 * 取回站点名称与站点图标，用作界面顶栏的图标与名称；
 * 图标会缓存到本机，下次打开无需联网即可立即显示。
 */
public final class SiteBrand {

    /** 同步完成后的回调，运行在 UI 线程 */
    public interface Listener {
        void onBrand(String name, Bitmap icon);
    }

    private static final String ICON_FILE = "site_icon.dat";

    private static Bitmap memIcon;
    private static String memKey = "";

    private static final ExecutorService POOL = Executors.newSingleThreadExecutor();
    private static final Handler UI = new Handler(Looper.getMainLooper());

    private SiteBrand() {
    }

    /** 应用自带名称（未同步到站点名称时使用） */
    public static String defaultName(Context c) {
        return c.getString(R.string.app_name);
    }

    /** 当前显示名称：优先使用服务器上配置的站点名称 */
    public static String name(Context c) {
        String s = Prefs.siteName(c);
        return s.isEmpty() ? defaultName(c) : s;
    }

    /**
     * 把后台填写的图标地址补成完整地址：
     * 上传的图标是 /uploads/xxx.png 这类相对路径，需要拼上服务器地址。
     */
    public static String abs(Context c, String raw) {
        if (raw == null) return "";
        String s = raw.trim();
        if (s.isEmpty()) return "";
        if (s.startsWith("http://") || s.startsWith("https://")) return s;
        if (s.startsWith("//")) return "http:" + s;
        String base = Prefs.base(c);
        if (base.isEmpty()) return s;
        return s.startsWith("/") ? base + s : base + "/" + s;
    }

    /** 本机已缓存的站点图标；没有则返回 null */
    public static Bitmap cached(Context c) {
        String url = abs(c, Prefs.siteIcon(c));
        if (url.isEmpty()) return null;
        if (memIcon != null && url.equals(memKey)) return memIcon;
        File f = new File(c.getFilesDir(), ICON_FILE);
        if (!f.exists()) return null;
        try {
            byte[] d = readFile(f);
            if (d.length == 0) return null;
            Bitmap b = BitmapFactory.decodeByteArray(d, 0, d.length);
            if (b != null) {
                memIcon = b;
                memKey = url;
            }
            return b;
        } catch (Exception e) {
            return null;
        }
    }

    /** 从服务器同步站点名称与图标，并写入本机 */
    public static void refresh(final Context c, final Listener cb) {
        if (!Prefs.configured(c)) return;
        POOL.execute(new Runnable() {
            @Override
            public void run() {
                JSONObject cfg;
                try {
                    cfg = Api.config(c, 10000);
                } catch (Exception e) {
                    cfg = null;
                }
                if (cfg == null) return;
                // 服务端返回的是 {"ok":true,"config":{…}}，这里取出内层配置
                JSONObject c2 = cfg.optJSONObject("config");
                if (c2 == null) c2 = cfg;
                JSONObject site = c2.optJSONObject("site");
                if (site == null) return;

                final String siteName = site.optString("name", "");
                final String rawIcon = site.optString("icon", "");
                Prefs.saveSite(c, siteName, rawIcon);

                Bitmap bmp = null;
                if (rawIcon != null && !rawIcon.trim().isEmpty()) {
                    String url = abs(c, rawIcon);
                    byte[] data = null;
                    try {
                        data = Http.getBytes(url, 15000);
                    } catch (Exception e) {
                        data = null;
                    }
                    if (data != null && data.length > 0) {
                        try {
                            bmp = BitmapFactory.decodeByteArray(data, 0, data.length);
                        } catch (Exception e) {
                            bmp = null;
                        }
                        if (bmp != null) {
                            try {
                                writeFile(new File(c.getFilesDir(), ICON_FILE), data);
                            } catch (Exception e) {
                                /* 缓存写入失败不影响本次显示 */
                            }
                        }
                    }
                    if (bmp != null) {
                        memIcon = bmp;
                        memKey = url;
                    }
                } else {
                    clearCache(c);
                }

                final Bitmap fb = bmp;
                final String fn = siteName;
                UI.post(new Runnable() {
                    @Override
                    public void run() {
                        if (cb != null) cb.onBrand(fn, fb);
                    }
                });
            }
        });
    }

    /** 把站点名称与图标应用到界面上 */
    public static void apply(Activity a, ImageView logo, TextView title) {
        String n = name(a);
        if (title != null) title.setText(n);
        try {
            a.setTitle(n);
        } catch (Exception e) {
            /* 个别设备不支持改窗口标题，忽略 */
        }
        if (logo != null) {
            Bitmap b = cached(a);
            if (b != null) logo.setImageBitmap(b);
            else logo.setImageResource(R.mipmap.ic_launcher);
        }
    }

    /** 清掉本机缓存的站点图标（服务器没配图标时调用） */
    public static void clearCache(Context c) {
        memIcon = null;
        memKey = "";
        try {
            File f = new File(c.getFilesDir(), ICON_FILE);
            if (f.exists()) f.delete();
        } catch (Exception e) {
            /* 忽略 */
        }
    }

    private static byte[] readFile(File f) throws Exception {
        FileInputStream in = new FileInputStream(f);
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) > 0) bos.write(buf, 0, n);
        in.close();
        return bos.toByteArray();
    }

    private static void writeFile(File f, byte[] data) throws Exception {
        FileOutputStream o = new FileOutputStream(f);
        o.write(data);
        o.close();
    }
}
