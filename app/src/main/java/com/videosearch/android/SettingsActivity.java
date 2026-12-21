package com.videosearch.android;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.Toast;

/**
 * 设置页：整个应用只有这一处需要填写——服务器的 IP 与端口。
 * 其余配置（资源站、解析地址、广告等）一律由服务端管理，本应用不提供后台。
 * 连上服务器后，会自动取回后台「系统设置」里的站点图标与站点名称。
 * 页面底部显示客户端版本号与作者主页；主题可选「跟随系统 / 深色 / 浅色」，默认跟随系统。
 */
public class SettingsActivity extends Activity {

    private EditText edtHost;
    private EditText edtPort;
    private TextView tvState;
    private ImageView imgBrand;
    private TextView tvBrand;
    private TextView tvVersion;
    private TextView tvAuthor;
    private TextView themeSystem, themeDark, themeLight;

    private final Handler ui = new Handler(Looper.getMainLooper());

    /** 主题（跟随系统 / 深色 / 浅色）必须在界面创建前生效 */
    @Override
    protected void attachBaseContext(Context base) {
        super.attachBaseContext(ThemeUtil.wrap(base));
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_settings);

        imgBrand = (ImageView) findViewById(R.id.img_brand);
        tvBrand = (TextView) findViewById(R.id.tv_brand);
        edtHost = (EditText) findViewById(R.id.edt_host);
        edtPort = (EditText) findViewById(R.id.edt_port);
        tvState = (TextView) findViewById(R.id.tv_state);

        edtHost.setText(Prefs.host(this));
        edtPort.setText(Prefs.port(this));

        findViewById(R.id.btn_back).setOnClickListener(v -> finish());
        findViewById(R.id.btn_save).setOnClickListener(v -> saveAndTest());
        findViewById(R.id.btn_test).setOnClickListener(v -> {
            if (applyInput()) testConnection();
        });
        findViewById(R.id.btn_desktop).setOnClickListener(v -> putOnDesktop());

        // 扫码输入：电视端在手机上填写服务器地址与端口，省去遥控器打字
        findViewById(R.id.btn_scan_host).setOnClickListener(v ->
                ScanInputDialog.show(this, "服务器地址", t -> edtHost.setText(t.trim())));
        findViewById(R.id.btn_scan_port).setOnClickListener(v ->
                ScanInputDialog.show(this, "端口", t -> edtPort.setText(t.trim())));

        // 主题：默认跟随系统
        themeSystem = (TextView) findViewById(R.id.theme_system);
        themeDark = (TextView) findViewById(R.id.theme_dark);
        themeLight = (TextView) findViewById(R.id.theme_light);
        themeSystem.setOnClickListener(v -> pickTheme(ThemeUtil.SYSTEM));
        themeDark.setOnClickListener(v -> pickTheme(ThemeUtil.DARK));
        themeLight.setOnClickListener(v -> pickTheme(ThemeUtil.LIGHT));
        updateThemeUi();

        // 版本号与作者主页（点击作者主页用系统浏览器打开）
        tvVersion = (TextView) findViewById(R.id.tv_version);
        tvAuthor = (TextView) findViewById(R.id.tv_author);
        tvVersion.setText("版本号：" + AppInfo.VERSION_NAME);
        tvAuthor.setText("作者主页：" + AppInfo.AUTHOR_HOME + "（点击用浏览器打开）");
        tvAuthor.setOnClickListener(v -> openUrl(AppInfo.AUTHOR_HOME));

