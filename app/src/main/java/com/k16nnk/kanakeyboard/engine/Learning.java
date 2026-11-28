package com.k16nnk.kanakeyboard.engine;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.TreeMap;
import java.util.Map;
import java.util.Set;

/**
 * 学習のルール。
 * ・同じ選び方を threshold 回するまでは順位を変えない(一回使った造語が上に来ない)
 * ・辞書にある単語の単位でしか覚えない(「変換さ」のような切れ端は覚えない)
 * ・使わない学習は半減期 halfLifeDays で弱まり、やがて消える
 * ・長押しで「この候補を下げる」ができる
 */
public final class Learning {
    static final class Rec {
        double count;
        long time;
        Rec(double c, long t) { count = c; time = t; }
    }

    public int threshold = 2;
    public double halfLifeDays = 30;
    static final int UNIT = 700;      // 1回分の学習で下がるコスト
    static final int MAX_STEPS = 6;
    static final int BLOCK_PENALTY = 6000;

    private final Map<String, Rec> words = new HashMap<>();
    private final Map<String, Rec> pairs = new HashMap<>();
    private final Set<String> blocked = new HashSet<>();
    private final Set<String> pairTargets = new HashSet<>();
    /** 単語登録: 読み → 表記の一覧。学習と違って弱まらない */
    private final Map<String, List<String>> userWords = new TreeMap<>();
    private boolean dirty;

    static String key(String reading, String surface) { return reading + '\t' + surface; }

    private double effective(Rec r, long now) {
        double days = Math.max(0, now - r.time) / 86400000.0;
        return r.count * Math.pow(0.5, days / halfLifeDays);
    }

    private int bonusOf(Rec r, long now) {
        if (r == null) return 0;
        double eff = effective(r, now);
        if (eff + 0.05 < threshold) return 0; // 数ミリ秒ぶんの減衰で外れないよう少し余裕を持たせる
        double steps = Math.min(MAX_STEPS, eff - threshold + 1);
        return (int) (steps * UNIT);
    }

    /** 単語のコストから引く量(マイナスなら下げる)。 */
    public int wordBonus(String reading, String surface, long now) {
        String k = key(reading, surface);
        if (blocked.contains(k)) return -BLOCK_PENALTY;
        return bonusOf(words.get(k), now);
    }

    /** 直前に確定した語のあとに続けて使った回数による加点。 */
    public int pairBonus(String prevSurface, String surface, long now) {
        if (prevSurface == null || prevSurface.isEmpty() || !pairTargets.contains(surface)) return 0;
        return bonusOf(pairs.get(prevSurface + '\t' + surface), now);
    }

    public boolean hasPairs() { return !pairTargets.isEmpty(); }

    /** 文の途中の語は、単語としては覚えず「前の語とのつながり」だけ覚える(いいかい→いい解 を防ぐ)。 */
    public void learnPair(String prevSurface, String surface, long now) {
        if (prevSurface == null || prevSurface.isEmpty()) return;
        bump(pairs, prevSurface + '\t' + surface, now);
        pairTargets.add(surface);
        dirty = true;
    }

    public List<String> userWordsFor(String reading) {
        List<String> l = userWords.get(reading);
        return l == null ? java.util.Collections.<String>emptyList() : l;
    }

    public boolean hasUserWords() { return !userWords.isEmpty(); }

    public void addUserWord(String reading, String surface) {
        List<String> l = userWords.get(reading);
        if (l == null) { l = new ArrayList<>(); userWords.put(reading, l); }
        if (!l.contains(surface)) l.add(surface);
        blocked.remove(key(reading, surface));
        dirty = true;
    }

    public void removeUserWord(String reading, String surface) {
        List<String> l = userWords.get(reading);
        if (l == null) return;
        l.remove(surface);
        if (l.isEmpty()) userWords.remove(reading);
        dirty = true;
    }

