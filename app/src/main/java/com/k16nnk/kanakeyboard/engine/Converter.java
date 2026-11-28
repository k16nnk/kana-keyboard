package com.k16nnk.kanakeyboard.engine;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.PriorityQueue;
import java.util.Set;

/** かな漢字変換。辞書の単語を格子状に並べ、品詞のつながりも含めて自然な並びを選ぶ。 */
public final class Converter {
    public static final class Candidate {
        public final String surface;
        /** 入力の先頭から何文字ぶんを確定するか */
        public final int consumed;
        /** 選んだときに覚えること。{読み, 表記, 直前の語, 種類("W"=単語 / "P"=つながりだけ)} */
        public final List<String[]> learn = new ArrayList<>();
        /** この候補の最後の単語の右ID(次の変換の文脈に使う) */
        public final int lastRid;
        public final String lastSurface;
        /** 打ち間違いを直した候補か */
        public boolean fuzzy;
        long score;

        Candidate(String surface, int consumed, int lastRid, String lastSurface) {
            this.surface = surface;
            this.consumed = consumed;
            this.lastRid = lastRid;
            this.lastSurface = lastSurface;
        }

        Candidate word(String reading, String s, String prev) {
            learn.add(new String[] {reading, s, prev, "W"});
            return this;
        }

        /** 学習の対象として代表に表示する表記(長押しで下げるとき用) */
        public String[] mainLearn() { return learn.isEmpty() ? null : learn.get(0); }

        @Override public String toString() { return surface; }
    }

    static final class Node {
        int start, len, lid, rid, cost;
        /** 同じ読みの一番手のコスト */
        int minCost;
        String surface, reading;
        long bwd = Long.MAX_VALUE;
        Node next;
    }

    private static final class Path implements Comparable<Path> {
        final Node node;
        final Path prev;
        final long g, f;
        Path(Node node, Path prev, long g, long f) { this.node = node; this.prev = prev; this.g = g; this.f = f; }
        @Override public int compareTo(Path o) { return Long.compare(f, o.f); }
    }

    private static final int MAX_WORD = 24;
    private static final int UNKNOWN_COST = 9000;
    private static final int NOUN_ID = 1851;   // 名詞,一般
    private static final int SYMBOL_ID = 2644; // 記号,一般
    private static final int FUZZY_PENALTY = 2500;
    private static final int PAIR_EXTRA = 200;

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

    // ───────── 格子を作る ─────────

