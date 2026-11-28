package com.k16nnk.kanakeyboard;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.provider.Settings;
import android.util.TypedValue;
import android.view.View;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

/** 設定とお試し入力の画面。 */
public final class MainActivity extends Activity {
    private LinearLayout box;
    private float dp;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        dp = getResources().getDisplayMetrics().density;
        ScrollView sv = new ScrollView(this);
        box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        int p = (int) (20 * dp);
        box.setPadding(p, p, p, p);
        sv.addView(box);
        setContentView(sv);

        title("かなキーボード");
        text("1. 下のボタンで「かなキーボード」をオンにします。\n2. 次のボタンでキーボードを切り替えます。");
        button("① キーボードをオンにする", v -> startActivity(new Intent(Settings.ACTION_INPUT_METHOD_SETTINGS)));
        button("② キーボードを切り替える", v -> {
            InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
            if (imm != null) imm.showInputMethodPicker();
        });

        EditText test = new EditText(this);
        test.setHint("ここで試し打ち");
        test.setMinLines(3);
        box.addView(test);

        final SharedPreferences pr = Engine.prefs(this);
        title("入力");
        Switch romaji = new Switch(this);
        romaji.setText("日本語をQWERTYのローマ字で打つ\n(キーボードの「ABC」長押しでも切り替え)");
        romaji.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        romaji.setPadding(0, (int) (8 * dp), 0, (int) (8 * dp));
        romaji.setChecked("romaji".equals(pr.getString("kana_layout", "flick")));
        romaji.setOnCheckedChangeListener((v, on) -> pr.edit().putString("kana_layout", on ? "romaji" : "flick").apply());
        box.addView(romaji);
        toggle("トグル入力(フリック配列で、同じキーを続けて押すと次の文字)", "toggle", true, pr);
        toggle("キーを押したときに振動する", "haptic", true, pr);

        title("学習");
        final TextView th = text("");
        SeekBar bar = new SeekBar(this);
        bar.setMax(4);
        bar.setProgress(pr.getInt("threshold", 2) - 1);
        th.setText(thresholdText(pr.getInt("threshold", 2)));
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar s, int v, boolean user) {
                pr.edit().putInt("threshold", v + 1).apply();
                th.setText(thresholdText(v + 1));
            }
            @Override public void onStartTrackingTouch(SeekBar s) {}
            @Override public void onStopTrackingTouch(SeekBar s) {}
        });
        box.addView(bar);
        text("・使わない学習は30日ごとに半分ずつ弱まり、やがて消えます。\n"
                + "・候補を長押しすると、その候補の学習を消して順位を下げます。\n"
                + "・文の途中の語は「前の語とのつながり」として覚えます(想定→解)。\n"
                + "・黄色の候補は、打ち間違いを直したものです。\n"
                + "・ひらがな候補はいつも2番目に出ます。2回選ぶと1番目になります。\n"
                + "・パスワード欄では学習しません。");
        button("学習をすべて消す", v -> new AlertDialog.Builder(this)
                .setMessage("学習した内容をすべて消しますか？")
                .setPositiveButton("消す", (d, w) -> {
                    try {
                        Engine e = Engine.get(this);
                        e.learning.clearAll();
                        e.save();
                        Toast.makeText(this, "消しました", Toast.LENGTH_SHORT).show();
                    } catch (Exception ex) {
                        Toast.makeText(this, "辞書を読み込めませんでした", Toast.LENGTH_SHORT).show();
                    }
                })
                .setNegativeButton("やめる", null)
                .show());

        title("単語登録");
        text("登録した単語は、学習を待たずにすぐ一番の候補になります。");
        final EditText yomi = new EditText(this);
        yomi.setHint("読み(ひらがな) 例: そうていかい");
        box.addView(yomi);
        final EditText word = new EditText(this);
        word.setHint("単語 例: 想定解");
        box.addView(word);
        final LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        button("登録する", v -> {
            String r = toHiragana(yomi.getText().toString().trim());
            String w = word.getText().toString().trim();
            if (r.isEmpty() || w.isEmpty()) {
                Toast.makeText(this, "読みと単語を入れてください", Toast.LENGTH_SHORT).show();
                return;
            }
            try {
                Engine e = Engine.get(this);
                e.learning.addUserWord(r, w);
                e.save();
                yomi.setText("");
                word.setText("");
                Toast.makeText(this, "「" + w + "」を登録しました", Toast.LENGTH_SHORT).show();
                showUserWords(list);
            } catch (Exception ex) {
                Toast.makeText(this, "辞書を読み込めませんでした", Toast.LENGTH_SHORT).show();
            }
        });
        box.addView(list);
        showUserWords(list);

        text("\n辞書: Mozc (Google日本語入力のオープンソース版) の辞書データを使っています。");
    }

    private static String toHiragana(String s) {
        StringBuilder sb = new StringBuilder();
        for (char c : s.toCharArray()) sb.append(c >= 'ァ' && c <= 'ヶ' ? (char) (c - 0x60) : c);
        return sb.toString();
    }

    private void showUserWords(final LinearLayout list) {
        list.removeAllViews();
        try {
            final Engine e = Engine.get(this);
            for (final String[] u : e.learning.userWordList()) {
                Button b = new Button(this);
                b.setAllCaps(false);
                b.setText(u[1] + "（" + u[0] + "）  ✕ 消す");
                b.setOnClickListener(v -> {
                    e.learning.removeUserWord(u[0], u[1]);
                    e.save();
                    showUserWords(list);
                });
                list.addView(b);
            }
        } catch (Exception ex) {
            // 辞書が読めないときは何も出さない
        }
    }

    private String thresholdText(int n) {
        return "同じ候補を " + n + " 回選んだら順位を上げる";
    }

    private void title(String s) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20);
        t.setPadding(0, (int) (18 * dp), 0, (int) (6 * dp));
        box.addView(t);
    }

    private TextView text(String s) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        t.setPadding(0, (int) (4 * dp), 0, (int) (4 * dp));
        box.addView(t);
        return t;
    }

    private void button(String s, View.OnClickListener l) {
        Button b = new Button(this);
        b.setText(s);
        b.setAllCaps(false);
        b.setOnClickListener(l);
        box.addView(b);
    }

    private void toggle(String label, final String key, boolean def, final SharedPreferences pr) {
        Switch sw = new Switch(this);
        sw.setText(label);
        sw.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        sw.setChecked(pr.getBoolean(key, def));
        sw.setPadding(0, (int) (8 * dp), 0, (int) (8 * dp));
        sw.setOnCheckedChangeListener((v, on) -> pr.edit().putBoolean(key, on).apply());
        box.addView(sw);
    }
}
