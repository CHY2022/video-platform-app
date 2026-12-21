package com.videosearch.android;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.zip.GZIPInputStream;

/**
 * 极简 HTTP 客户端：只使用系统自带类，不引入任何第三方库。
 * 所有请求都强制按 UTF-8 解码，避免中文乱码。
 */
public final class Http {

    public static final String UA =
            "Mozilla/5.0 (Linux; Android 10) AppleWebKit/537.36 (KHTML, like Gecko) "
                    + "Chrome/120.0.0.0 Mobile Safari/537.36";

    private Http() {
    }

    public static HttpURLConnection open(String url, int timeoutMs) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(timeoutMs);
        c.setReadTimeout(timeoutMs);
        c.setRequestProperty("User-Agent", UA);
        c.setRequestProperty("Accept", "*/*");
        c.setRequestProperty("Accept-Language", "zh-CN,zh;q=0.9");
        c.setInstanceFollowRedirects(true);
        return c;
    }

    public static String get(String url, int timeoutMs) throws Exception {
        return new String(getBytes(url, timeoutMs), "UTF-8");
    }

    public static byte[] getBytes(String url, int timeoutMs) throws Exception {
        HttpURLConnection c = open(url, timeoutMs);
        try {
            int code = c.getResponseCode();
            InputStream in = code >= 400 ? c.getErrorStream() : c.getInputStream();
            if (in == null) return new byte[0];
            if ("gzip".equalsIgnoreCase(c.getContentEncoding())) {
                in = new GZIPInputStream(in);
            }
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) {
                bos.write(buf, 0, n);
            }
            in.close();
            return bos.toByteArray();
        } finally {
            c.disconnect();
        }
    }
}
