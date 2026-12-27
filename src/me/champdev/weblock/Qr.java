package me.champdev.weblock;

import android.graphics.Bitmap;
import android.graphics.Color;

import java.nio.charset.StandardCharsets;

/** A QR code (byte mode, error correction L) for a link a phone opens: a TV has no keyboard to type a sign-in address with. */
final class Qr {
    // Per version 1..40 at level L: the blocks the data is split into, and the error correction codewords in each
    private static final int[] NUM_BLOCKS = {0, 1, 1, 1, 1, 1, 2, 2, 2, 2, 4, 4, 4, 4, 4, 6, 6, 6, 6, 7, 8, 8, 9, 9, 10, 12, 12, 12, 13, 14, 15, 16, 17, 18, 19, 19, 20, 21, 22, 24, 25};
    private static final int[] ECC_PER_BLOCK = {0, 7, 10, 15, 20, 26, 18, 20, 24, 30, 18, 20, 24, 26, 30, 22, 24, 28, 30, 28, 28, 28, 28, 30, 30, 26, 28, 30, 30, 30, 30, 30, 30, 30, 30, 30, 30, 30, 30, 30, 30};

    private final int size;
    private final boolean[][] dark, fixed;

    /** The modules of a code for `text`, true = dark. Null when the text is too long for the biggest code. */
    static boolean[][] encode(String text) {
        byte[] data = text.getBytes(StandardCharsets.UTF_8);
        int ver = 1;
        for (; ; ver++) {
            if (ver > 40) return null;
            int cap = dataCodewords(ver) * 8, need = 4 + (ver < 10 ? 8 : 16) + data.length * 8;
            if (need <= cap) break;
        }
        BitBuffer bb = new BitBuffer();
        bb.put(0x4, 4);
        bb.put(data.length, ver < 10 ? 8 : 16);
        for (byte b : data) bb.put(b & 0xFF, 8);
        int cap = dataCodewords(ver) * 8;
        bb.put(0, Math.min(4, cap - bb.len));
        bb.put(0, (8 - bb.len % 8) % 8);
        for (int pad = 0xEC; bb.len < cap; pad ^= 0xEC ^ 0x11) bb.put(pad, 8);
        byte[] words = new byte[bb.len / 8];
        for (int i = 0; i < bb.len; i++) words[i >>> 3] |= bb.bits.get(i) ? 1 << (7 - (i & 7)) : 0;
        Qr q = new Qr(ver);
        q.draw(addEccAndInterleave(words, ver));
        return q.dark;
    }

    /** The code as a picture: dark on light, with the quiet border scanners need, `px` pixels square. */
    static Bitmap bitmap(String text, int px) {
        boolean[][] m = encode(text);
        if (m == null) return null;
        int n = m.length + 8, cell = Math.max(1, px / n);
        Bitmap b = Bitmap.createBitmap(n * cell, n * cell, Bitmap.Config.ARGB_8888);
        int[] row = new int[n * cell];
        for (int y = 0; y < n; y++) {
            for (int x = 0; x < n; x++) {
                boolean on = x >= 4 && y >= 4 && x < n - 4 && y < n - 4 && m[y - 4][x - 4];
                for (int k = 0; k < cell; k++) row[x * cell + k] = on ? Color.BLACK : Color.WHITE;
            }
            for (int k = 0; k < cell; k++) b.setPixels(row, 0, n * cell, 0, y * cell + k, n * cell, 1);
        }
        return b;
    }

    private static final class BitBuffer {
        final java.util.BitSet bits = new java.util.BitSet();
        int len;
        void put(int value, int n) { for (int i = n - 1; i >= 0; i--) bits.set(len++, ((value >>> i) & 1) != 0); }
    }

    private static int rawModules(int ver) {
        int r = (16 * ver + 128) * ver + 64;
        if (ver >= 2) { int a = ver / 7 + 2; r -= (25 * a - 10) * a - 55; if (ver >= 7) r -= 36; }
        return r;
    }

    private static int dataCodewords(int ver) { return rawModules(ver) / 8 - ECC_PER_BLOCK[ver] * NUM_BLOCKS[ver]; }

