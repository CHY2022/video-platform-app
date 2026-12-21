package com.videosearch.android;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 主界面，与网页版一样分三个板块：
 *   ① 影视搜索 —— 搜索框 + 搜索历史 + 结果列表（每条后面显示所有拥有该片的资源站名称）
 *   ② 直播频道 —— 按直播源分组列出全部频道，点一个即播放
 *   ③ 直链播放 —— 选「链接」粘贴视频直链 / 播放页链接，或选「名称」输入影片名，点「解析播放」
 * 三个板块共用同一个顶栏，站点图标与名称自动跟随服务器后台的「系统设置」。
 */
public class MainActivity extends Activity {

    private static final int TAB_SEARCH = 0;
    private static final int TAB_LIVE = 1;
    private static final int TAB_LINK = 2;

    private ImageView imgLogo;
    private TextView tvTitle;
    private TextView tabSearch, tabLive, tabLink;
    private LinearLayout viewSearch, viewLive, viewLink;

    private EditText edtWd;
    private TextView tvStatus;
    private TextView tvRecHead;
    private LinearLayout historyRow;
    private HorizontalScrollView historyBox;
    private ListView listView;

    private TextView tvLiveStatus;
    private LinearLayout liveBody;

    private Spinner lkKind;
    private EditText lkInput;
    private TextView lkTip;

    private final List<JSONObject> groups = new ArrayList<JSONObject>();
    private final Handler ui = new Handler(Looper.getMainLooper());
    private GroupAdapter adapter;
    private boolean searching = false;
    private int curTab = TAB_SEARCH;
    private boolean liveLoading = false;
    private boolean liveLoaded = false;
    private boolean recLoaded = false;
    private boolean hasSearched = false;

    /** 记录当前已应用的主题，用于在设置页改过主题后自动重建界面 */
    private String curTheme;

    /**
     * 主题（跟随系统 / 深色 / 浅色）必须在界面创建之前生效，
     * 所以在这里就把本机偏好读出来作用到界面上。
     */
    @Override
    protected void attachBaseContext(Context base) {
        super.attachBaseContext(ThemeUtil.wrap(base));
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        imgLogo = (ImageView) findViewById(R.id.img_logo);
        tvTitle = (TextView) findViewById(R.id.tv_title);
        tabSearch = (TextView) findViewById(R.id.tab_search);
        tabLive = (TextView) findViewById(R.id.tab_live);
        tabLink = (TextView) findViewById(R.id.tab_link);
        viewSearch = (LinearLayout) findViewById(R.id.view_search);
        viewLive = (LinearLayout) findViewById(R.id.view_live);
        viewLink = (LinearLayout) findViewById(R.id.view_link);

        edtWd = (EditText) findViewById(R.id.edt_wd);
        tvStatus = (TextView) findViewById(R.id.tv_status);
        tvRecHead = (TextView) findViewById(R.id.tv_rec_head);
        historyRow = (LinearLayout) findViewById(R.id.history_row);
        historyBox = (HorizontalScrollView) findViewById(R.id.history_box);
        listView = (ListView) findViewById(R.id.list_view);

        tvLiveStatus = (TextView) findViewById(R.id.tv_live_status);
        liveBody = (LinearLayout) findViewById(R.id.live_body);

        lkKind = (Spinner) findViewById(R.id.lk_kind);
        lkInput = (EditText) findViewById(R.id.lk_input);
        lkTip = (TextView) findViewById(R.id.lk_tip);

        // 顶栏图标与名称：先按本机缓存显示，随后自动同步服务器上的站点图标与站点名称
        SiteBrand.apply(this, imgLogo, tvTitle);

        adapter = new GroupAdapter();
        listView.setAdapter(adapter);

        findViewById(R.id.btn_settings).setOnClickListener(v ->
                startActivity(new Intent(MainActivity.this, SettingsActivity.class)));
        findViewById(R.id.btn_search).setOnClickListener(v -> doSearch());

        // 扫码输入：把输入框搬到手机上。手机扫码打字后自动回填，电视端尤其方便。
        findViewById(R.id.btn_scan_search).setOnClickListener(v ->
                ScanInputDialog.show(this, "视频名称", text -> {
                    switchTab(TAB_SEARCH);
                    edtWd.setText(text);
                    edtWd.setSelection(text.length());
                    doSearch();
                }));
        findViewById(R.id.btn_scan_link).setOnClickListener(v ->
                ScanInputDialog.show(this, lkKind.getSelectedItemPosition() == 1 ? "影片名" : "视频链接",
                        text -> {
                            switchTab(TAB_LINK);
                            lkInput.setText(text);
                            lkInput.setSelection(text.length());
                        }));

        // 三个板块的切换
        tabSearch.setOnClickListener(v -> switchTab(TAB_SEARCH));
        tabLive.setOnClickListener(v -> switchTab(TAB_LIVE));
        tabLink.setOnClickListener(v -> switchTab(TAB_LINK));
        findViewById(R.id.btn_live_refresh).setOnClickListener(v -> loadLive(true));

        // 直链播放：左侧下拉选「链接 / 名称」，两种类型各自记住上一次输入
        ArrayAdapter<String> spAd = new ArrayAdapter<String>(
                this, R.layout.spinner_item, new String[]{"链接", "名称"});
        spAd.setDropDownViewResource(R.layout.spinner_drop);
        lkKind.setAdapter(spAd);
        lkKind.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                String kind = position == 1 ? "name" : "link";
                String last = Prefs.linkInput(MainActivity.this, kind);
                lkInput.setText(last);
                if (last.length() > 0) lkInput.setSelection(last.length());
                lkInput.setHint(kind.equals("name") ? "输入影片名，点右侧解析播放" : "粘贴视频直链，或视频网站播放页链接");
            }

