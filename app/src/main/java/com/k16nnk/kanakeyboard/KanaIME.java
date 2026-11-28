package com.k16nnk.kanakeyboard;

import android.content.Context;
import android.inputmethodservice.InputMethodService;
import android.os.SystemClock;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;
import android.view.inputmethod.InputMethodManager;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import com.k16nnk.kanakeyboard.engine.Converter;
import com.k16nnk.kanakeyboard.engine.Romaji;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public final class KanaIME extends InputMethodService implements KeyboardView.Listener {
    private static final int MODE_KANA = 0, MODE_EN = 1, MODE_NUM = 2;

    private Engine engine;
    private KeyboardView keyboard;
    private LinearLayout candBar;
    private HorizontalScrollView candScroll;
    private final List<TextView> candViews = new ArrayList<>();

    private int mode = MODE_KANA;
    private boolean shift;
    private final StringBuilder composing = new StringBuilder();
    /** 候補を作ったときの読み(ローマ字の打ちかけ n を ん にしたもの) */
    private String convText = "";
    private boolean romaji;
    private List<Converter.Candidate> candidates = new ArrayList<>();
    private int selected = -1;

    // 文脈: 直前に確定した単語
    private int prevRid = 0;
    private String prevSurface = null;

    // トグル入力用
    private Key lastKey;
    private long lastKeyTime;

    private boolean noLearn;
    private int commitsSinceSave;
    private float dp;

    private static final Map<Character, String> DAKUTEN = new HashMap<>();
    static {
        String[] groups = {"かが", "きぎ", "くぐ", "けげ", "こご", "さざ", "しじ", "すず", "せぜ", "そぞ",
                "ただ", "ちぢ", "つっづ", "てで", "とど", "はばぱ", "ひびぴ", "ふぶぷ", "へべぺ", "ほぼぽ",
                "あぁ", "いぃ", "うぅゔ", "えぇ", "おぉ", "やゃ", "ゆゅ", "よょ", "わゎ"};
        for (String g : groups) {
            for (int i = 0; i < g.length(); i++) {
                DAKUTEN.put(g.charAt(i), String.valueOf(g.charAt((i + 1) % g.length())));
            }
        }
    }

    @Override
    public void onCreate() {
        super.onCreate();
        dp = getResources().getDisplayMetrics().density;
        try {
            engine = Engine.get(this);
        } catch (Exception e) {
            engine = null;
            Toast.makeText(this, "辞書を読み込めませんでした", Toast.LENGTH_LONG).show();
        }
    }

    @Override
    public View onCreateInputView() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(0xFF1C1D21);

        candScroll = new HorizontalScrollView(this);
        candScroll.setHorizontalScrollBarEnabled(false);
        candBar = new LinearLayout(this);
        candBar.setOrientation(LinearLayout.HORIZONTAL);
        candScroll.addView(candBar);
        root.addView(candScroll, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, (int) (44 * dp)));

        keyboard = new KeyboardView(this);
        keyboard.setListener(this);
        root.addView(keyboard, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        applyLayout();
        return root;
    }

    @Override
    public void onStartInputView(EditorInfo info, boolean restarting) {
        super.onStartInputView(info, restarting);
        resetComposing();
        prevRid = 0;
        prevSurface = null;
        int cls = info.inputType & InputType.TYPE_MASK_CLASS;
        int var = info.inputType & InputType.TYPE_MASK_VARIATION;
        boolean password = cls == InputType.TYPE_CLASS_TEXT && (var == InputType.TYPE_TEXT_VARIATION_PASSWORD
                || var == InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD || var == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD);
        noLearn = password || (info.imeOptions & EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING) != 0;
        if (cls == InputType.TYPE_CLASS_NUMBER || cls == InputType.TYPE_CLASS_PHONE || cls == InputType.TYPE_CLASS_DATETIME) {
            mode = MODE_NUM;
        } else if (password || (cls == InputType.TYPE_CLASS_TEXT && (var == InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS
                || var == InputType.TYPE_TEXT_VARIATION_URI || var == InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS))) {
            mode = MODE_EN;
        } else if (!restarting) {
            mode = MODE_KANA;
        }
        shift = false;
        if (engine != null) engine.applySettings(this);
        romaji = "romaji".equals(Engine.prefs(this).getString("kana_layout", "flick"));
        if (keyboard != null) {
            keyboard.setHaptic(Engine.prefs(this).getBoolean("haptic", true));
            applyLayout();
        }
    }

    @Override
    public void onFinishInputView(boolean finishing) {
        super.onFinishInputView(finishing);
        if (composing.length() > 0) commitRaw();
        if (engine != null) engine.save();
    }

    @Override
    public void onDestroy() {
        if (engine != null) engine.save();
        super.onDestroy();
    }

    // ───────── 画面 ─────────

    private void applyLayout() {
        if (keyboard == null) return;
        switch (mode) {
            case MODE_EN: keyboard.setLayout(Layouts.qwerty(shift, false)); break;
            case MODE_NUM: keyboard.setLayout(Layouts.number()); break;
            default: keyboard.setLayout(romaji ? Layouts.qwerty(shift, true) : Layouts.kana());
        }
        keyboard.setShift(shift);
        updateLabels();
    }

    private String enterLabel() {
        if (composing.length() > 0) return "確定";
        EditorInfo info = getCurrentInputEditorInfo();
        if (info == null || (info.imeOptions & EditorInfo.IME_FLAG_NO_ENTER_ACTION) != 0) return "改行";
        switch (info.imeOptions & EditorInfo.IME_MASK_ACTION) {
            case EditorInfo.IME_ACTION_SEARCH: return "検索";
            case EditorInfo.IME_ACTION_SEND: return "送信";
            case EditorInfo.IME_ACTION_GO: return "移動";
            case EditorInfo.IME_ACTION_NEXT: return "次へ";
            case EditorInfo.IME_ACTION_DONE: return "完了";
            default: return "改行";
        }
    }

    private void updateLabels() {
        if (keyboard != null) keyboard.setLabels(composing.length() > 0 ? "変換" : "空白", enterLabel());
    }

    private void showCandidates() {
        if (candBar == null) return;
        candBar.removeAllViews();
        candViews.clear();
        for (int i = 0; i < candidates.size(); i++) {
            final int index = i;
            final Converter.Candidate c = candidates.get(i);
            TextView tv = new TextView(this);
            tv.setText(c.consumed < convText.length() ? c.surface + "…" : c.surface);
            tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 19);
            tv.setTextColor(c.fuzzy ? 0xFFFFD27A : 0xFFF2F2F2); // 打ち間違いを直した候補は黄色
            tv.setGravity(Gravity.CENTER);
            tv.setPadding((int) (12 * dp), 0, (int) (12 * dp), 0);
            tv.setOnClickListener(v -> commitCandidate(index));
            tv.setOnLongClickListener(v -> {
                demote(c);
                return true;
            });
            candBar.addView(tv, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.MATCH_PARENT));
            candViews.add(tv);
        }
        highlight();
        candScroll.scrollTo(0, 0);
    }

    private void highlight() {
        for (int i = 0; i < candViews.size(); i++) {
            candViews.get(i).setBackgroundColor(i == selected ? 0xFF4C8DFF : 0x00000000);
        }
        if (selected >= 0 && selected < candViews.size()) {
            final View v = candViews.get(selected);
            candScroll.post(() -> candScroll.smoothScrollTo(Math.max(0, v.getLeft() - (int) (40 * dp)), 0));
        }
    }

    // ───────── 変換 ─────────

    private void refresh() {
        selected = -1;
        convText = finished(composing.toString());
        if (composing.length() == 0 || engine == null || mode != MODE_KANA) {
            candidates = new ArrayList<>();
        } else {
            candidates = engine.converter.convert(convText, prevRid, prevSurface, System.currentTimeMillis());
        }
        showCandidates();
        updateComposingText();
        updateLabels();
    }

    private void updateComposingText() {
        InputConnection ic = getCurrentInputConnection();
        if (ic == null) return;
        if (composing.length() == 0) {
            ic.setComposingText("", 1);
            return;
        }
        String text = composing.toString();
        if (selected >= 0 && selected < candidates.size()) {
            Converter.Candidate c = candidates.get(selected);
            text = c.surface + convText.substring(Math.min(c.consumed, convText.length()));
        }
        ic.setComposingText(text, 1);
    }

    private void resetComposing() {
        composing.setLength(0);
        convText = "";
        candidates = new ArrayList<>();
        selected = -1;
        lastKey = null;
        if (candBar != null) showCandidates();
        updateLabels();
    }

    private void commitCandidate(int index) {
        if (index < 0 || index >= candidates.size()) return;
        Converter.Candidate c = candidates.get(index);
        InputConnection ic = getCurrentInputConnection();
        if (ic != null) ic.commitText(c.surface, 1);
        if (!noLearn && engine != null) {
            long now = System.currentTimeMillis();
            boolean changed = false;
            for (String[] x : c.learn) {
                // 一番目をそのまま選んだときは、すでに学習しているものだけ記録を新しくする
                if (index == 0 && !engine.learning.isLearned(x[0], x[1], now)) continue;
                if ("W".equals(x[3])) engine.learning.learn(x[0], x[1], x[2], now);
                else engine.learning.learnPair(x[2], x[1], now);
                changed = true;
            }
            if (changed && ++commitsSinceSave >= 10) { engine.save(); commitsSinceSave = 0; }
        }
        prevRid = c.lastRid;
        prevSurface = c.lastSurface;
        String rest = convText.substring(Math.min(c.consumed, convText.length()));
        composing.setLength(0);
        composing.append(rest);
        lastKey = null;
        refresh();
    }

    /** 変換せずにそのまま確定する。 */
    private void commitRaw() {
        InputConnection ic = getCurrentInputConnection();
        if (ic != null) ic.commitText(finished(composing.toString()), 1);
        prevRid = 0;
        prevSurface = null;
        resetComposing();
    }

    private void demote(Converter.Candidate c) {
        if (engine == null) return;
        String[] m = c.mainLearn();
        if (m == null || !"W".equals(m[3])) {
            Toast.makeText(this, "文の候補は下げられません。正しい候補を選ぶと入れ替わります", Toast.LENGTH_SHORT).show();
            return;
        }
        engine.learning.forget(m[0], m[1]);
        engine.save();
        Toast.makeText(this, "「" + m[1] + "」を下げました", Toast.LENGTH_SHORT).show();
        refresh();
    }

    // ───────── キー入力 ─────────

    @Override
    public void onKey(Key key, int dir) {
        switch (key.action) {
            case Key.CHAR: onChar(key, dir); break;
            case Key.DAKUTEN: onDakuten(); break;
            case Key.DEL: onDelete(); break;
            case Key.SPACE: onSpace(); break;
            case Key.ENTER: onEnter(); break;
            case Key.LEFT: onArrow(KeyEvent.KEYCODE_DPAD_LEFT); break;
            case Key.RIGHT: onArrow(KeyEvent.KEYCODE_DPAD_RIGHT); break;
            case Key.SHIFT: shift = !shift; applyLayout(); break;
            case Key.MODE_KANA: setMode(MODE_KANA); break;
            case Key.MODE_EN: setMode(MODE_EN); break;
            case Key.MODE_NUM: setMode(MODE_NUM); break;
        }
    }

    @Override
    public void onLongPress(Key key) {
        // 日本語入力中に ABC を長押し: フリック ⇔ ローマ字 を切り替える
        if (key.action == Key.MODE_EN && mode == MODE_KANA) {
            if (composing.length() > 0) {
                if (selected >= 0) commitCandidate(selected);
                if (composing.length() > 0) commitRaw();
            }
            romaji = !romaji;
            Engine.prefs(this).edit().putString("kana_layout", romaji ? "romaji" : "flick").apply();
            shift = false;
            applyLayout();
            Toast.makeText(this, romaji ? "ローマ字入力" : "フリック入力", Toast.LENGTH_SHORT).show();
            return;
        }
        InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
        if (imm != null) imm.showInputMethodPicker();
    }

    private void setMode(int m) {
        if (composing.length() > 0) {
            if (selected >= 0) commitCandidate(selected);
            if (composing.length() > 0) commitRaw();
        }
        mode = m;
        shift = false;
        applyLayout();
    }

    private void onChar(Key key, int dir) {
        String s = key.flick != null ? key.flick[dir] : key.label;
        if (s == null) return;
        long now = SystemClock.uptimeMillis();
        if (mode != MODE_KANA) {
            InputConnection ic = getCurrentInputConnection();
            if (ic != null) ic.commitText(s, 1);
            if (shift) { shift = false; applyLayout(); }
            return;
        }
        // 変換中に次の文字を打ったら、選んでいた候補を確定してから続ける
        if (selected >= 0) commitCandidate(selected);

        if (romaji) {
            if (shift) { shift = false; applyLayout(); }
            if (s.length() == 1 && Romaji.isRomajiChar(s.charAt(0))) {
                int p = pendingStart();
                String[] r = Romaji.feed(composing.substring(p) + s);
                composing.setLength(p);
                composing.append(r[0]).append(r[1]);
            } else {
                String done = finished(composing.toString());
                composing.setLength(0);
                composing.append(done).append(s);
            }
            refresh();
            return;
        }

        boolean toggleOn = Engine.prefs(this).getBoolean("toggle", true);
        if (toggleOn && dir == 0 && key == lastKey && now - lastKeyTime < 1000 && key.toggle != null && composing.length() > 0) {
            String last = composing.substring(composing.length() - 1);
            int i = indexOf(key.toggle, last);
            if (i >= 0) {
                composing.setLength(composing.length() - 1);
                composing.append(key.toggle[(i + 1) % key.toggle.length]);
                lastKeyTime = now;
                refresh();
                return;
            }
        }
        composing.append(s);
        lastKey = dir == 0 ? key : null;
        lastKeyTime = now;
        refresh();
    }

    /** composing の末尾にあるローマ字の打ちかけの開始位置。 */
    private int pendingStart() {
        int p = composing.length();
        while (p > 0 && Romaji.isRomajiChar(composing.charAt(p - 1)) && composing.charAt(p - 1) != '-') p--;
        return p;
    }

    /** ローマ字入力のとき、末尾の打ちかけ n / nn を ん にした文字列。 */
    private String finished(String t) {
        if (!romaji || mode != MODE_KANA) return t;
        int p = t.length();
        while (p > 0 && Romaji.isRomajiChar(t.charAt(p - 1)) && t.charAt(p - 1) != '-') p--;
        return t.substring(0, p) + Romaji.finish(t.substring(p));
    }

    private static int indexOf(String[] a, String s) {
        for (int i = 0; i < a.length; i++) if (s.equals(a[i])) return i;
        return -1;
    }

    private void onDakuten() {
        if (composing.length() == 0) return;
        if (selected >= 0) { selected = -1; }
        char last = composing.charAt(composing.length() - 1);
        String next = DAKUTEN.get(last);
        if (next == null) return;
        composing.setCharAt(composing.length() - 1, next.charAt(0));
        lastKey = null;
        refresh();
    }

    private void onDelete() {
        lastKey = null;
        if (composing.length() > 0) {
            if (selected >= 0) {
                // 変換を取り消して読みに戻す
                selected = -1;
                highlight();
                updateComposingText();
                return;
            }
            composing.setLength(composing.length() - 1);
            refresh();
            return;
        }
        prevRid = 0;
        prevSurface = null;
        InputConnection ic = getCurrentInputConnection();
        if (ic == null) return;
        CharSequence sel = ic.getSelectedText(0);
        if (sel != null && sel.length() > 0) ic.commitText("", 1);
        else sendDownUpKeyEvents(KeyEvent.KEYCODE_DEL);
    }

    private void onSpace() {
        lastKey = null;
        if (composing.length() > 0 && !convText.equals(composing.toString())) {
            // 打ちかけの n を ん にしてから変換する
            composing.setLength(0);
            composing.append(convText);
            refresh();
        }
        if (composing.length() > 0 && !candidates.isEmpty()) {
            selected = (selected + 1) % candidates.size();
            highlight();
            updateComposingText();
            return;
        }
        InputConnection ic = getCurrentInputConnection();
        if (ic != null) ic.commitText(" ", 1);
        prevRid = 0;
        prevSurface = null;
    }

    private void onEnter() {
        lastKey = null;
        if (composing.length() > 0) {
            if (selected >= 0) commitCandidate(selected);
            else commitRaw();
            return;
        }
        prevRid = 0;
        prevSurface = null;
        InputConnection ic = getCurrentInputConnection();
        if (ic == null) return;
        EditorInfo info = getCurrentInputEditorInfo();
        int action = info == null ? EditorInfo.IME_ACTION_NONE : info.imeOptions & EditorInfo.IME_MASK_ACTION;
        boolean noAction = info == null || (info.imeOptions & EditorInfo.IME_FLAG_NO_ENTER_ACTION) != 0;
        if (!noAction && action != EditorInfo.IME_ACTION_NONE && action != EditorInfo.IME_ACTION_UNSPECIFIED) {
            ic.performEditorAction(action);
        } else {
            sendDownUpKeyEvents(KeyEvent.KEYCODE_ENTER);
        }
    }

    private void onArrow(int code) {
        lastKey = null;
        if (composing.length() > 0) {
            if (selected >= 0) commitCandidate(selected);
            else commitRaw();
        }
        prevRid = 0;
        prevSurface = null;
        sendDownUpKeyEvents(code);
    }
}
