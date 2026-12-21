package com.videosearch.android;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** 极简 QR Code 编码器（字节模式，版本 1-10，EC 级别 L/M/Q/H）。零第三方依赖。 */
public final class QrCode {

    // EC 表：EC[level][version-1] = {每块纠错码字数, 组1块数, 组1数据码字, 组2块数, 组2数据码字}
    // level 顺序：0=L, 1=M, 2=Q, 3=H
    private static final int[][][] EC = {
        { // L
            {7,1,19,0,0},{10,1,34,0,0},{15,1,55,0,0},{20,1,80,0,0},{26,1,108,0,0},
            {18,2,68,0,0},{20,2,78,0,0},{24,2,97,0,0},{30,2,116,0,0},{18,2,68,2,69}
        },
        { // M
            {10,1,16,0,0},{16,1,28,0,0},{26,1,44,0,0},{18,2,32,0,0},{24,2,43,0,0},
            {16,4,27,0,0},{18,4,31,0,0},{22,2,38,2,39},{22,3,36,2,37},{26,4,43,1,44}
        },
        { // Q
            {13,1,13,0,0},{22,1,22,0,0},{18,2,17,0,0},{26,2,24,0,0},{18,2,15,2,16},
            {24,4,19,0,0},{18,2,14,4,15},{22,4,18,2,19},{20,4,16,4,17},{24,6,19,2,20}
        },
        { // H
            {17,1,9,0,0},{28,1,16,0,0},{22,2,13,0,0},{16,4,9,0,0},{22,2,11,2,12},
            {28,4,15,0,0},{26,4,13,1,14},{26,4,14,2,15},{24,4,12,4,13},{28,6,15,2,16}
        }
    };

    private static final int[] LEVEL_BITS = {1, 0, 3, 2};   // L,M,Q,H 的规格编码

    private static final int[][] ALIGN = {
        {},                       // v1
        {6,18},{6,22},{6,26},{6,30},{6,34},{6,22,38},{6,24,42},{6,26,46},{6,28,50}
    };

    private final int version;
    private final int level;
    private final int size;
    private final boolean[][] mod;
    private final boolean[][] fn;

    private QrCode(int version, int level, int forceMask) {
        this.version = version;
        this.level = level;
        this.size = version * 4 + 17;
        this.mod = new boolean[size][size];
        this.fn = new boolean[size][size];
    }

    public static boolean[][] build(String text, int level, int forceMask) {
        byte[] data = utf8(text);
        int version = chooseVersion(data.length, level);
        if (version < 0) throw new IllegalArgumentException("内容过长");
        QrCode q = new QrCode(version, level, forceMask);
        byte[] all = makeCodewords(data, version, level);
        q.drawFunctionPatterns();
        q.drawCodewords(all);
        int mask = forceMask >= 0 ? forceMask : q.chooseMask();
        q.applyMask(mask);
        q.drawFormatBits(mask);
        if (version >= 7) q.drawVersion();
        return q.mod;
    }

    private static int[] table(int level, int version) { return EC[level][version - 1]; }

    private static int dataCodewords(int level, int version) {
        int[] t = table(level, version);
        return t[1] * t[2] + t[3] * t[4];
    }

    private static int chooseVersion(int len, int level) {
        for (int v = 1; v <= 10; v++) {
            int cci = v <= 9 ? 8 : 16;
            if (4 + cci + len * 8 <= dataCodewords(level, v) * 8) return v;
        }
        return -1;
    }

    /* ---------- 码字生成 ---------- */
    private static byte[] makeCodewords(byte[] data, int version, int level) {
        int totalData = dataCodewords(level, version);
        List<Integer> bits = new ArrayList<Integer>();
        append(bits, 0x4, 4);
        append(bits, data.length, version <= 9 ? 8 : 16);
        for (byte b : data) append(bits, b & 0xFF, 8);
        int cap = totalData * 8;
        int term = Math.min(4, cap - bits.size());
        append(bits, 0, term);
        append(bits, 0, (8 - bits.size() % 8) % 8);
        for (int pad = 0xEC; bits.size() < cap; pad ^= 0xEC ^ 0x11) append(bits, pad, 8);

        byte[] dcw = new byte[totalData];
        for (int i = 0; i < totalData; i++) {
            int v = 0;
            for (int j = 0; j < 8; j++) v = (v << 1) | bits.get(i * 8 + j);
            dcw[i] = (byte) v;
        }

        int[] t = table(level, version);
        int ecLen = t[0];
        int[] blockLens = new int[t[1] + t[3]];
        for (int i = 0; i < t[1]; i++) blockLens[i] = t[2];
        for (int i = 0; i < t[3]; i++) blockLens[t[1] + i] = t[4];

        List<byte[]> dblocks = new ArrayList<byte[]>();
        List<byte[]> eblocks = new ArrayList<byte[]>();
        int[] gen = rsGen(ecLen);
        int off = 0;
        for (int bl : blockLens) {
            byte[] d = Arrays.copyOfRange(dcw, off, off + bl);
            off += bl;
            dblocks.add(d);
            eblocks.add(rsRemainder(d, gen, ecLen));
        }

        List<Byte> out = new ArrayList<Byte>();
        int maxD = 0;
        for (int bl : blockLens) maxD = Math.max(maxD, bl);
        for (int i = 0; i < maxD; i++)
            for (byte[] d : dblocks) if (i < d.length) out.add(d[i]);
        for (int i = 0; i < ecLen; i++)
            for (byte[] e : eblocks) out.add(e[i]);

        byte[] res = new byte[out.size()];
        for (int i = 0; i < out.size(); i++) res[i] = out.get(i);
        return res;
    }

