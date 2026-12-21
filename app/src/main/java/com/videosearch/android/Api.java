package com.videosearch.android;

import android.content.Context;

import org.json.JSONObject;

import java.io.UnsupportedEncodingException;
import java.net.URLEncoder;

/**
 * 服务端接口封装。本项目只使用服务端的「只读」接口，
 * 不涉及登录、不涉及任何后台管理功能。
 */
public final class Api {

    private Api() {
    }

    public static String enc(String s) {
        try {
            return URLEncoder.encode(s == null ? "" : s, "UTF-8").replace("+", "%20");
        } catch (UnsupportedEncodingException e) {
            return s == null ? "" : s;
        }
    }

    /** 站点信息：名称、资源站名、解析地址、广告等 */
    public static JSONObject config(Context c, int timeoutMs) throws Exception {
        return new JSONObject(Http.get(Prefs.base(c) + "/api/config", timeoutMs));
    }

    /** 搜索：返回 { ok, list, count, blocked, errors } */
    public static JSONObject search(Context c, String wd, int timeoutMs) throws Exception {
        return new JSONObject(Http.get(Prefs.base(c) + "/api/search?wd=" + enc(wd), timeoutMs));
    }

    /** 推荐视频（最新发布）：返回 { ok, count, list:[...] }，结构与搜索结果一致 */
    public static JSONObject latest(Context c, int limit, int timeoutMs) throws Exception {
        return new JSONObject(Http.get(
                Prefs.base(c) + "/api/latest?limit=" + limit, timeoutMs));
    }

    /** 直播频道：返回 { ok, count, groups:[{id,name,channels:[{name,group,logo,url}],error}] } */
    public static JSONObject live(Context c, boolean refresh, int timeoutMs) throws Exception {
        return new JSONObject(Http.get(
                Prefs.base(c) + "/api/live" + (refresh ? "?refresh=1" : ""), timeoutMs));
    }

    /** 连通性测试：服务端返回 {"ok":true} */
    public static boolean ping(Context c, int timeoutMs) {
        try {
            String r = Http.get(Prefs.base(c) + "/api/ping", timeoutMs);
            return r != null && r.indexOf("\"ok\":true") >= 0;
        } catch (Exception e) {
            return false;
        }
    }

    /** 判断一条解析线路返回的是媒体流还是网页播放页 */
    public static JSONObject probeLink(Context c, String raw, int timeoutMs) throws Exception {
        return new JSONObject(Http.get(Prefs.base(c) + "/api/link/probe?url=" + enc(raw), timeoutMs));
    }

    /** 取某条播放页链接下同一部剧的各集 */
    public static JSONObject linkEpisodes(Context c, String raw, int timeoutMs) throws Exception {
        return new JSONObject(Http.get(Prefs.base(c) + "/api/link/episodes?url=" + enc(raw), timeoutMs));
    }

    /** 把上游播放地址交给本服务中转，绕开跨域与防盗链 */
    public static String proxy(Context c, String raw) {
        return Prefs.base(c) + "/api/proxy?url=" + enc(raw);
    }
}
