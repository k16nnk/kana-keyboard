package com.k16nnk.kanakeyboard;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.os.Handler;
import android.os.Looper;
import android.util.SparseArray;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;

/** キーを描いて、タップとフリックを読み取る。 */
public final class KeyboardView extends View {
    public interface Listener {
        /** dir: 0中央 1左 2上 3右 4下 */
        void onKey(Key key, int dir);
        void onLongPress(Key key);
    }

    private static final class Touch {
        Key key;
        float x0, y0, x, y;
        boolean consumed;
        Runnable longRun;
    }

    private Layouts.Layout layout;
    private Listener listener;
    private final SparseArray<Touch> touches = new SparseArray<>();
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Paint keyPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private final float dp;
    private boolean haptic = true;
    private boolean shiftOn;

    private static final int BG = 0xFF1C1D21, KEY = 0xFF3B3D43, SPECIAL = 0xFF2A2C31,
            PRESSED = 0xFF5A5D66, TEXT = 0xFFF2F2F2, SUB = 0xFF9EA2AB, ACCENT = 0xFF4C8DFF;

    public KeyboardView(Context c) {
        super(c);
        dp = c.getResources().getDisplayMetrics().density;
        textPaint.setTextAlign(Paint.Align.CENTER);
        setBackgroundColor(BG);
    }

    public void setListener(Listener l) { listener = l; }
    public void setHaptic(boolean h) { haptic = h; }
    public void setShift(boolean s) { shiftOn = s; invalidate(); }

    public void setLayout(Layouts.Layout l) {
        cancelAll();
        layout = l;
        requestLayout();
        invalidate();
    }

    /** 空白キーと改行キーの文字を変える。 */
    public void setLabels(String space, String enter) {
        if (layout == null) return;
        for (Key k : layout.keys) {
            if (k.action == Key.SPACE && layout.cols == 5) k.label = space;
            if (k.action == Key.ENTER) k.label = enter;
        }
        invalidate();
    }

    @Override
    protected void onMeasure(int wSpec, int hSpec) {
        int w = MeasureSpec.getSize(wSpec);
        int rows = layout == null ? 4 : (int) layout.rows;
        setMeasuredDimension(w, (int) (rows * 54 * dp));
    }

    private float unitW() { return getWidth() / layout.cols; }
    private float unitH() { return getHeight() / layout.rows; }

    private void keyRect(Key k, RectF r) {
        float uw = unitW(), uh = unitH(), g = 3 * dp;
        r.set(k.x * uw + g, k.y * uh + g, (k.x + k.w) * uw - g, (k.y + k.h) * uh - g);
    }

    private Key find(float x, float y) {
        if (layout == null) return null;
        float ux = x / unitW(), uy = y / unitH();
        for (Key k : layout.keys) {
            if (ux >= k.x && ux < k.x + k.w && uy >= k.y && uy < k.y + k.h) return k;
        }
        return null;
    }

    private int dirOf(Touch t) {
        float dx = t.x - t.x0, dy = t.y - t.y0;
        if (Math.hypot(dx, dy) < 20 * dp) return 0;
        if (Math.abs(dx) > Math.abs(dy)) return dx < 0 ? 1 : 3;
        return dy < 0 ? 2 : 4;
    }

    private boolean isPressed(Key k) {
        for (int i = 0; i < touches.size(); i++) if (touches.valueAt(i).key == k) return true;
        return false;
    }

    @Override
    protected void onDraw(Canvas c) {
        if (layout == null) return;
        for (Key k : layout.keys) {
            keyRect(k, rect);
            boolean on = isPressed(k) || (k.action == Key.SHIFT && shiftOn);
            keyPaint.setColor(on ? PRESSED : (k.special ? SPECIAL : KEY));
            c.drawRoundRect(rect, 7 * dp, 7 * dp, keyPaint);
            String label = k.label;
            float size = label.length() >= 4 ? 15 : (label.length() >= 3 ? 16 : 22);
            if (k.special) size = Math.min(size, 17);
            textPaint.setTextSize(size * dp);
            textPaint.setColor(k.action == Key.SHIFT && shiftOn ? ACCENT : TEXT);
            c.drawText(label, rect.centerX(), rect.centerY() - (textPaint.ascent() + textPaint.descent()) / 2, textPaint);
        }
        // フリック中は十字のガイドを出す
        for (int i = 0; i < touches.size(); i++) {
            Touch t = touches.valueAt(i);
            if (t.key == null || t.consumed || !t.key.hasFlick() || layout.cols != 5) continue;
            drawGuide(c, t);
        }
    }

