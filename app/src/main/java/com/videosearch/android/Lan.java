package com.videosearch.android;

import java.net.InetAddress;
import java.net.InterfaceAddress;
import java.net.NetworkInterface;
import java.util.Enumeration;

/**
 * 取本机在局域网里的 IPv4 地址。
 * 电视 / 盒子 / 手机与扫码的那台手机处在同一网络时，手机才能访问到本机，
 * 因此这里优先返回最常见的内网网段（192.168.x / 10.x / 172.16-31.x）。
 */
public final class Lan {

    private Lan() {
    }

    public static String ipv4() {
        try {
            Enumeration<NetworkInterface> e = NetworkInterface.getNetworkInterfaces();
            String best = null;
            int bestRank = 99;
            while (e != null && e.hasMoreElements()) {
                NetworkInterface ni = e.nextElement();
                try {
                    if (!ni.isUp() || ni.isLoopback()) continue;
                } catch (Exception ex) {
                    continue;
                }
                String nm = ni.getName() == null ? "" : ni.getName().toLowerCase();
                int base = (nm.startsWith("wlan") || nm.startsWith("eth")
                        || nm.startsWith("en") || nm.startsWith("ap")) ? 0 : 3;
                for (InterfaceAddress ia : ni.getInterfaceAddresses()) {
                    if (ia == null) continue;
                    InetAddress a = ia.getAddress();
                    if (a == null || a.isLoopbackAddress()) continue;
                    String ip = a.getHostAddress();
                    if (ip == null || ip.indexOf(':') >= 0) continue;
                    int r = base + rank(ip);
                    if (r < bestRank) {
                        bestRank = r;
                        best = ip;
                    }
                }
            }
            return best;
        } catch (Exception ex) {
            return null;
        }
    }

    private static int rank(String ip) {
        if (ip.startsWith("192.168.")) return 0;
        if (ip.startsWith("10.")) return 1;
        if (ip.startsWith("172.")) {
            try {
                int dot = ip.indexOf('.', 4);
                int s = Integer.parseInt(ip.substring(4, dot));
                if (s >= 16 && s <= 31) return 2;
            } catch (Exception e) {
                /* 非法网段按普通地址处理 */
            }
            return 5;
        }
        if (ip.startsWith("169.254.")) return 9;
        return 4;
    }
}
