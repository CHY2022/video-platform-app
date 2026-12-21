package com.videosearch.android;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ShortcutInfo;
import android.content.pm.ShortcutManager;
import android.graphics.Bitmap;
import android.graphics.drawable.Icon;
import android.os.Build;

/**
 * 把站点图标放到手机 / 平板 / 电视的桌面上。
 *
 * 安卓 8.0（API 26）及以上：使用系统自带的「固定快捷方式」，桌面会出现一个
 * 带站点图标、站点名称的入口，点它直接打开本应用（系统会弹一次确认框）。
 * 安卓 7.1 及以下：使用旧版的快捷方式广播，部分桌面支持。
 *
 * 说明：安卓系统出于安全考虑，不允许一个已安装的应用在运行过程中替换
 * 自己的启动图标（图标属于安装包资源），因此这里用桌面快捷方式来呈现站点图标。
 */
public final class DesktopIcon {

    private static final String ID = "site_shortcut";

    private DesktopIcon() {
    }

    /** 当前设备与桌面是否支持系统「固定快捷方式」（安卓 8.0 及以上） */
    public static boolean supported(Context c) {
        if (Build.VERSION.SDK_INT >= 26) {
            try {
                ShortcutManager sm = (ShortcutManager) c.getSystemService(Context.SHORTCUT_SERVICE);
                return sm != null && sm.isRequestPinShortcutSupported();
            } catch (Exception e) {
                return false;
            }
        }
        return false;
    }

    /**
     * 在桌面上创建一个带站点图标的入口。
     *
     * @return 是否已经发起创建（安卓 8.0 及以上系统会弹一次确认框）
     */
    public static boolean create(Activity a, Bitmap icon, String name) {
        Bitmap b = icon != null ? icon : SiteBrand.cached(a);
        if (b == null) return false;
        final String label = (name == null || name.trim().isEmpty()) ? "影视搜索" : name.trim();

        if (Build.VERSION.SDK_INT >= 26) {
            try {
                ShortcutManager sm = (ShortcutManager) a.getSystemService(Context.SHORTCUT_SERVICE);
                if (sm == null || !sm.isRequestPinShortcutSupported()) return false;
                Intent open = new Intent(a, MainActivity.class);
                open.setAction(Intent.ACTION_MAIN);
                ShortcutInfo si = new ShortcutInfo.Builder(a, ID)
                        .setShortLabel(label)
                        .setLongLabel(label)
                        .setIcon(Icon.createWithBitmap(b))
                        .setIntent(open)
                        .build();
                return sm.requestPinShortcut(si, null);
            } catch (Exception e) {
                return false;
            }
        }

        // 安卓 7.1 及以下：旧版快捷方式广播
        try {
            Intent i = new Intent("com.android.launcher.action.INSTALL_SHORTCUT");
            i.putExtra(Intent.EXTRA_SHORTCUT_INTENT, new Intent(a, MainActivity.class));
            i.putExtra(Intent.EXTRA_SHORTCUT_NAME, label);
            i.putExtra(Intent.EXTRA_SHORTCUT_ICON, b);
            i.putExtra("duplicate", false);
            a.sendBroadcast(i);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    /** 首次连上服务器并取到站点图标后自动放一次，之后不再重复打扰 */
    public static void autoPinOnce(Activity a, Bitmap icon, String name) {
        if (Prefs.iconDone(a)) return;
        Bitmap b = icon != null ? icon : SiteBrand.cached(a);
        if (b == null) return;
        Prefs.setIconDone(a, true);
        create(a, b, name);
    }
}
