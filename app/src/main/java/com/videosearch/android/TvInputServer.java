package com.videosearch.android;

import android.content.Context;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URLDecoder;

/**
 * 电视端「扫码输入」用的极简 HTTP 服务。
 *
 * 电视上打字难，所以电视端把「输入框」做成二维码：手机扫码后打开这个服务提供的小页面，
 * 在手机上把内容打完，点「发送到电视」，内容就回填到电视上的输入框里。
 *
 * 只使用 Android 自带的网络类，不依赖任何第三方库；仅监听本机局域网地址与端口，
 * 不在应用外暴露任何数据。
 */
public final class TvInputServer {

    private static TvInputServer inst;

    private ServerSocket ss;
    private int port = 0;
    private volatile boolean running = false;

    private volatile String text = null;
    private volatile long seq = 0;

    private TvInputServer() {
    }

    public static synchronized TvInputServer get(Context c) {
        if (inst == null) inst = new TvInputServer();
        return inst;
    }

    /** 启动服务；返回监听端口，失败返回 -1。重复调用会直接返回已用的端口。 */
    public synchronized int start() {
        if (port > 0 && running) return port;
        for (int p = 8099; p <= 8120; p++) {
            try {
                ServerSocket s = new ServerSocket();
                s.setReuseAddress(true);
                s.bind(new InetSocketAddress(p), 50);
                ss = s;
                port = p;
                running = true;
                Thread t = new Thread(this::loop, "tv-input");
                t.setDaemon(true);
                t.start();
                return port;
            } catch (Exception e) {
                /* 端口被占用就换下一个 */
            }
        }
        return -1;
    }

    public int port() {
        return port;
    }

    public long seq() {
        return seq;
    }

    public String lastText() {
        return text;
    }

    private void loop() {
        while (running) {
            try {
                final Socket s = ss.accept();
                Thread t = new Thread(() -> handle(s), "tv-input-conn");
                t.setDaemon(true);
                t.start();
            } catch (Exception e) {
                if (!running) break;
            }
        }
    }

    private void handle(Socket s) {
        try {
            s.setSoTimeout(8000);
            InputStream in = s.getInputStream();
            OutputStream out = s.getOutputStream();

            ByteArrayOutputStream head = new ByteArrayOutputStream();
            int b;
            while ((b = in.read()) != -1) {
                head.write(b);
                byte[] arr = head.toByteArray();
                int n = arr.length;
                if (n >= 4 && arr[n - 4] == '\r' && arr[n - 3] == '\n'
                        && arr[n - 2] == '\r' && arr[n - 1] == '\n') break;
                if (n >= 2 && arr[n - 2] == '\n' && arr[n - 1] == '\n') break;
            }
            String h = new String(head.toByteArray(), "UTF-8");
            String[] lines = h.split("\r?\n");
            String reqLine = lines.length > 0 ? lines[0] : "";
            String[] parts = reqLine.split(" ");
            String method = parts.length > 0 ? parts[0] : "GET";
            String rawPath = parts.length > 1 ? parts[1] : "/";

            int contentLen = 0;
            for (String ln : lines) {
                int c = ln.indexOf(':');
                if (c > 0 && ln.substring(0, c).trim().equalsIgnoreCase("Content-Length")) {
                    try {
                        contentLen = Integer.parseInt(ln.substring(c + 1).trim());
                    } catch (Exception e) {
                        contentLen = 0;
                    }
                }
            }
            String body = "";
            if (contentLen > 0) {
                byte[] buf = new byte[contentLen];
                int got = 0;
                while (got < contentLen) {
                    int r = in.read(buf, got, contentLen - got);
                    if (r < 0) break;
                    got += r;
                }
                body = new String(buf, 0, got, "UTF-8");
            }

            String route = rawPath;
            String query = "";
            int q = rawPath.indexOf('?');
            if (q >= 0) {
                route = rawPath.substring(0, q);
                query = rawPath.substring(q + 1);
            }

            if (route.equals("/") || route.equals("/index.html")) {
                respond(out, 200, inputPage());
            } else if (route.equals("/send")) {
                String t;
                if ("POST".equalsIgnoreCase(method)) t = formField(body, "text");
                else t = param(query, "text");
                boolean ok = t != null && !t.trim().isEmpty();
                if (ok) {
                    text = t.trim();
                    seq++;
                }
                respond(out, 200, donePage(ok));
            } else if (route.equals("/ping")) {
                respond(out, 200, "ok");
            } else {
                respond(out, 404, "not found");
            }
            out.flush();
        } catch (Exception e) {
            /* 单次请求出错不影响后续使用 */
        } finally {
            try {
                s.close();
            } catch (Exception e) {
                /* 忽略 */
            }
        }
    }