    List<Node>[] buildLattice(String in, long now) {
        int n = in.length();
        @SuppressWarnings("unchecked")
        List<Node>[] byStart = new List[n + 1];
        for (int i = 0; i <= n; i++) byStart[i] = new ArrayList<>();
        boolean user = learning.hasUserWords();
        for (int i = 0; i < n; i++) {
            int lo = 0;
            boolean hasOne = false;
            boolean dictOpen = true;
            for (int len = 1; len <= Math.min(MAX_WORD, n - i); len++) {
                int minCost = 3000;
                if (dictOpen) {
                    lo = dict.lowerBound(in, i, len, lo);
                    if (!dict.startsWith(lo, in, i, len)) dictOpen = false;
                }
                String reading = null;
                if (dictOpen && dict.readingLength(lo) == len) {
                    reading = in.substring(i, i + len);
                    minCost = dict.cost(dict.entryBegin(lo)); // 同じ読みで一番よく使われる語のコスト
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
                        nd.minCost = minCost;
                        byStart[i].add(nd);
                        if (len == 1) hasOne = true;
                    }
                }
                if (user) {
                    if (reading == null) reading = in.substring(i, i + len);
                    for (String s : learning.userWordsFor(reading)) {
                        // 登録した単語は、その読みの一番手よりさらに上にする
                        Node nd = new Node();
                        nd.start = i; nd.len = len;
                        nd.lid = nd.rid = NOUN_ID;
                        nd.surface = s;
                        nd.reading = reading;
                        nd.cost = Math.min(minCost, 3000) - 3000 + Math.min(0, learning.wordBonus(reading, s, now));
                        nd.minCost = nd.cost;
                        byStart[i].add(nd);
                        if (len == 1) hasOne = true;
                    }
                }
                if (!dictOpen && !user) break;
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
                nd.minCost = UNKNOWN_COST;
                byStart[i].add(nd);
            }
        }
        return byStart;
    }

    /**
     * 「前の語のあとにこの語」を覚えていたら、この語を同じ読みの一番手より少し上に扱う。
     * 想定→解 を覚えると「そうていかい」は想定解になるが、「そうていかいとう」の想定回答は崩さない。
     */
    private long pairAdjust(String prev, Node q, long now) {
        int b = learning.pairBonus(prev, q.surface, now);
        if (b <= 0) return 0;
        return Math.max(0, q.cost - q.minCost) + Math.min(b, PAIR_EXTRA);
    }

    private long edge(Node a, Node b, long now, boolean pairs) {
        long c = conn.cost(a.rid, b.lid);
        if (pairs) c -= pairAdjust(a.surface, b, now);
        return c;
    }

    /** 後ろから「ここから文末までの一番安い道」を計算する。 */
    private void backward(List<Node>[] byStart, int n, long now) {
        boolean pairs = learning.hasPairs();
        for (int i = n - 1; i >= 0; i--) {
            for (Node nd : byStart[i]) {
                int end = nd.start + nd.len;
                nd.bwd = Long.MAX_VALUE;
                if (end == n) {
                    nd.bwd = conn.cost(nd.rid, 0);
                    nd.next = null;
                    continue;
                }
                for (Node q : byStart[end]) {
                    if (q.bwd == Long.MAX_VALUE) continue;
                    long c = edge(nd, q, now, pairs) + q.cost + q.bwd;
                    if (c < nd.bwd) { nd.bwd = c; nd.next = q; }
                }
            }
        }
    }

    private long startCost(Node f, int prevRid, String prevSurface, long now) {
        return conn.cost(prevRid, f.lid) + f.cost - pairAdjust(prevSurface, f, now);
    }

    /** 良い順に k 個の文を探す(どこの単語が違う候補も出せるように)。 */
    private final List<Long> costs = new ArrayList<>();

    private List<List<Node>> kBest(List<Node>[] byStart, int n, int prevRid, String prevSurface, long now, int k) {
        costs.clear();
        boolean pairs = learning.hasPairs();
        PriorityQueue<Path> pq = new PriorityQueue<>();
        for (Node f : byStart[0]) {
            if (f.bwd == Long.MAX_VALUE) continue;
            long g = startCost(f, prevRid, prevSurface, now);
            pq.add(new Path(f, null, g, g + f.bwd));
        }
        List<List<Node>> out = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        int pops = 0;
        while (!pq.isEmpty() && out.size() < k && pops++ < 6000) {
            Path p = pq.poll();
            int end = p.node.start + p.node.len;
            if (end == n) {
                List<Node> nodes = new ArrayList<>();
                for (Path x = p; x != null; x = x.prev) nodes.add(x.node);
                Collections.reverse(nodes);
                StringBuilder sb = new StringBuilder();
                for (Node x : nodes) sb.append(x.surface);
                if (seen.add(sb.toString())) { out.add(nodes); costs.add(p.g + conn.cost(p.node.rid, 0)); }
                continue;
            }
            for (Node q : byStart[end]) {
                if (q.bwd == Long.MAX_VALUE) continue;
                long g = p.g + edge(p.node, q, now, pairs) + q.cost;
                pq.add(new Path(q, p, g, g + q.bwd));
            }
        }
        return out;
    }

    private static String surfaceOf(List<Node> nodes) {
        StringBuilder sb = new StringBuilder();
        for (Node x : nodes) sb.append(x.surface);
        return sb.toString();
    }

    private static List<Node> chain(Node f) {
        List<Node> l = new ArrayList<>();
        for (Node x = f; x != null; x = x.next) l.add(x);
        return l;
    }

    /** 一番の候補と違う単語だけを覚える候補にする。 */
    private Candidate sentence(List<Node> nodes, List<Node> best, String prevSurface, int n) {
        Node last = nodes.get(nodes.size() - 1);
        Candidate c = new Candidate(surfaceOf(nodes), n, last.rid, last.surface);
        Set<String> bestKeys = new HashSet<>();
        if (best != null) for (Node x : best) bestKeys.add(x.start + ":" + x.len + ":" + x.surface);
        String prev = prevSurface;
        for (int i = 0; i < nodes.size(); i++) {
            Node x = nodes.get(i);
            if (!bestKeys.contains(x.start + ":" + x.len + ":" + x.surface)) {
                // 先頭の語は単語として覚える。文の途中の語は、前の語とのつながりだけ覚える
                c.learn.add(new String[] {x.reading, x.surface, prev, i == 0 ? "W" : "P"});
                // 次の語とのつながりも覚える(想定|解 の「解」が変わったとき、想定→解 を覚える)
                if (i + 1 < nodes.size()) {
                    Node y = nodes.get(i + 1);
                    c.learn.add(new String[] {y.reading, y.surface, x.surface, "P"});
                }
            }
            prev = x.surface;
        }
        return c;
    }

    // ───────── 候補を作る ─────────

    /**
     * @param prevRid 直前に確定した単語の右ID(なければ0=文頭)
     * @param prevSurface 直前に確定した単語(学習の文脈用)
     */
    public List<Candidate> convert(String in, int prevRid, String prevSurface, long now) {
        List<Candidate> out = new ArrayList<>();
        int n = in.length();
        if (n == 0) return out;
        List<Node>[] byStart = buildLattice(in, now);
        backward(byStart, n, now);

        // 文の候補: k-best(どこが違ってもよい) + 先頭の単語ごとの一番良い文
        List<List<Node>> kb = kBest(byStart, n, prevRid, prevSurface, now, 14);
        List<Node> best = kb.isEmpty() ? null : kb.get(0);
        long bestCost = costs.isEmpty() ? Long.MAX_VALUE : costs.get(0);
        List<Candidate> sentences = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (List<Node> p : kb) {
            Candidate c = sentence(p, best, prevSurface, n);
            if (seen.add(c.surface)) sentences.add(c);
        }
        List<Node> firsts = new ArrayList<>();
        for (Node f : byStart[0]) if (f.bwd != Long.MAX_VALUE) firsts.add(f);
        Collections.sort(firsts, (a, b) -> Long.compare(
                startCost(a, prevRid, prevSurface, now) + a.bwd, startCost(b, prevRid, prevSurface, now) + b.bwd));
        int extra = 0;
        for (Node f : firsts) {
            List<Node> p = chain(f);
            Candidate c = sentence(p, best, prevSurface, n);
            if (seen.add(c.surface)) { sentences.add(c); if (++extra >= 8) break; }
        }

        String hira = in;
        String kata = toKatakana(in);
        Candidate hiraC = new Candidate(hira, n, NOUN_ID, hira).word(in, hira, prevSurface);
        Candidate kataC = new Candidate(kata, n, NOUN_ID, kata).word(in, kata, prevSurface);
        boolean hiraLearned = learning.isLearned(in, hira, now);
        boolean kataLearned = learning.isLearned(in, kata, now);

        List<Candidate> preds = predictions(in, prevRid, prevSurface, now);
        List<Candidate> fuzzy = fuzzy(in, prevRid, prevSurface, now, seen);

        // 並べ方: 1位 → ひらがな(常に2番目) → 文の候補 → 打ち間違い直し → 予測 → 残り → カタカナ → 部分確定
        List<Candidate> order = new ArrayList<>();
        if (kataLearned) order.add(kataC);
        if (hiraLearned) order.add(hiraC);
        if (!sentences.isEmpty()) order.add(sentences.get(0));
        // 打ち間違いを直した語のほうがずっと自然なら、それを一番にする(おもしりい → 面白い)
        if (!fuzzy.isEmpty() && fuzzy.get(0).score + 3000 < bestCost) order.add(0, fuzzy.get(0));
        order.add(hiraC);
        for (int i = 1; i < Math.min(5, sentences.size()); i++) order.add(sentences.get(i));
        order.addAll(fuzzy);
        order.addAll(preds);
        for (int i = 5; i < sentences.size(); i++) order.add(sentences.get(i));
        order.add(kataC);

        // 先頭の一部だけを確定する候補(長い順)
        List<Node> partial = new ArrayList<>();
        for (Node f : firsts) if (f.len < n) partial.add(f);
        Collections.sort(partial, (a, b) -> {
            if (a.len != b.len) return b.len - a.len;
            return Long.compare(startCost(a, prevRid, prevSurface, now) + a.bwd, startCost(b, prevRid, prevSurface, now) + b.bwd);
        });
        int pc = 0;
        for (Node f : partial) {
            order.add(new Candidate(f.surface, f.len, f.rid, f.surface).word(f.reading, f.surface, prevSurface));
            if (++pc >= 30) break;
        }

        Set<String> dedupe = new HashSet<>();
        for (Candidate c : order) {
            if (dedupe.add(c.consumed + "\t" + c.surface)) out.add(c);
        }
        return out;
    }

    /** 入力の続きを予想する。学習してない固有名詞などは出しすぎない。 */
    private List<Candidate> predictions(String in, int prevRid, String prevSurface, long now) {
        List<Candidate> res = new ArrayList<>();
        int n = in.length();
        if (n < 2) return res;
        List<Candidate> all = new ArrayList<>();
        collectPrefix(in, prevRid, prevSurface, now, 0, all, true);
        Collections.sort(all, (a, b) -> Long.compare(a.score, b.score));
        Set<String> seen = new HashSet<>();
        for (Candidate c : all) {
            if (!seen.add(c.surface)) continue;
            res.add(c);
            if (res.size() >= 6) break;
        }
        return res;
    }

    /** 読みが key で始まる単語を集める(exactAllowed=false なら読みが key と同じものは除く)。 */
    private void collectPrefix(String key, int prevRid, String prevSurface, long now, int penalty,
                               List<Candidate> out, boolean longerOnly) {
        int n = key.length();
        int idx = dict.lowerBound(key, 0, n, 0);
        int scanned = 0;
        for (int r = idx; r < dict.readingCount && dict.startsWith(r, key, 0, n) && scanned < 4000; r++, scanned++) {
            int rl = dict.readingLength(r);
            if ((longerOnly && rl == n) || rl > n + 10) continue;
            String reading = null;
            for (int e = dict.entryBegin(r); e < dict.entryEnd(r); e++) {
                int cost = dict.cost(e);
                String s = dict.surface(e);
                if (s.endsWith("っ") || s.endsWith("ッ")) continue; // 活用の途中で切れた形は出さない
                if (reading == null) reading = dict.reading(r);
                int bonus = learning.wordBonus(reading, s, now);
                if (cost > 6500 && bonus <= 0) continue;
                Candidate c = new Candidate(s, n, dict.rid(e), s).word(reading, s, prevSurface);
                c.score = cost - bonus * 2L + conn.cost(prevRid, dict.lid(e)) + 250L * (rl - n) + penalty;
                out.add(c);
            }
        }
    }

    // ───────── 打ち間違いを直す ─────────

    private static final String[] ROWS = {
            "あいうえお", "かきくけこ", "さしすせそ", "たちつてと", "なにぬねの", "はひふへほ",
            "まみむめも", "や ゆ よ", "らりるれろ", "わ   を",
            "がぎぐげご", "ざじずぜぞ", "だぢづでど", "ばびぶべぼ", "ぱぴぷぺぽ",
            "ぁぃぅぇぉ", "ゃ ゅ ょ",
    };
    /** フリックで隣にあるキー(行の番号) */
    private static final int[][] NEAR = {
            {1, 3}, {0, 2, 4}, {1, 5}, {0, 4, 6}, {1, 3, 5, 7}, {2, 4, 8},
            {3, 7}, {4, 6, 8, 9}, {5, 7}, {7},
            {}, {}, {}, {}, {}, {}, {},
    };
    private static final String[] VOICED = {"かが", "きぎ", "くぐ", "けげ", "こご", "さざ", "しじ", "すず", "せぜ", "そぞ",
            "ただ", "ちぢ", "つづっ", "てで", "とど", "はばぱ", "ひびぴ", "ふぶぷ", "へべぺ", "ほぼぽ",
            "あぁ", "いぃ", "うぅ", "えぇ", "おぉ", "やゃ", "ゆゅ", "よょ"};

    /** 1文字だけ打ち間違えたかもしれない読みを作る。 */
    static List<String> typoVariants(String in) {
        List<String> v = new ArrayList<>();
        int n = in.length();
        for (int i = 0; i < n; i++) {
            char c = in.charAt(i);
            String head = in.substring(0, i), tail = in.substring(i + 1);
            int row = -1, col = -1;
            for (int r = 0; r < ROWS.length && row < 0; r++) {
                int k = ROWS[r].indexOf(c);
                if (k >= 0 && c != ' ') { row = r; col = k; }
            }
            if (row >= 0) {
                // フリックの向きの間違い(同じ行の別の文字)
                for (int k = 0; k < ROWS[row].length(); k++) {
                    char d = ROWS[row].charAt(k);
                    if (d != ' ' && d != c) v.add(head + d + tail);
                }
                // 隣のキーを押した(同じ段の別の行)、QWERTYの子音の打ち間違い
                for (int r = 0; r < 10; r++) {
                    if (r == row || col >= ROWS[r].length()) continue;
                    char d = ROWS[r].charAt(col);
                    if (d != ' ') v.add(head + d + tail);
                }
            }
            // 濁点・小文字の付け忘れ / 付けすぎ
            for (String g : VOICED) {
                int k = g.indexOf(c);
                if (k < 0) continue;
                for (int j = 0; j < g.length(); j++) if (j != k) v.add(head + g.charAt(j) + tail);
            }
            // ローマ字の n を隣の m や b で打った
            if (c >= 'a' && c <= 'z') v.add(head + "ん" + tail);
            // 1文字多い
            if (n >= 4) v.add(head + tail);
            // 隣どうしの入れ替え
            if (i + 1 < n) v.add(head + in.charAt(i + 1) + c + in.substring(i + 2));
        }
        // 長音・促音の抜け
        for (int i = 1; i < n; i++) {
            v.add(in.substring(0, i) + "っ" + in.substring(i));
            v.add(in.substring(0, i) + "う" + in.substring(i));
            v.add(in.substring(0, i) + "ー" + in.substring(i));
        }
        return v;
    }

    private List<Candidate> fuzzy(String in, int prevRid, String prevSurface, long now, Set<String> exclude) {
        List<Candidate> res = new ArrayList<>();
        int n = in.length();
        if (n < 3 || n > 14) return res;
        // 入力そのままで、よく使う語がちゃんと見つかっているなら出さない
        int exact = dict.lowerBound(in, 0, n, 0);
        if (exact < dict.readingCount && dict.readingLength(exact) == n && dict.startsWith(exact, in, 0, n)
                && dict.cost(dict.entryBegin(exact)) < 5000) return res;

        List<Candidate> all = new ArrayList<>();
        Set<String> tried = new HashSet<>();
        for (String w : typoVariants(in)) {
            if (!tried.add(w)) continue;
            int r = dict.lowerBound(w, 0, w.length(), 0);
            if (r >= dict.readingCount || !dict.startsWith(r, w, 0, w.length())) continue;
            if (dict.readingLength(r) == w.length()) {
                for (int e = dict.entryBegin(r); e < dict.entryEnd(r); e++) {
                    int cost = dict.cost(e);
                    if (cost > 5500) continue;
                    String s = dict.surface(e);
                    Candidate c = new Candidate(s, n, dict.rid(e), s).word(w, s, prevSurface);
                    c.fuzzy = true;
                    c.score = cost + conn.cost(prevRid, dict.lid(e)) + FUZZY_PENALTY;
                    all.add(c);
                }
            }
        }
        Collections.sort(all, (a, b) -> Long.compare(a.score, b.score));
        Set<String> seen = new HashSet<>(exclude);
        for (Candidate c : all) {
            if (!seen.add(c.surface)) continue;
            res.add(c);
            if (res.size() >= 3) break;
        }
        return res;
    }
}