    private static byte[] addEccAndInterleave(byte[] data, int ver) {
        int blocks = NUM_BLOCKS[ver], ecc = ECC_PER_BLOCK[ver], raw = rawModules(ver) / 8;
        int shortBlocks = blocks - raw % blocks, shortLen = raw / blocks;
        byte[][] all = new byte[blocks][];
        byte[] gen = generator(ecc);
        for (int i = 0, k = 0; i < blocks; i++) {
            byte[] d = java.util.Arrays.copyOfRange(data, k, k + shortLen - ecc + (i < shortBlocks ? 0 : 1));
            k += d.length;
            byte[] e = remainder(d, gen);
            if (i < shortBlocks) d = java.util.Arrays.copyOf(d, d.length + 1);   // a short block has a gap where the longer ones' last data byte is
            byte[] full = java.util.Arrays.copyOf(d, shortLen + 1);
            System.arraycopy(e, 0, full, full.length - ecc, ecc);
            all[i] = full;
        }
        byte[] out = new byte[raw];
        int n = 0;
        for (int i = 0; i < shortLen + 1; i++)
            for (int j = 0; j < blocks; j++)
                if (i != shortLen - ecc || j >= shortBlocks) out[n++] = all[j][i];
        return out;
    }

    // ---- Reed-Solomon over GF(256), polynomial 0x11D ----

    private static int mul(int x, int y) {
        int z = 0;
        for (int i = 7; i >= 0; i--) { z = (z << 1) ^ ((z >>> 7) * 0x11D); z ^= ((y >>> i) & 1) * x; }
        return z;
    }

    private static byte[] generator(int degree) {
        byte[] r = new byte[degree];
        r[degree - 1] = 1;
        int root = 1;
        for (int i = 0; i < degree; i++) {
            for (int j = 0; j < degree; j++) {
                r[j] = (byte) mul(r[j] & 0xFF, root);
                if (j + 1 < degree) r[j] ^= r[j + 1];
            }
            root = mul(root, 2);
        }
        return r;
    }

    private static byte[] remainder(byte[] data, byte[] gen) {
        byte[] r = new byte[gen.length];
        for (byte b : data) {
            int f = (b ^ r[0]) & 0xFF;
            System.arraycopy(r, 1, r, 0, r.length - 1);
            r[r.length - 1] = 0;
            for (int i = 0; i < r.length; i++) r[i] ^= mul(gen[i] & 0xFF, f);
        }
        return r;
    }

    // ---- drawing ----

    private final int version;

    private Qr(int ver) {
        version = ver;
        size = ver * 4 + 17;
        dark = new boolean[size][size];
        fixed = new boolean[size][size];
    }

    private void set(int x, int y, boolean on) {
        if (x < 0 || y < 0 || x >= size || y >= size) return;
        dark[y][x] = on;
        fixed[y][x] = true;
    }

    private static boolean bit(int v, int i) { return ((v >>> i) & 1) != 0; }

    private void draw(byte[] codewords) {
        for (int i = 0; i < size; i++) { set(6, i, i % 2 == 0); set(i, 6, i % 2 == 0); }
        finder(3, 3);
        finder(size - 4, 3);
        finder(3, size - 4);
        int[] pos = alignment();
        for (int i = 0; i < pos.length; i++)
            for (int j = 0; j < pos.length; j++)
                if (!(i == 0 && j == 0 || i == 0 && j == pos.length - 1 || i == pos.length - 1 && j == 0))
                    for (int dy = -2; dy <= 2; dy++) for (int dx = -2; dx <= 2; dx++) set(pos[i] + dx, pos[j] + dy, Math.max(Math.abs(dx), Math.abs(dy)) != 1);
        format(0);   // reserves the places
        if (version >= 7) {
            int rem = version;
            for (int i = 0; i < 12; i++) rem = (rem << 1) ^ ((rem >>> 11) * 0x1F25);
            int bits = version << 12 | rem;
            for (int i = 0; i < 18; i++) { int a = size - 11 + i % 3, b = i / 3; set(a, b, bit(bits, i)); set(b, a, bit(bits, i)); }
        }
        // the data, in pairs of columns from the right, up and down in turn
        int i = 0;
        for (int right = size - 1; right >= 1; right -= 2) {
            if (right == 6) right = 5;
            for (int v = 0; v < size; v++)
                for (int j = 0; j < 2; j++) {
                    int x = right - j, y = ((right + 1) & 2) == 0 ? size - 1 - v : v;
                    if (!fixed[y][x] && i < codewords.length * 8) { dark[y][x] = bit(codewords[i >>> 3], 7 - (i & 7)); i++; }
                }
        }
        int best = 0, bestScore = Integer.MAX_VALUE;
        for (int m = 0; m < 8; m++) {
            mask(m);
            format(m);
            int s = penalty();
            if (s < bestScore) { bestScore = s; best = m; }
            mask(m);   // xor again: undone
        }
        mask(best);
        format(best);
    }

