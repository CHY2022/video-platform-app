package com.videosearch.android;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.ArrayList;
import java.util.List;

/**
 * 本机偏好存储：只保存「服务器地址（IP + 端口）」、界面主题、搜索历史、直链播放的输入，
 * 以及为界面显示而缓存的站点名称与站点图标（这两项每次连上服务器都会重新同步）。
 * 除此外不保存任何服务端配置，资源站、解析地址、广告等一律每次实时从服务器获取。
 */
public final class Prefs {

    private static final String FILE = "app_cfg";
    private static final String K_HOST = "host";
    private static final String K_PORT = "port";
    private static final String K_HISTORY = "history";
    private static final String K_SITE_NAME = "site_name";
    private static final String K_SITE_ICON = "site_icon";
    private static final String K_ICON_DONE = "icon_done";
    /** 界面主题：system（跟随系统，默认）/ dark（深色）/ light（浅色） */
    private static final String K_THEME = "theme";
    /** 直链播放：类型选「链接」时上次粘贴的内容 */
    private static final String K_LINK_RAW = "link_raw";
    /** 直链播放：类型选「名称」时上次输入的内容 */
    private static final String K_LINK_NAME = "link_name";

    private Prefs() {
    }

    private static SharedPreferences sp(Context c) {
        return c.getSharedPreferences(FILE, Context.MODE_PRIVATE);
    }

    public static String host(Context c) {
        String s = sp(c).getString(K_HOST, "");
        return s == null ? "" : s.trim();
    }

    public static String port(Context c) {
        String s = sp(c).getString(K_PORT, "");
        return s == null ? "" : s.trim();
    }

    /** 是否已经填写过服务器地址与端口 */
    public static boolean configured(Context c) {
        return !host(c).isEmpty() && !port(c).isEmpty();
    }

    /**
     * 组装服务端根地址：http://ip:port
     * 容错：用户把 http:// 或端口直接写进地址栏也能正确识别。
     */
    public static String base(Context c) {
        String raw = host(c);
        if (raw.isEmpty()) return "";
        if (!raw.startsWith("http://") && !raw.startsWith("https://")) raw = "http://" + raw;
        while (raw.endsWith("/")) raw = raw.substring(0, raw.length() - 1);

        String noScheme = raw.replaceFirst("^https?://", "");
        if (noScheme.contains(":")) return raw;   // 地址里已经带了端口

        String p = port(c);
        return p.isEmpty() ? raw : raw + ":" + p;
    }

    public static void save(Context c, String host, String port) {
        sp(c).edit()
                .putString(K_HOST, host == null ? "" : host.trim())
                .putString(K_PORT, port == null ? "" : port.trim())
                .apply();
    }

    /* ---- 界面主题 ---- */

    /** 主题：system（跟随系统，默认）/ dark / light */
    public static String theme(Context c) {
        String s = sp(c).getString(K_THEME, "system");
        if (s == null) return "system";
        s = s.trim();
        return ("dark".equals(s) || "light".equals(s)) ? s : "system";
    }

    public static void setTheme(Context c, String v) {
        String s = (v == null) ? "system" : v.trim();
        if (!"dark".equals(s) && !"light".equals(s)) s = "system";
        sp(c).edit().putString(K_THEME, s).apply();
    }

    /** 服务器后台「系统设置」里的站点名称 */
    public static String siteName(Context c) {
        String s = sp(c).getString(K_SITE_NAME, "");
        return s == null ? "" : s.trim();
    }

    /** 服务器后台「系统设置」里的站点图标（原样保存，可能是 /uploads/x.png 或完整网址） */
    public static String siteIcon(Context c) {
        String s = sp(c).getString(K_SITE_ICON, "");
        return s == null ? "" : s.trim();
    }

    /** 保存从服务器同步回来的站点名称与图标 */
    public static void saveSite(Context c, String name, String icon) {
        sp(c).edit()
                .putString(K_SITE_NAME, name == null ? "" : name.trim())
                .putString(K_SITE_ICON, icon == null ? "" : icon.trim())
                .apply();
    }

    /** 是否已经把站点图标放到过桌面（只自动放一次） */
    public static boolean iconDone(Context c) {
        return sp(c).getBoolean(K_ICON_DONE, false);
    }

    public static void setIconDone(Context c, boolean v) {
        sp(c).edit().putBoolean(K_ICON_DONE, v).apply();
    }

    /* ---- 直链播放：类型「链接」与「名称」各自记住上一次输入 ---- */

    private static String linkKey(String kind) {
        return "name".equals(kind) ? K_LINK_NAME : K_LINK_RAW;
    }

    /** 取该类型上一次输入的内容 */
    public static String linkInput(Context c, String kind) {
        String s = sp(c).getString(linkKey(kind), "");
        return s == null ? "" : s;
    }

    public static void saveLinkInput(Context c, String kind, String raw) {
        sp(c).edit().putString(linkKey(kind), raw == null ? "" : raw.trim()).apply();
    }

    public static List<String> history(Context c) {
        String s = sp(c).getString(K_HISTORY, "");
        List<String> out = new ArrayList<String>();
        if (s == null || s.isEmpty()) return out;
        for (String one : s.split("\n")) {
            if (!one.trim().isEmpty()) out.add(one.trim());
        }
        return out;
    }

    public static void addHistory(Context c, String kw) {
        kw = kw == null ? "" : kw.trim();
        if (kw.isEmpty()) return;
        List<String> list = history(c);
        list.remove(kw);
        list.add(0, kw);
        while (list.size() > 12) list.remove(list.size() - 1);
        StringBuilder sb = new StringBuilder();
        for (String one : list) {
            if (sb.length() > 0) sb.append('\n');
            sb.append(one);
        }
        sp(c).edit().putString(K_HISTORY, sb.toString()).apply();
    }

    public static void clearHistory(Context c) {
        sp(c).edit().remove(K_HISTORY).apply();
    }
}
