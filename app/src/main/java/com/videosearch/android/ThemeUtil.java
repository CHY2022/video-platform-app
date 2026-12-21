package com.videosearch.android;

import android.content.Context;
import android.content.res.Configuration;

/**
 * 主题工具：主题分「跟随系统 / 深色 / 浅色」三档，默认跟随系统。
 *
 * 「跟随系统」时不作任何干预，系统处于深色模式就自动使用 res/values-night 里的深色配色，
 * 处于浅色模式就用 res/values 里的浅色配色；
 * 手动选「深色 / 浅色」时，这里把界面的夜间标志强制成对应值。
 */
public final class ThemeUtil {

    public static final String SYSTEM = "system";
    public static final String DARK = "dark";
    public static final String LIGHT = "light";

    private ThemeUtil() {
    }

    /** 在 Activity 的 attachBaseContext 里调用，返回已套用主题的 Context */
    public static Context wrap(Context base) {
        String p = Prefs.theme(base);
        int night;
        if (DARK.equals(p)) {
            night = Configuration.UI_MODE_NIGHT_YES;
        } else if (LIGHT.equals(p)) {
            night = Configuration.UI_MODE_NIGHT_NO;
        } else {
            // 跟随系统：交给系统按当前深色 / 浅色模式自动选择
            return base;
        }
        Configuration cfg = new Configuration(base.getResources().getConfiguration());
        cfg.uiMode = (cfg.uiMode & ~Configuration.UI_MODE_NIGHT_MASK) | night;
        return base.createConfigurationContext(cfg);
    }
}
