package net.suzumiya.crosstie.version;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * D-9（モデルパック）および番外編（CrossTie 本体）共通のバージョン比較器。
 *
 * <p>SemVer（{@code 1.2.0-rc.1}）だけでなく、日本の RTM モデルパックで多用される
 * アンダースコア区切り（{@code 1_2_0}, {@code ver2023_0713}, {@code 2.0.4.7_1}, {@code 1.0_fix1}）、
 * ゼロ埋め（{@code v02}）、プレリリース（{@code alpha/beta/rc}）、
 * ポストリリース（{@code fix/hotfix/patch/rev/1.0c}）を正確に比較する。</p>
 */
public final class PackVersionComparator {

    private static final Pattern PREFIX_PATTERN = Pattern.compile("^(?:version|ver\\.?|v)[._\\-\\s]*(?=\\d)");
    private static final Pattern CHUNK_SPLIT = Pattern.compile("[._\\-\\s]+");
    private static final Pattern NUM_ALPHA_TOKEN = Pattern.compile("(\\d+|[a-z]+)");

    private PackVersionComparator() {
    }

    /**
     * {@code remoteVersion} が {@code localVersion} より新しいか判定する。
     */
    public static boolean isNewer(String remoteVersion, String localVersion) {
        if (remoteVersion == null || remoteVersion.trim().isEmpty()) {
            return false;
        }
        if (localVersion == null || localVersion.trim().isEmpty()) {
            return true;
        }
        ParsedVersion r = parse(remoteVersion);
        ParsedVersion l = parse(localVersion);
        if (!r.hasNumeric && !l.hasNumeric) {
            return !r.normalizedRaw.equalsIgnoreCase(l.normalizedRaw);
        }
        return compare(r, l) > 0;
    }

    /**
     * バージョン文字列同士を比較する（{@code a > b} なら正、同値なら 0、{@code a < b} なら負）。
     */
    public static int compare(String a, String b) {
        return compare(parse(a), parse(b));
    }

    /**
     * プレリリース版（alpha / beta / pre / rc / dev / snapshot）かどうかを判定する。
     */
    public static boolean isPrerelease(String version) {
        ParsedVersion p = parse(version);
        if (p.qualifiers.isEmpty()) {
            return false;
        }
        Token first = p.qualifiers.get(0);
        if (first.isNumber) {
            return false;
        }
        boolean followedByNum = p.qualifiers.size() > 1 && p.qualifiers.get(1).isNumber;
        return qualifierRank(first.text, followedByNum) < 0;
    }

    private static int compare(ParsedVersion a, ParsedVersion b) {
        // 1. コア数値列の比較（末尾の 0 は同値扱い: 1.2 == 1.2.0 == 1_2_0）
        int maxCore = Math.max(a.coreNumbers.size(), b.coreNumbers.size());
        for (int i = 0; i < maxCore; i++) {
            long na = i < a.coreNumbers.size() ? a.coreNumbers.get(i) : 0L;
            long nb = i < b.coreNumbers.size() ? b.coreNumbers.get(i) : 0L;
            if (na != nb) {
                return Long.compare(na, nb);
            }
        }

        // 2. 修飾子（プレリリース < 正式版 < ポストリリース）の比較
        boolean aEmpty = a.qualifiers.isEmpty();
        boolean bEmpty = b.qualifiers.isEmpty();
        if (aEmpty && bEmpty) {
            return 0;
        }

        int rankA = aEmpty ? 0 : firstQualifierRank(a.qualifiers);
        int rankB = bEmpty ? 0 : firstQualifierRank(b.qualifiers);
        if (rankA != rankB) {
            return Integer.compare(rankA, rankB);
        }

        // 3. 同一ランク内の修飾子トークン列を逐次比較
        int maxQ = Math.max(a.qualifiers.size(), b.qualifiers.size());
        for (int i = 0; i < maxQ; i++) {
            if (i >= a.qualifiers.size()) {
                // 例: beta vs beta1 -> beta1 の方が新しい
                return -1;
            }
            if (i >= b.qualifiers.size()) {
                return 1;
            }
            Token ta = a.qualifiers.get(i);
            Token tb = b.qualifiers.get(i);
            if (ta.isNumber && tb.isNumber) {
                int c = Long.compare(ta.number, tb.number);
                if (c != 0) {
                    return c;
                }
            } else if (ta.isNumber != tb.isNumber) {
                return ta.isNumber ? 1 : -1;
            } else {
                int c = ta.text.compareTo(tb.text);
                if (c != 0) {
                    return c;
                }
            }
        }
        return 0;
    }

