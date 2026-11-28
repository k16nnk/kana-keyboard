package com.k16nnk.kanakeyboard.engine;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/** tools/build_dict.py が作った dict.bin を読む。読みは UTF-16 順に並んでいる。 */
public final class KanaDict {
    private final ByteBuffer b;
    final int readingCount;
    final int entryCount;
    private final int readOffBase, entStartBase, readCharsBase, entBase, surfBase;

    public KanaDict(ByteBuffer buf) {
        b = buf.duplicate().order(ByteOrder.LITTLE_ENDIAN);
        if (b.get(0) != 'K' || b.get(1) != 'K' || b.get(2) != 'D' || b.get(3) != '1') {
            throw new IllegalArgumentException("dict.bin ではありません");
        }
        readingCount = b.getInt(4);
        entryCount = b.getInt(8);
        int readCharsLen = b.getInt(12);
        readOffBase = 20;
        entStartBase = readOffBase + 4 * (readingCount + 1);
        readCharsBase = entStartBase + 4 * (readingCount + 1);
        entBase = readCharsBase + 2 * readCharsLen;
        surfBase = entBase + 12 * entryCount;
    }

    private int readStart(int i) { return b.getInt(readOffBase + 4 * i); }

    public int readingLength(int i) { return readStart(i + 1) - readStart(i); }

    public String reading(int i) {
        int s = readStart(i), e = readStart(i + 1);
        char[] c = new char[e - s];
        for (int k = 0; k < c.length; k++) c[k] = b.getChar(readCharsBase + 2 * (s + k));
        return new String(c);
    }

    /** reading(i) と key[from, from+len) を比べる。 */
    private int compare(int i, CharSequence key, int from, int len) {
        int s = readStart(i), rl = readStart(i + 1) - s;
        int n = Math.min(rl, len);
        for (int k = 0; k < n; k++) {
            char a = b.getChar(readCharsBase + 2 * (s + k));
            char c = key.charAt(from + k);
            if (a != c) return a - c;
        }
        return rl - len;
    }

    /** key 以上になる最初の読み番号。lo から探す。 */
    public int lowerBound(CharSequence key, int from, int len, int lo) {
        int hi = readingCount;
        while (lo < hi) {
            int mid = (lo + hi) >>> 1;
            if (compare(mid, key, from, len) < 0) lo = mid + 1; else hi = mid;
        }
        return lo;
    }

    /** reading(i) が key[from, from+len) で始まるか。 */
    public boolean startsWith(int i, CharSequence key, int from, int len) {
        if (i >= readingCount) return false;
        int s = readStart(i);
        if (readStart(i + 1) - s < len) return false;
        for (int k = 0; k < len; k++) {
            if (b.getChar(readCharsBase + 2 * (s + k)) != key.charAt(from + k)) return false;
        }
        return true;
    }

    public int entryBegin(int reading) { return b.getInt(entStartBase + 4 * reading); }
    public int entryEnd(int reading) { return b.getInt(entStartBase + 4 * (reading + 1)); }

    public int lid(int e) { return b.getShort(entBase + 12 * e); }
    public int rid(int e) { return b.getShort(entBase + 12 * e + 2); }
    public int cost(int e) { return b.getShort(entBase + 12 * e + 4); }

    public String surface(int e) {
        int len = b.getShort(entBase + 12 * e + 6);
        int off = b.getInt(entBase + 12 * e + 8);
        char[] c = new char[len];
        for (int k = 0; k < len; k++) c[k] = b.getChar(surfBase + 2 * (off + k));
        return new String(c);
    }
}
