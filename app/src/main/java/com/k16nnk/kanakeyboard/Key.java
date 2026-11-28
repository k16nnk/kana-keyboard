package com.k16nnk.kanakeyboard;

/** キー1つ。位置はマス目単位。flick は 中央/左/上/右/下 の順。 */
public final class Key {
    public static final int CHAR = 0, DEL = 1, SPACE = 2, ENTER = 3, LEFT = 4, RIGHT = 5,
            MODE_KANA = 6, MODE_EN = 7, MODE_NUM = 8, SHIFT = 9, DAKUTEN = 10;

    public final float x, y, w, h;
    public final int action;
    public String label;
    public final String[] flick;
    /** トグル入力(同じキーを続けて押す)で回す順番 */
    public final String[] toggle;
    public final boolean special;

    public Key(float x, float y, float w, float h, int action, String label, String[] flick, String[] toggle, boolean special) {
        this.x = x; this.y = y; this.w = w; this.h = h;
        this.action = action;
        this.label = label;
        this.flick = flick;
        this.toggle = toggle;
        this.special = special;
    }

    public boolean hasFlick() {
        if (flick == null) return false;
        for (int i = 1; i < 5; i++) if (flick[i] != null) return true;
        return false;
    }
}