    private void finder(int cx, int cy) {
        for (int dy = -4; dy <= 4; dy++) for (int dx = -4; dx <= 4; dx++) { int d = Math.max(Math.abs(dx), Math.abs(dy)); set(cx + dx, cy + dy, d != 2 && d != 4); }
    }

    private int[] alignment() {
        if (version == 1) return new int[0];
        int n = version / 7 + 2, step = version == 32 ? 26 : (version * 4 + n * 2 + 1) / (n * 2 - 2) * 2;
        int[] r = new int[n];
        r[0] = 6;
        for (int i = n - 1, p = size - 7; i >= 1; i--, p -= step) r[i] = p;
        return r;
    }

    private void format(int mask) {
        int data = 1 << 3 | mask;   // level L is 01
        int rem = data;
        for (int i = 0; i < 10; i++) rem = (rem << 1) ^ ((rem >>> 9) * 0x537);
        int bits = (data << 10 | rem) ^ 0x5412;
        for (int i = 0; i <= 5; i++) set(8, i, bit(bits, i));
        set(8, 7, bit(bits, 6));
        set(8, 8, bit(bits, 7));
        set(7, 8, bit(bits, 8));
        for (int i = 9; i < 15; i++) set(14 - i, 8, bit(bits, i));
        for (int i = 0; i < 8; i++) set(size - 1 - i, 8, bit(bits, i));
        for (int i = 8; i < 15; i++) set(8, size - 15 + i, bit(bits, i));
        set(8, size - 8, true);
    }

    private void mask(int m) {
        for (int y = 0; y < size; y++)
            for (int x = 0; x < size; x++) {
                boolean flip;
                switch (m) {
                    case 0: flip = (x + y) % 2 == 0; break;
                    case 1: flip = y % 2 == 0; break;
                    case 2: flip = x % 3 == 0; break;
                    case 3: flip = (x + y) % 3 == 0; break;
                    case 4: flip = (x / 3 + y / 2) % 2 == 0; break;
                    case 5: flip = x * y % 2 + x * y % 3 == 0; break;
                    case 6: flip = (x * y % 2 + x * y % 3) % 2 == 0; break;
                    default: flip = ((x + y) % 2 + x * y % 3) % 2 == 0; break;
                }
                if (flip && !fixed[y][x]) dark[y][x] ^= true;
            }
    }

    /** How hard a mask would be to read: long runs, 2x2 blocks and an uneven balance count against it. */
    private int penalty() {
        int score = 0, on = 0;
        for (int pass = 0; pass < 2; pass++)
            for (int a = 0; a < size; a++) {
                int run = 0;
                boolean last = false;
                for (int b = 0; b < size; b++) {
                    boolean c = pass == 0 ? dark[a][b] : dark[b][a];
                    if (b > 0 && c == last) { run++; if (run == 5) score += 3; else if (run > 5) score++; } else run = 1;
                    last = c;
                }
            }
        for (int y = 0; y < size; y++)
            for (int x = 0; x < size; x++) {
                if (dark[y][x]) on++;
                if (x + 1 < size && y + 1 < size && dark[y][x] == dark[y][x + 1] && dark[y][x] == dark[y + 1][x] && dark[y][x] == dark[y + 1][x + 1]) score += 3;
            }
        int total = size * size;
        score += (Math.abs(on * 20 - total * 10) + total - 1) / total * 10 - 10;
        return score;
    }
}
