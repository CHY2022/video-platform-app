package com.videosearch.android;

import android.app.Activity;
import android.content.Context;
import android.content.pm.ActivityInfo;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.VideoView;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * 播放页，一个页面服务三种使用方式：
 *   ① 影视点播（MODE_VOD）：资源源切换、线路切换、选集；地址按「本站中转 → 后台解析地址 → 原地址」依次尝试；
 *   ② 直播观看（MODE_LIVE）：直连媒体流优先走本站中转，没有资源源 / 线路 / 选集；
 *   ③ 直链播放（MODE_LINK）：按后台配置的解析线路依次尝试，解析出媒体流直接播、解析出网页用内置浏览器打开，
 *      播放器下方可随时「换解析线路」，解析出同一部剧的各集时显示选集条。
 * 原生播放器播不出来时，自动改用内置播放器兜底，避免老设备黑屏。
 */
public class PlayActivity extends Activity {

    private static final Pattern MEDIA = Pattern.compile(
            "\\.(m3u8|mp4|flv|m4v|mov|ts|mkv)(\\?|#|$)", Pattern.CASE_INSENSITIVE);

    private static final int MODE_VOD = 0;
    private static final int MODE_LIVE = 1;
    private static final int MODE_LINK = 2;

    private int mode = MODE_VOD;

    private JSONObject group = new JSONObject();
    private JSONArray sources = new JSONArray();
    private int curSource = 0;
    private int curLine = 0;
    private int curEp = 0;
    private final List<String> parseUrls = new ArrayList<String>();
    private final List<Vip> vipParses = new ArrayList<Vip>();

    /* 直播 */
    private String liveName = "";
    private String liveGroup = "";
    private String liveSrc = "";
    private String liveUrl = "";

    /* 直链播放 */
    private String linkKind = "link";
    private String linkRaw = "";
    private JSONArray linkEps = new JSONArray();
    private int linkEpIndex = 0;
    private final Map<String, Integer> lineStart = new LinkedHashMap<String, Integer>();
    private String curLineLabel = "";

    private final List<Cand> candidates = new ArrayList<Cand>();
    private int candIndex = 0;

    private FrameLayout playerBox;
    private VideoView video;
    private WebView web;
    private LinearLayout ctlBar, topBar, belowBox, sourceBox, lineBox, epBox, sourceRow, lineRow, epRow;
    private Button btnPlay;
    private SeekBar seek;
    private TextView tvTitle, tvSrcLine, tvTip, tvTime, tvLabelSource, tvLabelLine, tvLabelEp;

    private final Handler ui = new Handler(Looper.getMainLooper());
    private Runnable tick;
    private Runnable mediaTimeout;

    private boolean prepared = false;
    private boolean webMode = false;
    private boolean fullscreen = false;

    /** 主题（跟随系统 / 深色 / 浅色）必须在界面创建前生效 */
    @Override
    protected void attachBaseContext(Context base) {
        super.attachBaseContext(ThemeUtil.wrap(base));
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_play);

        playerBox = (FrameLayout) findViewById(R.id.player_box);
        video = (VideoView) findViewById(R.id.video);
        web = (WebView) findViewById(R.id.web);
        ctlBar = (LinearLayout) findViewById(R.id.ctl_bar);
        topBar = (LinearLayout) findViewById(R.id.top_bar);
        belowBox = (LinearLayout) findViewById(R.id.below_box);
        sourceBox = (LinearLayout) findViewById(R.id.source_box);
        lineBox = (LinearLayout) findViewById(R.id.line_box);
        epBox = (LinearLayout) findViewById(R.id.ep_box);
        sourceRow = (LinearLayout) findViewById(R.id.source_row);
        lineRow = (LinearLayout) findViewById(R.id.line_row);
        epRow = (LinearLayout) findViewById(R.id.ep_row);
        btnPlay = (Button) findViewById(R.id.btn_play);
        seek = (SeekBar) findViewById(R.id.seek);
        tvTitle = (TextView) findViewById(R.id.tv_title);
        tvSrcLine = (TextView) findViewById(R.id.tv_srcline);
        tvTip = (TextView) findViewById(R.id.tv_tip);
        tvTime = (TextView) findViewById(R.id.tv_time);
        tvLabelSource = (TextView) findViewById(R.id.tv_label_source);
        tvLabelLine = (TextView) findViewById(R.id.tv_label_line);
        tvLabelEp = (TextView) findViewById(R.id.tv_label_ep);