    private static void append(List<Integer> bits, int val, int len) {
        for (int i = len - 1; i >= 0; i--) bits.add((val >>> i) & 1);
    }

    /* ---------- GF(256) 与 RS ---------- */
    private static int gfMul(int a, int b) {
        int r = 0;
        for (int i = 7; i >= 0; i--) {
            r = ((r << 1) ^ ((r >>> 7) * 0x11D)) & 0xFF;
            r ^= ((b >>> i) & 1) * a;
        }
        return r & 0xFF;
    }

    private static int gfExp(int e) {
        int r = 1;
        for (int i = 0; i < e; i++) r = gfMul(r, 2);
        return r;
    }

    private static int[] rsGen(int n) {
        int[] g = {1};
        for (int i = 0; i < n; i++) {
            int[] ng = new int[g.length + 1];
            for (int j = 0; j < g.length; j++) {
                ng[j] ^= g[j];
                ng[j + 1] ^= gfMul(g[j], gfExp(i));
            }
            g = ng;
        }
        return g;
    }

    private static byte[] rsRemainder(byte[] data, int[] gen, int ecLen) {
        byte[] rem = new byte[ecLen];
        for (byte b : data) {
            int factor = (b ^ rem[0]) & 0xFF;
            System.arraycopy(rem, 1, rem, 0, ecLen - 1);
            rem[ecLen - 1] = 0;
            for (int i = 0; i < ecLen; i++) rem[i] ^= (byte) gfMul(gen[i + 1], factor);
        }
        return rem;
    }

    /* ---------- 矩阵绘制 ---------- */
    private void setFn(int row, int col, boolean dark) {
        mod[row][col] = dark;
        fn[row][col] = true;
    }

    private void drawFunctionPatterns() {
        for (int i = 0; i < size; i++) {
            setFn(6, i, i % 2 == 0);
            setFn(i, 6, i % 2 == 0);
        }
        drawFinder(3, 3);
        drawFinder(3, size - 4);
        drawFinder(size - 4, 3);
        int[] ap = ALIGN[version - 1];
        for (int r : ap) for (int c : ap) {
            if ((r == 6 && c == 6) || (r == 6 && c == size - 7) || (r == size - 7 && c == 6)) continue;
            for (int dy = -2; dy <= 2; dy++)
                for (int dx = -2; dx <= 2; dx++)
                    setFn(r + dy, c + dx, Math.max(Math.abs(dy), Math.abs(dx)) != 1);
        }
        // 预留格式信息区域
        for (int i = 0; i < 9; i++) { if (!fn[i][8]) fn[i][8] = true; if (!fn[8][i]) fn[8][i] = true; }
        for (int i = 0; i < 8; i++) { fn[8][size - 1 - i] = true; fn[size - 1 - i][8] = true; }
        fn[size - 8][8] = true;
        if (version >= 7) {
            for (int i = 0; i < 6; i++)
                for (int j = 0; j < 3; j++) {
                    fn[size - 11 + j][i] = true;
                    fn[i][size - 11 + j] = true;
                }
        }
    }

    private void drawFinder(int row, int col) {
        for (int dy = -4; dy <= 4; dy++)
            for (int dx = -4; dx <= 4; dx++) {
                int r = row + dy, c = col + dx;
                if (r < 0 || c < 0 || r >= size || c >= size) continue;
                int d = Math.max(Math.abs(dy), Math.abs(dx));
                setFn(r, c, d != 2 && d != 4);
            }
    }

    private void drawCodewords(byte[] data) {
        int i = 0;
        for (int right = size - 1; right >= 1; right -= 2) {
            if (right == 6) right = 5;
            for (int vert = 0; vert < size; vert++) {
                for (int j = 0; j < 2; j++) {
                    int x = right - j;
                    boolean upward = ((right + 1) & 2) == 0;
                    int y = upward ? size - 1 - vert : vert;
                    if (!fn[y][x] && i < data.length * 8) {
                        mod[y][x] = ((data[i >> 3] >>> (7 - (i & 7))) & 1) != 0;
                        i++;
                    }
                }
            }
        }
    }

