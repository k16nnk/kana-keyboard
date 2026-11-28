package com.k16nnk.kanakeyboard.engine;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** かな漢字変換。辞書の単語を格子状に並べ、品詞のつながりも含めて一番自然な並びを選ぶ。 */
public final class Converter {
    public static final class Candidate {
        public final String surface;
        /** 入力の先頭から何文字ぶんを確定するか */
        public final int consumed;
        /** 選んだときに覚える(読み, 表記)。null なら覚えない */
        public final String learnReading, learnSurface;
        /** この候補の最後の単語の右ID(次の変換の文脈に使う) */
        public final int lastRid;
        public final String lastSurface;

        Candidate(String surface, int consumed, String lr, String ls, int lastRid, String lastSurface) {
            this.surface = surface;
            this.consumed = consumed;
            this.learnReading = lr;
            this.learnSurface = ls;
            this.lastRid = lastRid;
            this.lastSurface = lastSurface;
        }

        @Override public String toString() { return surface + (consumed > 0 ? "" : ""); }
    }

    static final class Node {
        int start, len, lid, rid, cost;
        String surface, reading;
        long fwd = Long.MAX_VALUE, bwd = Long.MAX_VALUE;
        Node next;
    }

    private static final int MAX_WORD = 24;
    private static final int UNKNOWN_COST = 9000;
    private static final int NOUN_ID = 1851;   // 名詞,一般
    private static final int SYMBOL_ID = 2644; // 記号,一般

    private final KanaDict dict;
    private final Connection conn;
    private final Learning learning;

    public Converter(KanaDict d, Connection c, Learning l) {
        dict = d; conn = c; learning = l;
    }