        findViewById(R.id.btn_back).setOnClickListener(v -> finish());
        findViewById(R.id.btn_full).setOnClickListener(v -> toggleFullscreen());
        findViewById(R.id.btn_replay).setOnClickListener(v -> replay());
        btnPlay.setOnClickListener(v -> togglePlay());

        seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar bar, int progress, boolean fromUser) {
            }

            @Override
            public void onStartTrackingTouch(SeekBar bar) {
            }

            @Override
            public void onStopTrackingTouch(SeekBar bar) {
                if (prepared && !webMode) {
                    int d = video.getDuration();
                    if (d > 0) video.seekTo((int) (d * bar.getProgress() / 100.0));
                }
            }
        });

        WebSettings ws = web.getSettings();
        ws.setJavaScriptEnabled(true);
        ws.setDomStorageEnabled(true);
        ws.setMediaPlaybackRequiresUserGesture(false);
        ws.setAllowFileAccess(true);
        ws.setLoadWithOverviewMode(true);
        ws.setUseWideViewPort(true);
        web.setWebChromeClient(new android.webkit.WebChromeClient());
        web.setWebViewClient(new WebViewClient() {
            @Override
            public void onPageFinished(WebView view, String url) {
                clearTimeout();
                hideTip();
            }
        });
        web.setVisibility(View.GONE);

        tick = () -> {
            updateCtl();
            ui.postDelayed(tick, 500);
        };

        // 进入方式：影视点播传 group，直播传 live，直链播放传 linkKind + linkRaw
        String rawGroup = getIntent().getStringExtra("group");
        String rawLive = getIntent().getStringExtra("live");
        String rawLink = getIntent().getStringExtra("linkRaw");
        String linkKindIn = getIntent().getStringExtra("linkKind");

        if (rawLive != null && !rawLive.trim().isEmpty()) {
            mode = MODE_LIVE;
            parseLive(rawLive);
        } else if (rawLink != null && !rawLink.trim().isEmpty()) {
            mode = MODE_LINK;
            linkKind = "name".equals(linkKindIn) ? "name" : "link";
            linkRaw = rawLink.trim();
        } else {
            mode = MODE_VOD;
            parseGroup(rawGroup);
        }

        applyMode();
        loadConfigThen();
    }

    private void parseGroup(String raw) {
        try {
            if (raw != null) group = new JSONObject(raw);
            JSONArray arr = group.optJSONArray("sources");
            if (arr != null) sources = arr;
        } catch (Exception e) {
            /* 数据异常时按空处理 */
        }
    }

    private void parseLive(String raw) {
        try {
            JSONObject o = new JSONObject(raw);
            liveName = o.optString("name", "直播频道");
            liveGroup = o.optString("group", "");
            liveSrc = o.optString("src", "");
            liveUrl = o.optString("url", "");
        } catch (Exception e) {
            /* 数据异常时按空处理 */
        }
    }

    /** 按进入方式布置界面 */
    private void applyMode() {
        if (mode == MODE_LIVE) {
            tvTitle.setText(liveName);
            tvSrcLine.setText(liveSrc + (liveGroup.isEmpty() ? "" : " · " + liveGroup));
            belowBox.setVisibility(View.GONE);
            seek.setVisibility(View.GONE);
            tvTime.setVisibility(View.GONE);
            showTip("正在连接直播…");
        } else if (mode == MODE_LINK) {
            tvTitle.setText("直链播放");
            tvSrcLine.setText(linkKind.equals("name") ? "按视频名称解析" : "按视频链接解析");
            sourceBox.setVisibility(View.GONE);
            tvLabelLine.setText("解析线路");
            tvLabelEp.setText("选集");
            showTip("正在准备解析线路…");
        } else {
            tvTitle.setText(group.optString("title", "播放"));
            renderSources();
            renderLines();
            renderEpisodes();
            showTip("正在准备播放…");
        }
    }

    /** 读取后台配置（m3u8 解析地址与 VIP 解析地址），读完再开始播放 */
    private void loadConfigThen() {
        new Thread(() -> {
            try {
                JSONObject cfg = Api.config(PlayActivity.this, 12000);
                JSONObject c = cfg.optJSONObject("config");
                if (c != null) {
                    JSONArray arr = c.optJSONArray("parseUrls");
                    if (arr != null) {
                        for (int i = 0; i < arr.length(); i++) {
                            String u = arr.optString(i, "").trim();
                            if (!u.isEmpty()) parseUrls.add(u);
                        }
                    }
                    JSONArray vips = c.optJSONArray("vipParses");
                    if (vips != null) {
                        for (int i = 0; i < vips.length(); i++) {
                            Object o = vips.opt(i);
                            if (o instanceof String) {
                                String u = ((String) o).trim();
                                if (!u.isEmpty()) vipParses.add(new Vip("", u, "link"));
                            } else if (o instanceof JSONObject) {
                                JSONObject jo = (JSONObject) o;
                                String u = jo.optString("url", "").trim();
                                if (!u.isEmpty()) {
                                    vipParses.add(new Vip(jo.optString("name", "").trim(), u,
                                            "name".equals(jo.optString("type", "")) ? "name" : "link"));
                                }
                            }
                        }
                    }
                }
            } catch (Exception e) {
                /* 配置读不到时就按没有解析地址处理，直链本身是媒体流仍可播放 */
            }
            ui.post(this::onConfigReady);
        }).start();
    }

    private void onConfigReady() {
        if (mode == MODE_LINK) {
            startLink();
        } else if (mode == MODE_VOD) {
            playCurrent();
        }
        /* 直播不依赖后台解析地址，进入时已开始播放 */
    }

    private void replay() {
        if (mode == MODE_LIVE || mode == MODE_LINK) {
            candIndex = 0;
            playNextCandidate();
        } else {
            playCurrent();
        }
    }

    /* ---------------- 直播播放 ---------------- */

    private void startLive() {
        candidates.clear();
        candIndex = 0;
        String u = liveUrl.trim();
        if (u.isEmpty()) {
            showTip("这个频道没有可用的播放地址");
            return;
        }
        if (isMedia(u)) {
            candidates.add(new Cand(Api.proxy(this, u), "本站中转"));
            candidates.add(new Cand(u, "原地址"));
        } else {
            candidates.add(new Cand(u, "原地址"));
        }
        playNextCandidate();
    }

    /* ---------------- 直链播放 ---------------- */

    private void startLink() {
        buildLinkCandidates();
        renderLinkLines();
        candIndex = 0;
        if (candidates.isEmpty()) {
            showTip(linkKind.equals("name")
                    ? "后台还没有配置「名称」类型的解析地址。请到「后台管理 → 资源及解析 → VIP视频解析地址」添加后重试。"
                    : "后台还没有配置解析地址，当前按本站中转直接播放这个直链。");
            if (linkKind.equals("link") && isMedia(linkRaw)) {
                candidates.add(new Cand(Api.proxy(this, linkRaw), "本站中转直连"));
                candidates.add(new Cand(linkRaw, "本站中转直连"));
                playNextCandidate();
            }
            return;
        }
        playNextCandidate();
    }

    /**
     * 生成直链解析的候选：
     *   「链接」类型 → 先用后台「链接」类型的 VIP 解析地址；一条都没有时沿用 m3u8 解析地址（兼容旧配置）；
     *   「名称」类型 → 只用后台「名称」类型的 VIP 解析地址，不与「链接」类型混用。
     * 每条解析线路给出「原文拼接」与「编码拼接」两种写法，原文优先；输入本身是媒体直链时末尾追加本站中转兜底。
     */
    private void buildLinkCandidates() {
        candidates.clear();
        lineStart.clear();
        int n = 0;
        for (Vip v : vipParses) {
            if (!v.type.equals(linkKind)) continue;
            n++;
            addLine(v.name.isEmpty() ? ("解析线路 " + n) : v.name, v.url);
        }
        if (linkKind.equals("link") && n == 0) {
            for (String u : parseUrls) {
                n++;
                addLine("解析线路 " + n, u);
            }
        }
        if (linkKind.equals("link") && isMedia(linkRaw)) {
            if (!lineStart.containsKey("本站中转直连")) lineStart.put("本站中转直连", candidates.size());
            candidates.add(new Cand(Api.proxy(this, linkRaw), "本站中转直连"));
            candidates.add(new Cand(linkRaw, "本站中转直连"));
        }
    }

    private void addLine(String label, String base) {
        if (!lineStart.containsKey(label)) lineStart.put(label, candidates.size());
        String plain = joinParse(base, linkRaw, false);
        candidates.add(new Cand(plain, label));
        String enc = joinParse(base, linkRaw, true);
        if (!enc.equals(plain)) candidates.add(new Cand(enc, label));
    }

    /** 把解析地址与待解析内容拼成播放链接：含 {url} 占位符的按占位符替换，否则直接接在后面 */
    private String joinParse(String base, String raw, boolean encode) {
        String b = base == null ? "" : base.trim();
        if (b.isEmpty()) return "";
        String v = encode ? Api.enc(raw) : raw;
        if (b.contains("{url}")) return b.replace("{url}", v);
        return b + v;
    }

    private void renderLinkLines() {
        lineRow.removeAllViews();
        for (Map.Entry<String, Integer> e : lineStart.entrySet()) {
            final int start = e.getValue();
            final String label = e.getKey();
            lineRow.addView(chip(label, label.equals(curLineLabel), v -> {
                candIndex = start;
                playNextCandidate();
            }));
        }
        if (lineRow.getChildCount() == 0) lineRow.addView(hint("没有可用的解析线路"));
    }

    private void renderLinkEpisodes() {
        epRow.removeAllViews();
        int n = linkEps.length();
        for (int i = 0; i < n; i++) {
            final int idx = i;
            JSONObject e = linkEps.optJSONObject(i);
            String name = e == null ? "" : e.optString("name", "");
            if (name.isEmpty()) name = "第" + (i + 1) + "集";
            epRow.addView(chip(name, i == linkEpIndex, v -> {
                linkEpIndex = idx;
                renderLinkEpisodes();
                playLinkEpisode();
            }));
        }
        if (n == 0) epRow.addView(hint("当前没有识别到剧集"));
    }

    /** 点了某一集：用这一集的链接继续走当前解析线路 */
    private void playLinkEpisode() {
        JSONObject e = linkEps.optJSONObject(linkEpIndex);
        if (e == null) return;
        String u = e.optString("url", "").trim();
        if (u.isEmpty()) return;
        linkRaw = u;
        buildLinkCandidates();
        renderLinkLines();
        candIndex = 0;
        if (candidates.isEmpty()) {
            showTip("没有可用的解析线路了，可返回后换一条解析地址再试。");
            return;
        }
        playNextCandidate();
    }

    /* ---------------- 资源源 / 线路 / 选集（影视点播） ---------------- */

    private void setPlayerSize() {
        LinearLayout.LayoutParams lp = (LinearLayout.LayoutParams) playerBox.getLayoutParams();
        if (fullscreen) {
            lp.height = 0;
            lp.weight = 1f;
        } else {
            lp.weight = 0f;
            int w = getResources().getDisplayMetrics().widthPixels;
            int h = (int) (w * 9 / 16.0);
            int max = (int) (getResources().getDisplayMetrics().heightPixels * 0.7);
            if (h > max) h = max;
            lp.height = h;
        }
        playerBox.setLayoutParams(lp);
    }

    private void toggleFullscreen() {
        fullscreen = !fullscreen;
        topBar.setVisibility(fullscreen ? View.GONE : View.VISIBLE);
        belowBox.setVisibility((fullscreen || mode == MODE_LIVE) ? View.GONE : View.VISIBLE);
        setPlayerSize();
        setRequestedOrientation(fullscreen
                ? ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                : ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED);
    }

    private void renderSources() {
        sourceRow.removeAllViews();
        int n = sources.length();
        for (int i = 0; i < n; i++) {
            final int idx = i;
            JSONObject s = sources.optJSONObject(i);
            String name = s == null ? "" : s.optString("sourceName", "");
            if (name.isEmpty()) name = "资源站" + (i + 1);
            sourceRow.addView(chip(name, i == curSource, v -> {
                curSource = idx;
                curLine = 0;
                curEp = 0;
                renderSources();
                renderLines();
                renderEpisodes();
                playCurrent();
            }));
        }
        if (n == 0) sourceRow.addView(hint("该视频没有可用的资源源"));
        updateSrcLineLabel();
    }

    private JSONArray currentLines() {
        JSONObject s = sources.optJSONObject(curSource);
        return s == null ? null : s.optJSONArray("lines");
    }

    private JSONArray currentEpisodes() {
        JSONArray lines = currentLines();
        if (lines == null || curLine < 0 || curLine >= lines.length()) return null;
        JSONObject l = lines.optJSONObject(curLine);
        return l == null ? null : l.optJSONArray("episodes");
    }

    private JSONObject currentEpisode() {
        JSONArray eps = currentEpisodes();
        if (eps == null || curEp < 0 || curEp >= eps.length()) return null;
        return eps.optJSONObject(curEp);
    }

    private void renderLines() {
        lineRow.removeAllViews();
        JSONArray lines = currentLines();
        int n = lines == null ? 0 : lines.length();
        for (int i = 0; i < n; i++) {
            final int idx = i;
            JSONObject l = lines.optJSONObject(i);
            String name = l == null ? "" : l.optString("name", "");
            String from = l == null ? "" : l.optString("from", "");
            String label = name.isEmpty() ? ("线路" + (i + 1)) : name;
            if (!from.isEmpty() && !label.contains(from)) label = label + " · " + from;
            lineRow.addView(chip(label, i == curLine, v -> {
                curLine = idx;
                curEp = 0;
                renderLines();
                renderEpisodes();
                playCurrent();
            }));
        }
        if (n == 0) lineRow.addView(hint("该资源源没有可用线路"));
        updateSrcLineLabel();
    }

    private void renderEpisodes() {
        epRow.removeAllViews();
        JSONArray eps = currentEpisodes();
        int n = eps == null ? 0 : eps.length();
        for (int i = 0; i < n; i++) {
            final int idx = i;
            JSONObject e = eps.optJSONObject(i);
            String name = e == null ? "" : e.optString("name", "");
            if (name.isEmpty()) name = "第" + (i + 1) + "集";
            epRow.addView(chip(name, i == curEp, v -> {
                curEp = idx;
                renderEpisodes();
                playCurrent();
            }));
        }
        if (n == 0) epRow.addView(hint("该线路没有可播放的剧集"));
    }

    private void updateSrcLineLabel() {
        StringBuilder sb = new StringBuilder();
        JSONObject s = sources.optJSONObject(curSource);
        if (s != null) {
            String n = s.optString("sourceName", "");
            if (!n.isEmpty()) sb.append(n);
        }
        JSONArray lines = currentLines();
        if (lines != null && curLine < lines.length()) {
            JSONObject l = lines.optJSONObject(curLine);
            if (l != null) {
                if (sb.length() > 0) sb.append(" / ");
                sb.append(l.optString("name", ""));
            }
        }
        tvSrcLine.setText(sb.toString());
    }

    private Button chip(String text, boolean active, View.OnClickListener l) {
        Button b = new Button(this);
        b.setText(text);
        b.setTextSize(13);
        b.setAllCaps(false);
        b.setTextColor(getResources().getColor(active ? R.color.text_onbrand : R.color.text_main));
        b.setBackgroundResource(active ? R.drawable.chip_on : R.drawable.chip_off);
        b.setPadding(dp(12), dp(6), dp(12), dp(6));
        b.setMinimumWidth(0);
        b.setMinimumHeight(0);
        b.setFocusable(true);
        b.setOnClickListener(l);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.rightMargin = dp(6);
        lp.bottomMargin = dp(6);
        b.setLayoutParams(lp);
        return b;
    }

    private TextView hint(String s) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(12);
        t.setTextColor(getResources().getColor(R.color.text_dim));
        t.setPadding(dp(4), dp(8), dp(4), dp(8));
        return t;
    }

    /* ---------------- 播放 ---------------- */

    private void playCurrent() {
        JSONObject e = currentEpisode();
        String url = e == null ? "" : e.optString("url", "").trim();
        if (url.isEmpty()) {
            showTip("这个剧集没有可用的播放地址，请换一个线路或资源源");
            return;
        }
        candidates.clear();
        candidates.addAll(buildCandidates(url));
        candIndex = 0;
        playNextCandidate();
    }

    /** 影视点播的候选地址：直链媒体走本站中转，网页类再依次叠加后台配置的 m3u8 解析地址 */
    private List<Cand> buildCandidates(String raw) {
        List<Cand> out = new ArrayList<Cand>();
        String u = raw.trim();
        if (u.isEmpty()) return out;
        if (isMedia(u)) {
            out.add(new Cand(Api.proxy(this, u), "本站中转"));
            out.add(new Cand(u, "原地址"));
            return out;
        }
        if (u.startsWith("http")) {
            String m3 = u.replaceAll("/+$", "") + "/index.m3u8";
            out.add(new Cand(Api.proxy(this, m3), "本站中转"));
        }
        int n = 0;
        for (String p : parseUrls) {
            String t = p.trim();
            if (t.isEmpty()) continue;
            n++;
            out.add(new Cand(t.contains("{url}") ? t.replace("{url}", Api.enc(u)) : t + Api.enc(u),
                    "解析 " + n));
        }
        out.add(new Cand(Api.proxy(this, u), "本站中转"));
        out.add(new Cand(u, "原地址"));
        return out;
    }

    private boolean isMedia(String u) {
        if (u == null) return false;
        if (u.contains("/api/proxy")) return true;
        return MEDIA.matcher(u).find();
    }

    private void playNextCandidate() {
        if (candIndex >= candidates.size()) {
            webFallback();
            return;
        }
        Cand c = candidates.get(candIndex++);
        curLineLabel = c.label;
        if (mode == MODE_LINK) renderLinkLines();
        showTip(mode == MODE_LIVE
                ? "正在连接直播…（已试 " + candIndex + " / " + candidates.size() + " 个地址）"
                : "正在播放…（已试 " + candIndex + " / " + candidates.size() + " 个地址）");
        if (isMedia(c.url)) {
            mediaPlay(c.url);
        } else {
            probeThenPlay(c.url);
        }
    }

    private void probeThenPlay(final String url) {
        showTip("正在解析播放地址…");
        new Thread(() -> {
            JSONObject r = null;
            try {
                r = Api.probeLink(PlayActivity.this, url, 12000);
            } catch (Exception e) {
                r = null;
            }
            final JSONObject fr = r;
            ui.post(() -> {
                if (fr != null && fr.optBoolean("ok", false)) {
                    handleEpisodes(fr.optJSONArray("episodes"));
                    String u = fr.optString("url", url);
                    if ("media".equals(fr.optString("kind"))) {
                        mediaPlay(u);
                    } else {
                        webPlay(u);
                    }
                } else if (isMedia(url)) {
                    mediaPlay(url);
                } else {
                    playNextCandidate();
                }
            });
        }).start();
    }

    /** 解析出的页面里若带着同一部剧的各集，显示在播放器底部的选集条里 */
    private void handleEpisodes(JSONArray eps) {
        if (mode == MODE_LINK && eps != null && eps.length() >= 2) {
            boolean same = eps.length() == linkEps.length();
            linkEps = eps;
            if (!same) linkEpIndex = 0;
            renderLinkEpisodes();
        }
    }

    private void mediaPlay(final String url) {
        webMode = false;
        web.setVisibility(View.GONE);
        video.setVisibility(View.VISIBLE);
        ctlBar.setVisibility(View.VISIBLE);
        prepared = false;
        clearTimeout();

        video.setVideoURI(Uri.parse(url));
        video.setOnPreparedListener(mp -> {
            prepared = true;
            clearTimeout();
            hideTip();
            video.start();
            btnPlay.setText("⏸");
            startTick();
        });
        video.setOnErrorListener((mp, what, extra) -> {
            clearTimeout();
            ui.post(this::playNextCandidate);
            return true;
        });
        video.setOnCompletionListener(mp -> {
            if (mode == MODE_VOD) {
                JSONArray eps = currentEpisodes();
                if (eps != null && curEp + 1 < eps.length()) {
                    curEp++;
                    renderEpisodes();
                    playCurrent();
                }
            } else if (mode == MODE_LINK) {
                if (linkEpIndex + 1 < linkEps.length()) {
                    linkEpIndex++;
                    renderLinkEpisodes();
                    playLinkEpisode();
                }
            }
        });

        mediaTimeout = () -> {
            if (!prepared) playNextCandidate();
        };
        ui.postDelayed(mediaTimeout, 12000);
    }

    private void webPlay(final String url) {
        webMode = true;
        prepared = false;
        clearTimeout();
        ctlBar.setVisibility(View.GONE);
        video.setVisibility(View.GONE);
        try {
            video.stopPlayback();
        } catch (Exception e) {
            /* 忽略 */
        }
        web.setVisibility(View.VISIBLE);
        showTip("正在打开网页播放页…");
        web.setWebViewClient(new WebViewClient() {
            @Override
            public void onPageFinished(WebView view, String url) {
                clearTimeout();
                hideTip();
            }
        });
        web.loadUrl(url);
        mediaTimeout = () -> {
            if (webMode) playNextCandidate();
        };
        ui.postDelayed(mediaTimeout, 20000);
    }

    /** 最后的兜底：用内置 hls.js 播放器页播放候选里的第一条媒体流（照顾原生播放能力较弱的老设备） */
    private void webFallback() {
        String m = null;
        for (Cand c : candidates) {
            if (c.url.contains("/api/proxy") || isMedia(c.url)) {
                m = c.url;
                break;
            }
        }
        if (m == null) {
            showTip(mode == MODE_LIVE
                    ? "这个频道暂时播不出来，可返回换一个频道再试"
                    : "已依次尝试全部播放地址，仍然播不出来；可换一个线路或资源源再试");
            return;
        }
        webMode = true;
        prepared = false;
        clearTimeout();
        ctlBar.setVisibility(View.GONE);
        video.setVisibility(View.GONE);
        try {
            video.stopPlayback();
        } catch (Exception e) {
            /* 忽略 */
        }
        web.setVisibility(View.VISIBLE);
        showTip("原生播放器播不出来，正在用内置播放器兜底…");
        final String f = m;
        web.setWebViewClient(new WebViewClient() {
            @Override
            public void onPageFinished(WebView view, String url) {
                hideTip();
                view.evaluateJavascript("playUrl(" + JSONObject.quote(f) + ")", null);
            }
        });
        web.loadUrl("file:///android_asset/player.html");
    }

    private void togglePlay() {
        if (webMode) return;
        if (!prepared) {
            replay();
            return;
        }
        if (video.isPlaying()) {
            video.pause();
        } else {
            video.start();
        }
    }

    private void startTick() {
        ui.removeCallbacks(tick);
        ui.postDelayed(tick, 500);
    }

    private void updateCtl() {
        if (webMode || !prepared) return;
        int d = video.getDuration();
        int p = video.getCurrentPosition();
        if (d > 0) seek.setProgress((int) (p * 100L / d));
        tvTime.setText(fmt(p) + " / " + fmt(d));
        btnPlay.setText(video.isPlaying() ? "⏸" : "▶");
    }

    private void clearTimeout() {
        if (mediaTimeout != null) {
            ui.removeCallbacks(mediaTimeout);
            mediaTimeout = null;
        }
    }

    private String fmt(int ms) {
        if (ms < 0) ms = 0;
        int s = ms / 1000;
        int m = s / 60;
        int sec = s % 60;
        int h = m / 60;
        m = m % 60;
        if (h > 0) return String.format("%d:%02d:%02d", h, m, sec);
        return String.format("%02d:%02d", m, sec);
    }

    private void showTip(String s) {
        tvTip.setText(s);
        tvTip.setVisibility(View.VISIBLE);
    }

    private void hideTip() {
        tvTip.setVisibility(View.GONE);
    }

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density + 0.5f);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        try {
            video.stopPlayback();
        } catch (Exception e) {
            /* 忽略 */
        }
        if (mediaTimeout != null) ui.removeCallbacks(mediaTimeout);
        if (tick != null) ui.removeCallbacks(tick);
        if (web != null) {
            try {
                web.loadUrl("about:blank");
                web.destroy();
            } catch (Exception e) {
                /* 忽略 */
            }
        }
    }

    /** 一条候选播放地址：url 与它所属的线路名 */
    private static class Cand {
        final String url;
        final String label;

        Cand(String url, String label) {
            this.url = url;
            this.label = label;
        }
    }

    /** 后台配置的一条 VIP 解析地址：名称 + 地址 + 类型（链接 / 名称） */
    private static class Vip {
        final String name;
        final String url;
        final String type;

        Vip(String name, String url, String type) {
            this.name = name;
            this.url = url;
            this.type = type;
        }
    }
}