    private boolean maskAt(int mask, int r, int c) {
        switch (mask) {
            case 0: return (r + c) % 2 == 0;
            case 1: return r % 2 == 0;
            case 2: return c % 3 == 0;
            case 3: return (r + c) % 3 == 0;
            case 4: return (r / 2 + c / 3) % 2 == 0;
            case 5: return (r * c) % 2 + (r * c) % 3 == 0;
            case 6: return ((r * c) % 2 + (r * c) % 3) % 2 == 0;
            case 7: return ((r + c) % 2 + (r * c) % 3) % 2 == 0;
        }
        return false;
    }

    private void applyMask(int mask) {
        for (int r = 0; r < size; r++)
            for (int c = 0; c < size; c++)
                if (!fn[r][c] && maskAt(mask, r, c)) mod[r][c] = !mod[r][c];
    }

    private int chooseMask() {
        int best = 0, bestScore = Integer.MAX_VALUE;
        for (int m = 0; m < 8; m++) {
            applyMask(m);
            drawFormatBits(m);
            int s = penalty();
            if (s < bestScore) { bestScore = s; best = m; }
            applyMask(m);
        }
        return best;
    }

    private void drawFormatBits(int mask) {
        int data = LEVEL_BITS[level] << 3 | mask;
        int rem = data;
        for (int i = 0; i < 10; i++) rem = (rem << 1) ^ ((rem >>> 9) * 0x537);
        int bits = (data << 10 | rem) ^ 0x5412;
        for (int i = 0; i <= 5; i++) setFn(i, 8, bit(bits, i));
        setFn(7, 8, bit(bits, 6));
        setFn(8, 8, bit(bits, 7));
        setFn(8, 7, bit(bits, 8));
        for (int i = 9; i < 15; i++) setFn(8, 14 - i, bit(bits, i));
        for (int i = 0; i < 8; i++) setFn(8, size - 1 - i, bit(bits, i));
        for (int i = 8; i < 15; i++) setFn(size - 15 + i, 8, bit(bits, i));
        setFn(size - 8, 8, true);
    }

    private void drawVersion() {
        int rem = version;
        for (int i = 0; i < 12; i++) rem = (rem << 1) ^ ((rem >>> 11) * 0x1F25);
        int bits = version << 12 | rem;
        for (int i = 0; i < 18; i++) {
            boolean b = bit(bits, i);
            int a = size - 11 + i % 3;
            int bb = i / 3;
            setFn(bb, a, b);
            setFn(a, bb, b);
        }
    }

    private static boolean bit(int v, int i) { return ((v >>> i) & 1) != 0; }

    private int penalty() {
        int score = 0;
        for (int r = 0; r < size; r++) {
            int run = 1;
            for (int c = 1; c < size; c++) {
                if (mod[r][c] == mod[r][c - 1]) { run++; if (run == 5) score += 3; else if (run > 5) score += 1; }
                else run = 1;
            }
            run = 1;
            for (int c = 1; c < size; c++) {
                if (mod[c][r] == mod[c - 1][r]) { run++; if (run == 5) score += 3; else if (run > 5) score += 1; }
                else run = 1;
            }
        }
        for (int r = 0; r < size - 1; r++)
            for (int c = 0; c < size - 1; c++) {
                boolean v = mod[r][c];
                if (v == mod[r][c + 1] && v == mod[r + 1][c] && v == mod[r + 1][c + 1]) score += 3;
            }
        int[] p1 = {1,0,1,1,1,0,1,0,0,0,0};
        int[] p2 = {0,0,0,0,1,0,1,1,1,0,1};
        for (int r = 0; r < size; r++)
            for (int c = 0; c <= size - 11; c++) {
                if (match(r, c, true, p1)) score += 40;
                if (match(r, c, true, p2)) score += 40;
            }
        for (int c = 0; c < size; c++)
            for (int r = 0; r <= size - 11; r++) {
                if (match(r, c, false, p1)) score += 40;
                if (match(r, c, false, p2)) score += 40;
            }
        int dark = 0;
        for (int r = 0; r < size; r++) for (int c = 0; c < size; c++) if (mod[r][c]) dark++;
        int total = size * size;
        int k = Math.abs(dark * 20 - total * 10) / total;
        score += k * 10;
        return score;
    }

    private boolean match(int r, int c, boolean row, int[] pat) {
        for (int i = 0; i < 11; i++) {
            boolean v = row ? mod[r][c + i] : mod[r + i][c];
            if (v != (pat[i] == 1)) return false;
        }
        return true;
    }

    private static byte[] utf8(String s) {
        try { return s.getBytes("UTF-8"); } catch (Exception e) { return s.getBytes(); }
    }


    public static boolean[][] buildAuto(String text, int level) { return build(text, level, -1); }
}