    private void drawGuide(Canvas c, Touch t) {
        keyRect(t.key, rect);
        float w = rect.width(), h = rect.height();
        float[][] off = {{0, 0}, {-1, 0}, {0, -1}, {1, 0}, {0, 1}};
        int cur = dirOf(t);
        for (int d = 0; d < 5; d++) {
            String s = t.key.flick[d];
            // 中央のマスには「今離すと入る文字」を出す(上端のキーでも見えるように)
            if (d == 0 && t.key.flick[cur] != null) s = t.key.flick[cur];
            if (s == null) continue;
            RectF r = new RectF(rect.left + off[d][0] * w, rect.top + off[d][1] * h,
                    rect.right + off[d][0] * w, rect.bottom + off[d][1] * h);
            keyPaint.setColor(d == cur ? ACCENT : 0xF0505359);
            c.drawRoundRect(r, 7 * dp, 7 * dp, keyPaint);
            textPaint.setTextSize(24 * dp);
            textPaint.setColor(TEXT);
            c.drawText(s, r.centerX(), r.centerY() - (textPaint.ascent() + textPaint.descent()) / 2, textPaint);
        }
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        int idx = e.getActionIndex();
        int id = e.getPointerId(idx);
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
            case MotionEvent.ACTION_POINTER_DOWN: {
                Touch t = new Touch();
                t.x0 = t.x = e.getX(idx);
                t.y0 = t.y = e.getY(idx);
                t.key = find(t.x, t.y);
                touches.put(id, t);
                if (t.key != null) {
                    if (haptic) performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                    startLong(t);
                }
                invalidate();
                return true;
            }
            case MotionEvent.ACTION_MOVE:
                for (int i = 0; i < e.getPointerCount(); i++) {
                    Touch t = touches.get(e.getPointerId(i));
                    if (t == null) continue;
                    t.x = e.getX(i);
                    t.y = e.getY(i);
                    if (t.key != null && t.key.action != Key.DEL && dirOf(t) != 0 && t.longRun != null) {
                        handler.removeCallbacks(t.longRun);
                        t.longRun = null;
                    }
                }
                invalidate();
                return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_POINTER_UP: {
                Touch t = touches.get(id);
                touches.remove(id);
                if (t != null) {
                    t.x = e.getX(idx);
                    t.y = e.getY(idx);
                    if (t.longRun != null) handler.removeCallbacks(t.longRun);
                    if (t.key != null && !t.consumed && listener != null) {
                        int dir = t.key.hasFlick() ? dirOf(t) : 0;
                        listener.onKey(t.key, dir);
                    }
                }
                invalidate();
                return true;
            }
            case MotionEvent.ACTION_CANCEL:
                cancelAll();
                invalidate();
                return true;
        }
        return false;
    }

    private void cancelAll() {
        for (int i = 0; i < touches.size(); i++) {
            Touch t = touches.valueAt(i);
            if (t.longRun != null) handler.removeCallbacks(t.longRun);
        }
        touches.clear();
    }

    private void startLong(final Touch t) {
        final Key k = t.key;
        if (k.action == Key.DEL) {
            // 押しっぱなしで連続削除
            t.longRun = new Runnable() {
                @Override public void run() {
                    if (listener != null) listener.onKey(k, 0);
                    t.consumed = true;
                    handler.postDelayed(this, 50);
                }
            };
            handler.postDelayed(t.longRun, 400);
        } else if (k.action == Key.MODE_EN || k.action == Key.MODE_NUM || k.action == Key.MODE_KANA
                || k.action == Key.SPACE) {
            t.longRun = () -> {
                t.consumed = true;
                if (listener != null) listener.onLongPress(k);
                invalidate();
            };
            handler.postDelayed(t.longRun, 450);
        }
    }
}