    private void respond(OutputStream out, int code, String html) throws Exception {
        byte[] body = html.getBytes("UTF-8");
        String head = "HTTP/1.1 " + code + " " + (code == 200 ? "OK" : "Not Found") + "\r\n"
                + "Content-Type: text/html; charset=utf-8\r\n"
                + "Content-Length: " + body.length + "\r\n"
                + "Cache-Control: no-store\r\n"
                + "Connection: close\r\n\r\n";
        out.write(head.getBytes("UTF-8"));
        out.write(body);
    }

    private static String param(String query, String key) {
        if (query == null || query.isEmpty()) return null;
        for (String kv : query.split("&")) {
            int e = kv.indexOf('=');
            if (e <= 0) continue;
            String k = kv.substring(0, e);
            if (k.equals(key)) return urlDecode(kv.substring(e + 1));
        }
        return null;
    }

    private static String formField(String body, String key) {
        return param(body, key);
    }

    private static String urlDecode(String s) {
        try {
            return URLDecoder.decode(s == null ? "" : s, "UTF-8");
        } catch (Exception e) {
            return s == null ? "" : s;
        }
    }

    private static String inputPage() {
        return "<!doctype html><html lang=\"zh-CN\"><head><meta charset=\"utf-8\">"
                + "<meta name=\"viewport\" content=\"width=device-width,initial-scale=1,maximum-scale=1\">"
                + "<title>输入到电视</title><style>"
                + "body{margin:0;background:#0f1216;color:#e8ecf2;font-family:-apple-system,"
                + "BlinkMacSystemFont,'Segoe UI',Roboto,'Helvetica Neue',Arial,sans-serif;padding:22px}"
                + "h1{font-size:19px;margin:6px 0 4px}p{color:#8a93a3;font-size:13px;margin:4px 0 16px}"
                + "input,textarea{width:100%;box-sizing:border-box;padding:14px;font-size:17px;border-radius:10px;"
                + "border:1px solid #2a313c;background:#1a1f27;color:#e8ecf2;outline:none}"
                + "textarea{height:120px;resize:vertical}"
                + "button{margin-top:14px;width:100%;padding:14px;font-size:17px;border:0;border-radius:10px;"
                + "background:linear-gradient(135deg,#3d6bff,#2b4fd8);color:#fff;font-weight:700}"
                + "button:active{opacity:.85}.tip{margin-top:12px;font-size:12px;color:#8a93a3}"
                + "</style></head><body>"
                + "<h1>输入内容，发送到电视</h1>"
                + "<p>在这里打字比用遥控器快得多。打完点下面的按钮即可。</p>"
                + "<form method=\"post\" action=\"/send\">"
                + "<textarea name=\"text\" autofocus placeholder=\"在这里输入片名、链接或服务器地址…\"></textarea>"
                + "<button type=\"submit\">发送到电视</button></form>"
                + "<div class=\"tip\">发送后，电视上的输入框会自动填好，本页可以关掉。</div>"
                + "</body></html>";
    }

    private static String donePage(boolean ok) {
        String msg = ok ? "已发送到电视，可以关掉本页了" : "没有收到内容，请返回重试";
        String color = ok ? "#39c07a" : "#e05a5a";
        return "<!doctype html><html lang=\"zh-CN\"><head><meta charset=\"utf-8\">"
                + "<meta name=\"viewport\" content=\"width=device-width,initial-scale=1\">"
                + "<title>已发送</title><style>body{margin:0;background:#0f1216;color:#e8ecf2;"
                + "font-family:-apple-system,BlinkMacSystemFont,'Segoe UI',Roboto,Arial,sans-serif;"
                + "display:flex;min-height:100vh;align-items:center;justify-content:center;text-align:center}"
                + "div{padding:24px}.big{font-size:52px}.msg{font-size:17px;margin-top:10px;color:" + color + "}"
                + "</style></head><body><div><div class=\"big\">" + (ok ? "&#10004;" : "&#10007;")
                + "</div><div class=\"msg\">" + msg + "</div></div></body></html>";
    }
}