        tvState.setText(Prefs.configured(this)
                ? "当前服务器：" + Prefs.base(this)
                : "还没有填写服务器地址，填好后点「保存并测试」");
        showBrand(null);
    }

    /* ---------------- 主题 ---------------- */

    private void pickTheme(String v) {
        if (v.equals(Prefs.theme(this))) return;
        Prefs.setTheme(this, v);
        updateThemeUi();
        toast("已切换主题，正在应用…");
        // 主题要在界面创建前生效，重建一次当前页即可立刻看到效果
        recreate();
    }

    private void updateThemeUi() {
        String cur = Prefs.theme(this);
        styleThemeChip(themeSystem, ThemeUtil.SYSTEM.equals(cur));
        styleThemeChip(themeDark, ThemeUtil.DARK.equals(cur));
        styleThemeChip(themeLight, ThemeUtil.LIGHT.equals(cur));
    }

    private void styleThemeChip(TextView t, boolean on) {
        if (t == null) return;
        t.setBackgroundResource(on ? R.drawable.chip_on : R.drawable.chip_off);
        t.setTextColor(getResources().getColor(on ? R.color.text_onbrand : R.color.text_main));
    }

    /* ---------------- 服务器地址 ---------------- */

    /** 把输入框内容写回本机偏好；返回是否填写完整 */
    private boolean applyInput() {
        String h = edtHost.getText().toString().trim();
        String p = edtPort.getText().toString().trim();
        if (h.isEmpty() || p.isEmpty()) {
            tvState.setText("请把服务器地址（IP）与端口都填写完整");
            return false;
        }
        Prefs.save(this, h, p);
        return true;
    }

    private void saveAndTest() {
        if (!applyInput()) return;
        tvState.setText("已保存：" + Prefs.base(this) + "，正在测试连接…");
        testConnection();
    }

    private void testConnection() {
        tvState.setText("正在测试连接 " + Prefs.base(this) + " …");
        new Thread(() -> {
            final boolean ok = Api.ping(SettingsActivity.this, 8000);
            ui.post(() -> {
                if (ok) {
                    tvState.setText("连接成功，可以返回首页搜索了（服务器：" + Prefs.base(SettingsActivity.this) + "）");
                    syncBrand();
                } else {
                    tvState.setText("连接不上服务器，请检查地址、端口，以及服务端是否已启动、手机是否与它同一网络");
                }
            });
        }).start();
    }

    /** 连上服务器后，自动同步站点图标与站点名称 */
    private void syncBrand() {
        SiteBrand.refresh(this, (name, icon) -> {
            showBrand(icon);
            tvState.setText(icon == null
                    ? "连接成功（服务器：" + Prefs.base(SettingsActivity.this) + "）；服务器后台还没有设置站点图标"
                    : "连接成功，站点图标与名称已自动同步（服务器：" + Prefs.base(SettingsActivity.this) + "）");
        });
    }

    /** 在设置页里显示服务器上的站点图标与名称 */
    private void showBrand(Bitmap icon) {
        Bitmap b = icon != null ? icon : SiteBrand.cached(this);
        if (imgBrand != null) {
            if (b != null) imgBrand.setImageBitmap(b);
            else imgBrand.setImageResource(R.mipmap.ic_launcher);
        }
        if (tvBrand != null) tvBrand.setText("站点名称：" + SiteBrand.name(this));
    }

    /** 手动把站点图标放到桌面 */
    private void putOnDesktop() {
        if (!Prefs.configured(this)) {
            tvState.setText("请先填写服务器地址与端口，并点一次「保存并测试」");
            toast("请先填写服务器地址与端口");
            return;
        }
        Bitmap b = SiteBrand.cached(this);
        if (b != null) {
            createDesktop(b);
            return;
        }
        // 本机还没有缓存站点图标，先联网取一次再创建
        tvState.setText("正在获取服务器上的站点图标…");
        toast("正在获取站点图标…");
        SiteBrand.refresh(this, (name, icon) -> {
            if (icon != null) {
                createDesktop(icon);
            } else {
                tvState.setText("没取到站点图标：请确认服务器后台「系统设置」里已上传图标，并检查地址与端口是否正确");
                toast("没取到站点图标，请先在服务器后台设置图标");
            }
        });
    }

    /** 真正发起创建桌面图标，并把结果明确告诉用户 */
    private void createDesktop(Bitmap b) {
        boolean r = DesktopIcon.create(this, b, SiteBrand.name(this));
        if (r) {
            tvState.setText("已发起创建桌面图标：按系统弹出的提示点「添加」即可，桌面图标就是站点图标");
            toast("已发起创建，请在系统提示里点「添加」");
        } else {
            tvState.setText("当前设备的桌面不支持自动创建图标。可在应用列表里长按本应用，选择「添加到主屏幕」。");
            toast("本设备不支持自动创建，请到桌面手动添加");
        }
    }

    /** 用系统浏览器打开链接（作者主页） */
    private void openUrl(String url) {
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
        } catch (Exception e) {
            tvState.setText("当前设备没有可用的浏览器，可手动访问：" + url);
        }
    }

    private void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_SHORT).show();
    }
}
