package com.k16nnk.kanakeyboard.engine;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/** ローマ字 → ひらがな。 */
public final class Romaji {
    private static final Map<String, String> TABLE = new HashMap<>();
    private static final Set<String> PREFIX = new HashSet<>();

    private static void put(String r, String k) {
        TABLE.put(r, k);
        for (int i = 1; i < r.length(); i++) PREFIX.add(r.substring(0, i));
    }

    /** 子音 + あいうえお をまとめて登録する。null の所は登録しない。 */
    private static void row(String c, String kana) {
        String v = "aiueo";
        for (int i = 0; i < 5; i++) {
            String k = kana.substring(i, i + 1);
            if (!k.equals("＿")) put(c + v.charAt(i), k);
        }
    }

    /** 子音 + ゃ行 など(2文字のかな)。 */
    private static void row2(String c, String base, String smalls) {
        String v = "aiueo";
        for (int i = 0; i < 5; i++) {
            String s = smalls.substring(i, i + 1);
            if (!s.equals("＿")) put(c + v.charAt(i), base + s);
        }
    }

    static {
        row("", "あいうえお");
        row("k", "かきくけこ"); row("g", "がぎぐげご");
        row("s", "さしすせそ"); row("z", "ざじずぜぞ");
        row("t", "たちつてと"); row("d", "だぢづでど");
        row("n", "なにぬねの");
        row("h", "はひふへほ"); row("b", "ばびぶべぼ"); row("p", "ぱぴぷぺぽ");
        row("m", "まみむめも");
        put("ya", "や"); put("yi", "い"); put("yu", "ゆ"); put("yo", "よ");
        row("r", "らりるれろ");
        row("w", "わ＿＿＿を");
        row("l", "ぁぃぅぇぉ"); row("x", "ぁぃぅぇぉ");
        row("c", "か＿く＿こ");
        row("f", "＿＿ふ＿＿"); row("j", "＿じ＿＿＿"); row("v", "＿＿ゔ＿＿");

        put("ye", "いぇ"); put("wi", "うぃ"); put("we", "うぇ"); put("wu", "う");
        put("fa", "ふぁ"); put("fi", "ふぃ"); put("fe", "ふぇ"); put("fo", "ふぉ"); put("fyu", "ふゅ");
        put("va", "ゔぁ"); put("vi", "ゔぃ"); put("ve", "ゔぇ"); put("vo", "ゔぉ");
        put("qa", "くぁ"); put("qi", "くぃ"); put("qu", "く"); put("qe", "くぇ"); put("qo", "くぉ");
        put("ja", "じゃ"); put("ju", "じゅ"); put("je", "じぇ"); put("jo", "じょ");
        put("ci", "し"); put("ce", "せ");
        put("shi", "し"); put("chi", "ち"); put("tsu", "つ"); put("hu", "ふ");
        put("sha", "しゃ"); put("shu", "しゅ"); put("she", "しぇ"); put("sho", "しょ");
        put("cha", "ちゃ"); put("chu", "ちゅ"); put("che", "ちぇ"); put("cho", "ちょ");
        put("tsa", "つぁ"); put("tsi", "つぃ"); put("tse", "つぇ"); put("tso", "つぉ");
        put("thi", "てぃ"); put("thu", "てゅ"); put("dhi", "でぃ"); put("dhu", "でゅ");
        put("twu", "とぅ"); put("dwu", "どぅ");
        put("n'", "ん"); put("xn", "ん");
        put("xtu", "っ"); put("ltu", "っ"); put("xtsu", "っ"); put("ltsu", "っ");
        put("xya", "ゃ"); put("xyu", "ゅ"); put("xyo", "ょ"); put("lya", "ゃ"); put("lyu", "ゅ"); put("lyo", "ょ");
        put("xwa", "ゎ"); put("lwa", "ゎ"); put("xka", "ヵ"); put("xke", "ヶ");

        String[][] yoon = {
                {"ky", "き"}, {"gy", "ぎ"}, {"sy", "し"}, {"zy", "じ"}, {"jy", "じ"}, {"ty", "ち"}, {"cy", "ち"},
                {"dy", "ぢ"}, {"ny", "に"}, {"hy", "ひ"}, {"by", "び"}, {"py", "ぴ"}, {"my", "み"}, {"ry", "り"},
                {"vy", "ゔ"},
        };
        for (String[] y : yoon) row2(y[0], y[1], "ゃぃゅぇょ");

        put("-", "ー");
    }

    private static boolean isVowel(char c) { return "aiueo".indexOf(c) >= 0; }

    /** ローマ字の打ちかけを、確定したかなと残りに分ける。戻り値[0]=かな [1]=残り */
    public static String[] feed(String buf) {
        StringBuilder out = new StringBuilder();
        String b = buf;
        while (!b.isEmpty()) {
            // nn: 次が母音なら「ん+な行」(onna→おんな)、それ以外なら「ん」
            if (b.startsWith("nn")) {
                if (b.length() == 2) break;
                char c2 = b.charAt(2);
                out.append('ん');
                b = (isVowel(c2) || c2 == 'y') ? b.substring(1) : b.substring(2);
                continue;
            }
            String k = TABLE.get(b);
            if (k != null && !PREFIX.contains(b)) { out.append(k); b = ""; break; }
            if (PREFIX.contains(b)) break; // まだ続きを打っている途中
            // 表にない並び
            char c0 = b.charAt(0);
            if (b.length() >= 2) {
                char c1 = b.charAt(1);
                if (c0 == 'n' && !isVowel(c1) && c1 != 'y') { out.append('ん'); b = b.substring(1); continue; }
                if ((c0 == c1 || (c0 == 't' && c1 == 'c')) && !isVowel(c0) && Character.isLetter(c0)) { out.append('っ'); b = b.substring(1); continue; }
            }
            // 先頭からいちばん長く当てはまるものを取る
            boolean hit = false;
            for (int len = Math.min(4, b.length() - 1); len >= 1; len--) {
                String head = b.substring(0, len);
                String hk = TABLE.get(head);
                if (hk != null) { out.append(hk); b = b.substring(len); hit = true; break; }
            }
            if (hit) continue;
            out.append(c0);
            b = b.substring(1);
        }
        return new String[] {out.toString(), b};
    }

    /** 打ち終わり: 残った n は ん にする。 */
    public static String finish(String rest) {
        if (rest.equals("n") || rest.equals("nn")) return "ん";
        return rest;
    }

    public static boolean isRomajiChar(char c) { return (c >= 'a' && c <= 'z') || c == '-' || c == '\''; }
}