    /** 登録した単語の一覧(読み, 表記)。 */
    public List<String[]> userWordList() {
        List<String[]> r = new ArrayList<>();
        for (Map.Entry<String, List<String>> e : userWords.entrySet())
            for (String s : e.getValue()) r.add(new String[] {e.getKey(), s});
        return r;
    }

    /** 学習済みとみなせる(予測に出してよい)か。 */
    public boolean isLearned(String reading, String surface, long now) {
        return wordBonus(reading, surface, now) > 0;
    }

    public void learn(String reading, String surface, String prevSurface, long now) {
        String k = key(reading, surface);
        blocked.remove(k);
        bump(words, k, now);
        if (prevSurface != null && !prevSurface.isEmpty()) {
            bump(pairs, prevSurface + '\t' + surface, now);
            pairTargets.add(surface);
        }
        dirty = true;
    }

    private void bump(Map<String, Rec> m, String k, long now) {
        Rec r = m.get(k);
        if (r == null) m.put(k, new Rec(1, now));
        else { r.count = effective(r, now) + 1; r.time = now; }
    }

    /** 長押し: 学習を消し、以後この候補を下げる。 */
    public void forget(String reading, String surface) {
        String k = key(reading, surface);
        words.remove(k);
        blocked.add(k);
        Iterator<String> it = pairs.keySet().iterator();
        while (it.hasNext()) if (it.next().endsWith('\t' + surface)) it.remove();
        removeUserWord(reading, surface);
        dirty = true;
    }

    public void clearAll() {
        words.clear();
        pairs.clear();
        blocked.clear();
        pairTargets.clear();
        dirty = true;
    }

    public int size() { return words.size(); }

    public void load(File f) {
        words.clear(); pairs.clear(); blocked.clear(); pairTargets.clear(); userWords.clear();
        if (!f.exists()) return;
        try (BufferedReader r = new BufferedReader(new InputStreamReader(new FileInputStream(f), StandardCharsets.UTF_8))) {
            String line;
            while ((line = r.readLine()) != null) {
                String[] p = line.split("\t", -1);
                if (p.length == 3 && p[0].equals("B")) blocked.add(p[1] + '\t' + p[2]);
                else if (p.length == 3 && p[0].equals("U")) addUserWord(p[1], p[2]);
                else if (p.length == 5 && (p[0].equals("W") || p[0].equals("P"))) {
                    Rec rec = new Rec(Double.parseDouble(p[3]), Long.parseLong(p[4]));
                    (p[0].equals("W") ? words : pairs).put(p[1] + '\t' + p[2], rec);
                    if (p[0].equals("P")) pairTargets.add(p[2]);
                }
            }
        } catch (IOException | RuntimeException e) {
            // 壊れていたら読める所までで止める
        }
        dirty = false;
    }

    public void save(File f, long now) {
        if (!dirty) return;
        File tmp = new File(f.getPath() + ".tmp");
        try (BufferedWriter w = new BufferedWriter(new OutputStreamWriter(new FileOutputStream(tmp), StandardCharsets.UTF_8))) {
            write(w, "W", words, now);
            write(w, "P", pairs, now);
            for (String k : blocked) w.write("B\t" + k + "\n");
            for (String[] u : userWordList()) w.write("U\t" + u[0] + "\t" + u[1] + "\n");
        } catch (IOException e) {
            return;
        }
        if (tmp.renameTo(f)) dirty = false;
    }

    private void write(BufferedWriter w, String tag, Map<String, Rec> m, long now) throws IOException {
        Iterator<Map.Entry<String, Rec>> it = m.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<String, Rec> e = it.next();
            double eff = effective(e.getValue(), now);
            if (eff < 0.3) { it.remove(); continue; }   // 使われなくなった学習は消す
            w.write(tag + "\t" + e.getKey() + "\t" + e.getValue().count + "\t" + e.getValue().time + "\n");
        }
    }
}