    private static int firstQualifierRank(List<Token> qualifiers) {
        Token first = qualifiers.get(0);
        if (first.isNumber) {
            return 10;
        }
        boolean followedByNum = qualifiers.size() > 1 && qualifiers.get(1).isNumber;
        return qualifierRank(first.text, followedByNum);
    }

    private static int qualifierRank(String tag, boolean followedByNum) {
        if ("dev".equals(tag) || "snapshot".equals(tag) || "nightly".equals(tag)) {
            return -50;
        }
        if ("alpha".equals(tag) || ("a".equals(tag) && followedByNum)) {
            return -40;
        }
        if ("beta".equals(tag) || ("b".equals(tag) && followedByNum)) {
            return -30;
        }
        if ("pre".equals(tag) || "preview".equals(tag)) {
            return -20;
        }
        if ("rc".equals(tag)) {
            return -10;
        }
        if ("fix".equals(tag) || "hotfix".equals(tag) || "patch".equals(tag)
                || "sp".equals(tag) || "rev".equals(tag) || "r".equals(tag)
                || "update".equals(tag) || "u".equals(tag)) {
            return 10;
        }
        // 単一英字（1.0c, v10d 等）は改訂リビジョンとして正式版より新しい扱い
        if (tag.length() == 1 && !followedByNum) {
            return 10;
        }
        return 0;
    }

    private static ParsedVersion parse(String raw) {
        String s = raw == null ? "" : raw.trim().toLowerCase(Locale.ROOT);
        int plusIdx = s.indexOf('+');
        if (plusIdx >= 0) {
            s = s.substring(0, plusIdx).trim();
        }
        String normalizedRaw = s;
        s = PREFIX_PATTERN.matcher(s).replaceFirst("");

        List<Token> tokens = new ArrayList<Token>();
        if (!s.isEmpty()) {
            String[] chunks = CHUNK_SPLIT.split(s);
            for (int i = 0; i < chunks.length; i++) {
                String chunk = chunks[i];
                if (chunk == null || chunk.isEmpty()) {
                    continue;
                }
                Matcher m = NUM_ALPHA_TOKEN.matcher(chunk);
                while (m.find()) {
                    String part = m.group(1);
                    if (part.charAt(0) >= '0' && part.charAt(0) <= '9') {
                        long val = parseSafeLong(part);
                        tokens.add(Token.num(val));
                    } else {
                        tokens.add(Token.tag(part));
                    }
                }
            }
        }

        List<Long> core = new ArrayList<Long>();
        List<Token> qualifiers = new ArrayList<Token>();
        boolean inCore = true;
        boolean hasNumeric = false;
        for (int i = 0; i < tokens.size(); i++) {
            Token t = tokens.get(i);
            if (t.isNumber) {
                hasNumeric = true;
            }
            if (inCore && t.isNumber) {
                core.add(t.number);
            } else {
                inCore = false;
                qualifiers.add(t);
            }
        }
        return new ParsedVersion(normalizedRaw, hasNumeric, core, qualifiers);
    }

    private static long parseSafeLong(String digits) {
        try {
            return Long.parseLong(digits);
        } catch (NumberFormatException e) {
            return Long.MAX_VALUE;
        }
    }

    private static final class Token {
        final boolean isNumber;
        final long number;
        final String text;

        private Token(boolean isNumber, long number, String text) {
            this.isNumber = isNumber;
            this.number = number;
            this.text = text;
        }

        static Token num(long n) {
            return new Token(true, n, "");
        }

        static Token tag(String s) {
            return new Token(false, 0L, s);
        }
    }

    private static final class ParsedVersion {
        final String normalizedRaw;
        final boolean hasNumeric;
        final List<Long> coreNumbers;
        final List<Token> qualifiers;

        ParsedVersion(String normalizedRaw, boolean hasNumeric, List<Long> coreNumbers, List<Token> qualifiers) {
            this.normalizedRaw = normalizedRaw;
            this.hasNumeric = hasNumeric;
            this.coreNumbers = coreNumbers;
            this.qualifiers = qualifiers;
        }
    }
}