    public static String toKatakana(String s) {
        StringBuilder sb = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            sb.append(c >= 'ぁ' && c <= 'ゖ' ? (char) (c + 0x60) : c);
        }
        return sb.toString();
    }

    private static boolean isKana(char c) { return (c >= 'ぁ' && c <= 'ゖ') || c == 'ー'; }

    List<Node>[] buildLattice(String in, long now) {
        int n = in.length();
        @SuppressWarnings("unchecked")
        List<Node>[] byStart = new List[n + 1];
        for (int i = 0; i <= n; i++) byStart[i] = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            int lo = 0;
            boolean hasOne = false;
            for (int len = 1; len <= Math.min(MAX_WORD, n - i); len++) {
                lo = dict.lowerBound(in, i, len, lo);
                if (!dict.startsWith(lo, in, i, len)) break;
                if (dict.readingLength(lo) != len) continue;
                String reading = in.substring(i, i + len);
                int minCost = dict.cost(dict.entryBegin(lo)); // 同じ読みで一番よく使われる語のコスト
                for (int e = dict.entryBegin(lo); e < dict.entryEnd(lo); e++) {
                    Node nd = new Node();
                    nd.start = i; nd.len = len;
                    nd.lid = dict.lid(e); nd.rid = dict.rid(e);
                    nd.surface = dict.surface(e);
                    nd.reading = reading;
                    int raw = dict.cost(e);
                    int bonus = learning.wordBonus(reading, nd.surface, now);
                    // 学習済みの語は、同じ読みの一番手より必ず上に来るようにする
                    nd.cost = bonus > 0 ? Math.min(raw, minCost) - bonus : raw - bonus;
                    byStart[i].add(nd);
                    if (len == 1) hasOne = true;
                }
            }
            if (!hasOne) {
                // 辞書にない1文字。かなならそのまま、記号は記号として置く
                char c = in.charAt(i);
                Node nd = new Node();
                nd.start = i; nd.len = 1;
                nd.lid = nd.rid = isKana(c) ? NOUN_ID : SYMBOL_ID;
                nd.surface = String.valueOf(c);
                nd.reading = nd.surface;
                nd.cost = UNKNOWN_COST;
                byStart[i].add(nd);
            }
        }
        return byStart;
    }

    /** 後ろから「ここから文末までの一番安い道」を計算する。 */
    private void backward(List<Node>[] byStart, int n) {
        for (int i = n - 1; i >= 0; i--) {
            for (Node nd : byStart[i]) {
                int end = nd.start + nd.len;
                if (end == n) {
                    nd.bwd = conn.cost(nd.rid, 0);
                    nd.next = null;
                    continue;
                }
                for (Node q : byStart[end]) {
                    if (q.bwd == Long.MAX_VALUE) continue;
                    long c = conn.cost(nd.rid, q.lid) + q.cost + q.bwd;
                    if (c < nd.bwd) { nd.bwd = c; nd.next = q; }
                }
            }
        }
    }

    private static String pathSurface(Node f) {
        StringBuilder sb = new StringBuilder();
        for (Node x = f; x != null; x = x.next) sb.append(x.surface);
        return sb.toString();
    }

    private static Node last(Node f) {
        Node x = f;
        while (x.next != null) x = x.next;
        return x;
    }

    /**
     * 候補を作る。
     * @param prevRid 直前に確定した単語の右ID(なければ0=文頭)
     * @param prevSurface 直前に確定した単語(学習の文脈用)
     */
    public List<Candidate> convert(String in, int prevRid, String prevSurface, long now) {
        List<Candidate> out = new ArrayList<>();
        int n = in.length();
        if (n == 0) return out;
        List<Node>[] byStart = buildLattice(in, now);
        backward(byStart, n);

        // 先頭の単語ごとに「その単語から始まる一番自然な文」を作る
        List<Node> firsts = new ArrayList<>();
        for (Node f : byStart[0]) {
            if (f.bwd == Long.MAX_VALUE) continue;
            f.fwd = conn.cost(prevRid, f.lid) + f.cost - learning.pairBonus(prevSurface, f.surface, now);
            firsts.add(f);
        }
        Collections.sort(firsts, (a, b) -> Long.compare(a.fwd + a.bwd, b.fwd + b.bwd));

        List<Candidate> sentences = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (Node f : firsts) {
            String s = pathSurface(f);
            if (!seen.add(s)) continue;
            Node l = last(f);
            sentences.add(new Candidate(s, n, f.reading, f.surface, l.rid, l.surface));
            if (sentences.size() >= 12) break;
        }

        String hira = in;
        String kata = toKatakana(in);
        Candidate hiraC = new Candidate(hira, n, in, hira, NOUN_ID, hira);
        Candidate kataC = new Candidate(kata, n, in, kata, NOUN_ID, kata);
        boolean hiraLearned = learning.isLearned(in, hira, now);
        boolean kataLearned = learning.isLearned(in, kata, now);

        List<Candidate> preds = predictions(in, prevRid, now);

        // 並べ方: 1位 → ひらがな(常に2番目) → 文の候補 → 予測 → 残り → カタカナ → 部分確定
        List<Candidate> order = new ArrayList<>();
        if (kataLearned) order.add(kataC);
        if (hiraLearned) order.add(hiraC);
        if (!sentences.isEmpty()) order.add(sentences.get(0));
        order.add(hiraC);
        for (int i = 1; i < Math.min(4, sentences.size()); i++) order.add(sentences.get(i));
        order.addAll(preds);
        for (int i = 4; i < sentences.size(); i++) order.add(sentences.get(i));
        order.add(kataC);

        // 先頭の一部だけを確定する候補(長い順)
        List<Node> partial = new ArrayList<>();
        for (Node f : firsts) if (f.len < n) partial.add(f);
        Collections.sort(partial, (a, b) -> {
            if (a.len != b.len) return b.len - a.len;
            return Long.compare(a.fwd + a.bwd, b.fwd + b.bwd);
        });
        int pc = 0;
        for (Node f : partial) {
            order.add(new Candidate(f.surface, f.len, f.reading, f.surface, f.rid, f.surface));
            if (++pc >= 30) break;
        }

        Set<String> dedupe = new HashSet<>();
        for (Candidate c : order) {
            if (dedupe.add(c.consumed + "\t" + c.surface)) out.add(c);
        }
        return out;
    }

    /** 入力の続きを予想する。学習してない固有名詞などは出しすぎない。 */
    private List<Candidate> predictions(String in, int prevRid, long now) {
        List<Candidate> res = new ArrayList<>();
        int n = in.length();
        if (n < 2) return res;
        int idx = dict.lowerBound(in, 0, n, 0);
        final List<long[]> scored = new ArrayList<>();
        final List<String[]> info = new ArrayList<>();
        int scanned = 0;
        for (int r = idx; r < dict.readingCount && dict.startsWith(r, in, 0, n) && scanned < 4000; r++, scanned++) {
            int rl = dict.readingLength(r);
            if (rl == n || rl > n + 10) continue;
            String reading = null;
            for (int e = dict.entryBegin(r); e < dict.entryEnd(r); e++) {
                int cost = dict.cost(e);
                if (reading == null) reading = dict.reading(r);
                String s = dict.surface(e);
                if (s.endsWith("っ") || s.endsWith("ッ")) continue; // 活用の途中で切れた形は出さない
                int bonus = learning.wordBonus(reading, s, now);
                if (cost > 6500 && bonus <= 0) continue;
                long score = cost - bonus * 2L + conn.cost(prevRid, dict.lid(e)) + 250L * (rl - n);
                scored.add(new long[] {score, info.size()});
                info.add(new String[] {reading, s, String.valueOf(dict.rid(e))});
            }
        }
        Collections.sort(scored, (a, b) -> Long.compare(a[0], b[0]));
        Set<String> seen = new HashSet<>();
        for (long[] sc : scored) {
            String[] x = info.get((int) sc[1]);
            if (!seen.add(x[1])) continue;
            res.add(new Candidate(x[1], n, x[0], x[1], Integer.parseInt(x[2]), x[1]));
            if (res.size() >= 6) break;
        }
        return res;
    }
}