            @Override
            public void onNothingSelected(AdapterView<?> parent) {
            }
        });
        findViewById(R.id.lk_go).setOnClickListener(v -> doLinkPlay());
        lkInput.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_SEARCH || actionId == EditorInfo.IME_ACTION_DONE) {
                doLinkPlay();
                return true;
            }
            return false;
        });

        edtWd.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_SEARCH || actionId == EditorInfo.IME_ACTION_DONE) {
                doSearch();
                return true;
            }
            return false;
        });

        listView.setOnItemClickListener((parent, view, position, id) -> openDetail(groups.get(position)));

        lkTip.setText("「链接」：粘贴 m3u8 / mp4 直链或视频网站播放页链接；「名称」：直接输入影片名。"
                + "解析地址由服务器后台配置，按顺序依次尝试。");

        switchTab(TAB_SEARCH);

        if (!Prefs.configured(this)) {
            tvStatus.setText("请先在「设置」中填写服务器地址（IP）与端口");
            startActivity(new Intent(this, SettingsActivity.class));
        } else {
            tvStatus.setText("服务器：" + Prefs.base(this));
            syncBrand();
        }
        refreshHistory();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (curTheme == null) {
            curTheme = Prefs.theme(this);
        } else if (!curTheme.equals(Prefs.theme(this))) {
            // 刚在设置页换过主题，重建一次让新主题立即生效
            curTheme = Prefs.theme(this);
            recreate();
            return;
        }
        SiteBrand.apply(this, imgLogo, tvTitle);
        if (!Prefs.configured(this)) {
            tvStatus.setText("请先在「设置」中填写服务器地址（IP）与端口");
        } else {
            if (!searching && groups.isEmpty() && !hasSearched) loadLatest();
            syncBrand();
        }
    }

    /**
     * 自动同步服务器后台「系统设置」中的站点名称与图标。
     * 填好 IP 与端口连上服务器后，顶栏的图标与名称会自动变成该站点配置的内容，
     * 并自动把该图标放到手机 / 平板 / 电视的桌面上（只放一次，之后不再打扰）。
     */
    private void syncBrand() {
        SiteBrand.refresh(this, (name, icon) -> {
            if (imgLogo != null) {
                if (icon != null) imgLogo.setImageBitmap(icon);
                else imgLogo.setImageResource(R.mipmap.ic_launcher);
            }
            String nm = (name == null || name.trim().isEmpty()) ? SiteBrand.defaultName(this) : name.trim();
            if (tvTitle != null) tvTitle.setText(nm);
            try {
                setTitle(nm);
            } catch (Exception e) {
                /* 个别设备不支持改窗口标题，忽略 */
            }
            if (icon != null) DesktopIcon.autoPinOnce(this, icon, nm);
        });
    }

    /* ---------------- 三个板块的切换 ---------------- */

    private void switchTab(int idx) {
        curTab = idx;
        viewSearch.setVisibility(idx == TAB_SEARCH ? View.VISIBLE : View.GONE);
        viewLive.setVisibility(idx == TAB_LIVE ? View.VISIBLE : View.GONE);
        viewLink.setVisibility(idx == TAB_LINK ? View.VISIBLE : View.GONE);
        styleTab(tabSearch, idx == TAB_SEARCH);
        styleTab(tabLive, idx == TAB_LIVE);
        styleTab(tabLink, idx == TAB_LINK);
        if (idx == TAB_LIVE && !liveLoaded && !liveLoading) loadLive(false);
    }

    private void styleTab(TextView t, boolean on) {
        if (t == null) return;
        t.setBackgroundResource(on ? R.drawable.navtab_on : R.drawable.navtab_off);
        t.setTextColor(getResources().getColor(on ? R.color.text_white : R.color.text_main));
    }

    /* ---------------- 板块一：影视搜索 ---------------- */

    private void doSearch() {
        switchTab(TAB_SEARCH);
        if (searching) return;
        final String wd = edtWd.getText().toString().trim();
        if (wd.isEmpty()) {
            toast("请输入视频名称");
            return;
        }
        if (!Prefs.configured(this)) {
            toast("请先在设置中填写服务器地址与端口");
            startActivity(new Intent(this, SettingsActivity.class));
            return;
        }
        searching = true;
        hasSearched = true;
        if (tvRecHead != null) tvRecHead.setVisibility(View.GONE);
        tvStatus.setText("正在搜索「" + wd + "」…资源站较多时可能需要十几秒，请稍候");
        groups.clear();
        adapter.notifyDataSetChanged();
        Prefs.addHistory(this, wd);
        refreshHistory();

        new Thread(() -> {
            String err = null;
            JSONObject res = null;
            try {
                res = Api.search(MainActivity.this, wd, 40000);
            } catch (Exception e) {
                err = e.getMessage();
            }
            final JSONObject fr = res;
            final String fe = err;
            ui.post(() -> {
                searching = false;
                if (fe != null || fr == null) {
                    tvStatus.setText("搜索失败：" + (fe == null ? "服务端无响应" : fe));
                    return;
                }
                if (!fr.optBoolean("ok", false)) {
                    tvStatus.setText(fr.optString("error", "搜索失败"));
                    return;
                }
                if (fr.optBoolean("blocked", false)) {
                    tvStatus.setText("该关键词已被屏蔽，请更换关键词");
                    return;
                }
                JSONArray list = fr.optJSONArray("list");
                if (list != null) {
                    for (int i = 0; i < list.length(); i++) {
                        JSONObject g = list.optJSONObject(i);
                        if (g != null) groups.add(g);
                    }
                }
                adapter.notifyDataSetChanged();
                if (groups.isEmpty()) {
                    String errs = fr.optString("errors", "");
                    tvStatus.setText(errs.isEmpty() ? "没有找到相关视频，换个关键词试试" : "没有找到结果（" + errs + "）");
                } else {
                    tvStatus.setText("共找到 " + groups.size() + " 个结果，点击即开始播放");
                    listView.setSelection(0);
                }
            });
        }).start();
    }

    private void openDetail(JSONObject g) {
        Intent it = new Intent(this, PlayActivity.class);
        it.putExtra("group", g.toString());
        startActivity(it);
    }

    /** 没搜索时展示的推荐视频：取服务端 /api/latest 的最新片单 */
    private void loadLatest() {
        if (recLoaded || searching) return;
        if (!Prefs.configured(this)) {
            tvStatus.setText("请先在「设置」中填写服务器地址（IP）与端口");
            return;
        }
        recLoaded = true;
        if (tvRecHead != null) tvRecHead.setVisibility(View.GONE);
        tvStatus.setText("正在加载推荐视频…");
        new Thread(() -> {
            JSONObject r = null;
            String err = null;
            try {
                r = Api.latest(MainActivity.this, 24, 20000);
            } catch (Exception e) {
                err = e.getMessage();
            }
            final JSONObject fr = r;
            final String fe = err;
            ui.post(() -> {
                if (hasSearched) return; // 加载期间用户已发起搜索，不要覆盖搜索结果
                if (fe != null || fr == null || !fr.optBoolean("ok", false)) {
                    recLoaded = false;
                    if (tvRecHead != null) tvRecHead.setVisibility(View.GONE);
                    tvStatus.setText("推荐视频暂时加载不出来，可在上方直接搜索"
                            + (fe == null ? "" : "（" + fe + "）"));
                    return;
                }
                JSONArray list = fr.optJSONArray("list");
                groups.clear();
                if (list != null) {
                    for (int i = 0; i < list.length(); i++) {
                        JSONObject g = list.optJSONObject(i);
                        if (g != null) groups.add(g);
                    }
                }
                adapter.notifyDataSetChanged();
                if (groups.isEmpty()) {
                    if (tvRecHead != null) tvRecHead.setVisibility(View.GONE);
                    tvStatus.setText("后台还没有可推荐的最新视频，可在上方直接搜索");
                } else {
                    if (tvRecHead != null) {
                        tvRecHead.setText("最新发布 · 为你推荐 " + groups.size() + " 部最新资源");
                        tvRecHead.setVisibility(View.VISIBLE);
                    }
                    tvStatus.setText("点击任意一部即可播放，也可在上方输入名称搜索");
                    listView.setSelection(0);
                }
            });
        }).start();
    }

    /* ---------------- 板块二：直播频道 ---------------- */

    /** 拉取直播频道（VIP 直播与影视点播共用服务端，后台「资源及解析 → 直播源列表」维护） */
    private void loadLive(boolean force) {
        if (liveLoading) return;
        if (!Prefs.configured(this)) {
            tvLiveStatus.setText("请先在「设置」中填写服务器地址与端口");
            return;
        }
        liveLoading = true;
        liveBody.removeAllViews();
        tvLiveStatus.setText(force ? "正在刷新直播频道…" : "正在加载直播频道，请稍候…");
        new Thread(() -> {
            JSONArray gs = null;
            String err = null;
            try {
                JSONObject r = Api.live(MainActivity.this, force, 30000);
                if (r.optBoolean("ok", false)) gs = r.optJSONArray("groups");
                else err = r.optString("error", "服务端返回异常");
            } catch (Exception e) {
                err = e.getMessage();
            }
            final JSONArray fg = gs;
            final String fe = err;
            ui.post(() -> {
                liveLoading = false;
                liveLoaded = true;
                if (fg == null) {
                    tvLiveStatus.setText("加载直播频道失败：" + (fe == null ? "服务端无响应" : fe));
                    return;
                }
                renderLive(fg);
            });
        }).start();
    }

    private void renderLive(JSONArray gs) {
        liveBody.removeAllViews();
        if (gs == null || gs.length() == 0) {
            tvLiveStatus.setText("后台还没有启用直播源。请到「后台管理 → 资源及解析 → 直播源列表」添加或用 TVBox 接口一键导入。");
            return;
        }
        int total = 0;
        int srcCount = 0;
        for (int i = 0; i < gs.length(); i++) {
            JSONObject g = gs.optJSONObject(i);
            if (g == null) continue;
            final JSONObject src = g;
            String name = g.optString("name", "直播源");
            String err = g.optString("error", "");
            JSONArray chs = g.optJSONArray("channels");
            int n = chs == null ? 0 : chs.length();
            if (n > 0) srcCount += 1;
            total += n;

            LinearLayout card = new LinearLayout(this);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setBackgroundResource(R.drawable.card_bg);
            int p = dp(12);
            card.setPadding(p, p, p, p);
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            clp.bottomMargin = dp(10);
            card.setLayoutParams(clp);

            TextView head = new TextView(this);
            head.setText(err.isEmpty()
                    ? (name + "　·　" + n + " 个频道")
                    : (name + "　·　加载失败：" + err));
            head.setTextColor(getResources().getColor(err.isEmpty() ? R.color.text_white : R.color.text_dim));
            head.setTextSize(14);
            card.addView(head);
            liveBody.addView(card);

            if (n == 0) continue;

            // 按频道自带的分组归类，没有分组的归到「未分组」
            Map<String, List<JSONObject>> byG = new LinkedHashMap<String, List<JSONObject>>();
            for (int k = 0; k < n; k++) {
                JSONObject c = chs.optJSONObject(k);
                if (c == null) continue;
                String key = c.optString("group", "");
                if (key.trim().isEmpty()) key = "未分组";
                List<JSONObject> one = byG.get(key);
                if (one == null) {
                    one = new ArrayList<JSONObject>();
                    byG.put(key, one);
                }
                one.add(c);
            }

            for (Map.Entry<String, List<JSONObject>> e : byG.entrySet()) {
                TextView gh = new TextView(this);
                gh.setText(e.getKey() + "（" + e.getValue().size() + "）");
                gh.setTextColor(getResources().getColor(R.color.text_dim));
                gh.setTextSize(12);
                gh.setPadding(0, dp(8), 0, dp(6));
                card.addView(gh);

                FlowLayout flow = new FlowLayout(this);
                flow.setGaps(8, 8);
                for (final JSONObject ch : e.getValue()) {
                    TextView b = channelChip(ch.optString("name", "频道"));
                    b.setOnClickListener(v -> openLive(src, ch));
                    flow.addView(b);
                }
                card.addView(flow);
            }
        }

        if (total == 0) {
            tvLiveStatus.setText("直播源已配置，但当前没有取到可用频道，可点「刷新」重试。");
        } else {
            tvLiveStatus.setText("共 " + srcCount + " 个直播源 · " + total + " 个频道，点任意频道立即播放");
        }
    }

    private TextView channelChip(String name) {
        TextView t = new TextView(this);
        t.setText(name);
        t.setTextSize(13);
        t.setTextColor(getResources().getColor(R.color.text_main));
        t.setBackgroundResource(R.drawable.chip_focus);
        t.setPadding(dp(12), dp(7), dp(12), dp(7));
        t.setFocusable(true);
        return t;
    }

    private void openLive(JSONObject src, JSONObject ch) {
        JSONObject live = new JSONObject();
        try {
            live.put("name", ch.optString("name", "直播频道"));
            live.put("group", ch.optString("group", ""));
            live.put("src", src.optString("name", ""));
            live.put("url", ch.optString("url", ""));
        } catch (Exception e) {
            /* 忽略 */
        }
        Intent it = new Intent(this, PlayActivity.class);
        it.putExtra("live", live.toString());
        startActivity(it);
    }

    /* ---------------- 板块三：直链播放 ---------------- */

    private void doLinkPlay() {
        if (!Prefs.configured(this)) {
            toast("请先在设置中填写服务器地址与端口");
            startActivity(new Intent(this, SettingsActivity.class));
            return;
        }
        String kind = lkKind.getSelectedItemPosition() == 1 ? "name" : "link";
        String raw = lkInput.getText().toString().trim();
        if (raw.isEmpty()) {
            toast(kind.equals("name") ? "请输入影片名" : "请粘贴视频直链，或视频网站播放页链接");
            return;
        }
        Prefs.saveLinkInput(this, kind, raw);
        Intent it = new Intent(this, PlayActivity.class);
        it.putExtra("linkKind", kind);
        it.putExtra("linkRaw", raw);
        startActivity(it);
    }

    /* ---------------- 搜索历史 ---------------- */

    private void refreshHistory() {
        historyRow.removeAllViews();
        List<String> list = Prefs.history(this);
        if (list.isEmpty()) {
            historyBox.setVisibility(View.GONE);
            return;
        }
        historyBox.setVisibility(View.VISIBLE);
        TextView head = new TextView(this);
        head.setText("搜索历史");
        head.setTextSize(12);
        head.setTextColor(getResources().getColor(R.color.text_dim));
        LinearLayout.LayoutParams hl = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        hl.rightMargin = dp(8);
        hl.gravity = android.view.Gravity.CENTER_VERTICAL;
        historyRow.addView(head, hl);

        for (final String kw : list) {
            TextView t = tagView(kw);
            t.setOnClickListener(v -> {
                switchTab(TAB_SEARCH);
                edtWd.setText(kw);
                edtWd.setSelection(kw.length());
                doSearch();
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            lp.rightMargin = dp(6);
            historyRow.addView(t, lp);
        }
    }

    private TextView tagView(String text) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(12);
        t.setTextColor(getResources().getColor(R.color.text_main));
        t.setBackgroundResource(R.drawable.tag_bg);
        t.setPadding(dp(10), dp(5), dp(10), dp(5));
        t.setFocusable(true);
        return t;
    }

    private void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_SHORT).show();
    }

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density + 0.5f);
    }

    /** 搜索结果列表适配器：一个结果 = 一部剧，附带「有该资源的资源站名称」标签 */
    private class GroupAdapter extends BaseAdapter {
        @Override
        public int getCount() {
            return groups.size();
        }

        @Override
        public Object getItem(int position) {
            return groups.get(position);
        }

        @Override
        public long getItemId(int position) {
            return position;
        }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            View v = convertView;
            if (v == null) v = getLayoutInflater().inflate(R.layout.item_group, parent, false);
            JSONObject g = groups.get(position);

            TextView title = (TextView) v.findViewById(R.id.it_title);
            TextView meta = (TextView) v.findViewById(R.id.it_meta);
            TextView note = (TextView) v.findViewById(R.id.it_note);
            ImageView pic = (ImageView) v.findViewById(R.id.it_pic);
            LinearLayout srcRow = (LinearLayout) v.findViewById(R.id.it_src_row);

            title.setText(g.optString("title", ""));

            StringBuilder mb = new StringBuilder();
            String type = g.optString("type", "");
            String year = g.optString("year", "");
            String area = g.optString("area", "");
            if (!type.isEmpty()) mb.append(type);
            if (!year.isEmpty()) {
                if (mb.length() > 0) mb.append(" · ");
                mb.append(year);
            }
            if (!area.isEmpty()) {
                if (mb.length() > 0) mb.append(" · ");
                mb.append(area);
            }
            meta.setText(mb.toString());
            meta.setVisibility(mb.length() == 0 ? View.GONE : View.VISIBLE);

            String n = g.optString("note", "");
            note.setText(n);
            note.setVisibility(n.isEmpty() ? View.GONE : View.VISIBLE);

            String p = g.optString("pic", "");
            if (p.startsWith("http")) {
                ImageLoader.load(pic, Api.proxy(MainActivity.this, p), R.drawable.cover_holder);
            } else {
                pic.setImageResource(R.drawable.cover_holder);
            }

            JSONArray srcs = g.optJSONArray("sources");
            int want = srcs == null ? 0 : srcs.length();
            if (srcRow.getChildCount() != want) {
                srcRow.removeAllViews();
                for (int i = 0; i < want; i++) {
                    JSONObject s = srcs.optJSONObject(i);
                    String name = s == null ? "" : s.optString("sourceName", "");
                    if (name.isEmpty()) name = "资源站";
                    TextView t = new TextView(MainActivity.this);
                    t.setText(name);
                    t.setTextSize(11);
                    t.setTextColor(getResources().getColor(R.color.text_main));
                    t.setBackgroundResource(R.drawable.tag_bg);
                    t.setPadding(dp(7), dp(3), dp(7), dp(3));
                    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                    lp.rightMargin = dp(4);
                    lp.bottomMargin = dp(2);
                    srcRow.addView(t, lp);
                }
            } else {
                for (int i = 0; i < want; i++) {
                    JSONObject s = srcs.optJSONObject(i);
                    String name = s == null ? "" : s.optString("sourceName", "");
                    ((TextView) srcRow.getChildAt(i)).setText(name.isEmpty() ? "资源站" : name);
                }
            }
            return v;
        }
    }
}
