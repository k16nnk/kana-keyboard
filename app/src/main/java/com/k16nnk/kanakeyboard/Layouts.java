package com.k16nnk.kanakeyboard;

import java.util.ArrayList;
import java.util.List;

/** キー配列。かな(フリック)・英字(QWERTY)・数字の3種類。 */
public final class Layouts {
    public static final class Layout {
        public final List<Key> keys = new ArrayList<>();
        public final float cols, rows;
        Layout(float cols, float rows) { this.cols = cols; this.rows = rows; }
    }

    private static String[] f(String center, String left, String up, String right, String down) {
        return new String[] {center, left, up, right, down};
    }

    private static String[] kana(String s) {
        return f(s.substring(0, 1), s.substring(1, 2), s.substring(2, 3), s.substring(3, 4), s.substring(4, 5));
    }

    private static String[] list(String s) {
        String[] r = new String[s.length()];
        for (int i = 0; i < r.length; i++) r[i] = s.substring(i, i + 1);
        return r;
    }

    private static void ch(Layout l, float x, float y, String label, String[] flick, String[] toggle) {
        l.keys.add(new Key(x, y, 1, 1, Key.CHAR, label, flick, toggle, false));
    }

    private static void sp(Layout l, float x, float y, float w, float h, int action, String label) {
        l.keys.add(new Key(x, y, w, h, action, label, null, null, true));
    }

    private static void rightColumn(Layout l) {
        sp(l, 4, 0, 1, 1, Key.DEL, "⌫");
        sp(l, 4, 1, 1, 1, Key.SPACE, "空白");
        sp(l, 4, 2, 1, 2, Key.ENTER, "改行");
    }

    public static Layout kana() {
        Layout l = new Layout(5, 4);
        sp(l, 0, 0, 1, 1, Key.LEFT, "◀");
        sp(l, 0, 1, 1, 1, Key.RIGHT, "▶");
        sp(l, 0, 2, 1, 1, Key.MODE_EN, "ABC");
        sp(l, 0, 3, 1, 1, Key.MODE_NUM, "123");
        String[][] rows = {
                {"あいうえお", "かきくけこ", "さしすせそ"},
                {"たちつてと", "なにぬねの", "はひふへほ"},
                {"まみむめも", null, "らりるれろ"},
        };
        for (int r = 0; r < 3; r++) {
            for (int c = 0; c < 3; c++) {
                String s = rows[r][c];
                if (s == null) continue;
                String[] fl = kana(s);
                ch(l, 1 + c, r, fl[0], fl, fl);
            }
        }
        ch(l, 2, 2, "や", f("や", "「", "ゆ", "」", "よ"), list("やゆよ"));
        l.keys.add(new Key(1, 3, 1, 1, Key.DAKUTEN, "゛゜小", null, null, false));
        ch(l, 2, 3, "わ", f("わ", "を", "ん", "ー", null), list("わをんー"));
        ch(l, 3, 3, "、。?!", f("、", "。", "？", "！", "…"), list("、。？！…"));
        rightColumn(l);
        return l;
    }

    public static Layout number() {
        Layout l = new Layout(5, 4);
        sp(l, 0, 0, 1, 1, Key.LEFT, "◀");
        sp(l, 0, 1, 1, 1, Key.RIGHT, "▶");
        sp(l, 0, 2, 1, 1, Key.MODE_KANA, "かな");
        sp(l, 0, 3, 1, 1, Key.MODE_EN, "ABC");
        String[][] keys = {
                {"1", "@", "#", "%", "☆"}, {"2", "¥", "$", "€", "♪"}, {"3", "&", "*", "^", "→"},
                {"4", "○", "×", "÷", "←"}, {"5", "+", "-", "=", "~"}, {"6", "(", ")", "_", "|"},
                {"7", "「", "」", ":", ";"}, {"8", "〒", "々", "〆", "\\"}, {"9", "<", ">", "\"", "'"},
        };
        for (int i = 0; i < 9; i++) {
            String[] k = keys[i];
            ch(l, 1 + i % 3, i / 3, k[0], f(k[0], k[1], k[2], k[3], k[4]), null);
        }
        ch(l, 1, 3, "()[]", f("(", ")", "[", "]", null), null);
        ch(l, 2, 3, "0", f("0", "~", "…", "・", null), null);
        ch(l, 3, 3, ".,-/", f(".", ",", "-", "/", null), null);
        rightColumn(l);
        return l;
    }

    /** QWERTY。japanese=true ならローマ字入力用(ー・、。が付く)。 */
    public static Layout qwerty(boolean shift, boolean japanese) {
        Layout l = new Layout(10, 4);
        String[] rows = {"qwertyuiop", "asdfghjkl", "zxcvbnm"};
        String nums = "1234567890";
        for (int i = 0; i < 10; i++) {
            String c = rows[0].substring(i, i + 1);
            String s = shift ? c.toUpperCase() : c;
            ch(l, i, 0, s, f(s, null, nums.substring(i, i + 1), null, null), null);
        }
        float x1 = japanese ? 0 : 0.5f;
        for (int i = 0; i < 9; i++) {
            String c = rows[1].substring(i, i + 1);
            String s = shift ? c.toUpperCase() : c;
            ch(l, x1 + i, 1, s, f(s, null, null, null, null), null);
        }
        if (japanese) ch(l, 9, 1, "ー", f("-", null, "~", null, null), null);
        sp(l, 0, 2, 1.5f, 1, Key.SHIFT, "⇧");
        for (int i = 0; i < 7; i++) {
            String c = rows[2].substring(i, i + 1);
            String s = shift ? c.toUpperCase() : c;
            ch(l, 1.5f + i, 2, s, f(s, null, null, null, null), null);
        }
        sp(l, 8.5f, 2, 1.5f, 1, Key.DEL, "⌫");
        if (japanese) {
            sp(l, 0, 3, 1.5f, 1, Key.MODE_EN, "ABC");
            sp(l, 1.5f, 3, 1, 1, Key.MODE_NUM, "123");
            ch(l, 2.5f, 3, "、", f("、", null, "？", null, null), null);
            sp(l, 3.5f, 3, 3, 1, Key.SPACE, "空白");
            ch(l, 6.5f, 3, "。", f("。", null, "！", null, null), null);
        } else {
            sp(l, 0, 3, 1.5f, 1, Key.MODE_KANA, "かな");
            sp(l, 1.5f, 3, 1, 1, Key.MODE_NUM, "123");
            ch(l, 2.5f, 3, ",", f(",", null, "'", null, null), null);
            sp(l, 3.5f, 3, 3, 1, Key.SPACE, "space");
            ch(l, 6.5f, 3, ".", f(".", null, "?", "!", null), null);
        }
        sp(l, 7.5f, 3, 2.5f, 1, Key.ENTER, "改行");
        return l;
    }
}
