package net.suzumiya.crosstie.client.gui;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;

import java.util.Locale;

/**
 * 全 RTM モデル選択 GUI（{@code GuiSelectModel} / {@code GuiSelectTexture}）共通の検索マッチャ。
 *
 * <ul>
 * <li>プレフィックスなし: モデル名 <b>先頭一致</b></li>
 * <li>{@code *}: モデル名 <b>部分一致</b></li>
 * <li>{@code #}: タグ <b>先頭一致</b>（空白・カンマ区切りトークンの先頭一致含む）</li>
 * <li>{@code *#}: タグ <b>部分一致</b></li>
 * </ul>
 */
@SideOnly(Side.CLIENT)
public final class CrossTieModelSearchMatcher {

    public static final String SEARCH_TOOLTIP = "Search Box (name / *part / #tag / *#tag)";

    private CrossTieModelSearchMatcher() {
    }

    public static boolean matches(String modelName, String tags, String rawQuery) {
        return matches(modelName, null, tags, rawQuery);
    }

    public static boolean matches(String modelName, String altModelName, String tags, String rawQuery) {
        if (rawQuery == null) {
            return true;
        }
        String query = rawQuery.trim();
        if (query.isEmpty()) {
            return true;
        }

        // 優先順: *# -> * -> # -> デフォルト
        if (query.startsWith("*#")) {
            String term = query.substring(2).trim().toLowerCase(Locale.ROOT);
            if (term.isEmpty()) {
                return true;
            }
            return containsLower(tags, term);
        }

        if (query.startsWith("*")) {
            String term = query.substring(1).trim().toLowerCase(Locale.ROOT);
            if (term.isEmpty()) {
                return true;
            }
            return containsLower(modelName, term) || containsLower(altModelName, term);
        }

        if (query.startsWith("#")) {
            String term = query.substring(1).trim().toLowerCase(Locale.ROOT);
            if (term.isEmpty()) {
                return true;
            }
            return startsWithAnyTagToken(tags, term);
        }

        String term = query.toLowerCase(Locale.ROOT);
        return startsWithLower(modelName, term) || startsWithLower(altModelName, term);
    }

    private static boolean startsWithLower(String target, String lowerTerm) {
        if (target == null || target.isEmpty()) {
            return false;
        }
        return target.toLowerCase(Locale.ROOT).startsWith(lowerTerm);
    }

    private static boolean containsLower(String target, String lowerTerm) {
        if (target == null || target.isEmpty()) {
            return false;
        }
        return target.toLowerCase(Locale.ROOT).contains(lowerTerm);
    }

    private static boolean startsWithAnyTagToken(String tags, String lowerTerm) {
        if (tags == null || tags.isEmpty()) {
            return false;
        }
        String lower = tags.toLowerCase(Locale.ROOT);
        if (lower.startsWith(lowerTerm)) {
            return true;
        }
        int len = lower.length();
        for (int i = 0; i < len; i++) {
            char c = lower.charAt(i);
            if (c == ' ' || c == '\t' || c == ',' || c == '\u3000' || c == ';') {
                int next = i + 1;
                while (next < len) {
                    char nc = lower.charAt(next);
                    if (nc != ' ' && nc != '\t' && nc != ',' && nc != '\u3000' && nc != ';') {
                        break;
                    }
                    next++;
                }
                if (next < len && lower.startsWith(lowerTerm, next)) {
                    return true;
                }
                i = next - 1;
            }
        }
        return false;
    }

    /**
     * テクスチャパスからファイル名（拡張子除去）を抽出する。
     */
    public static String extractTextureBaseName(String texturePath) {
        if (texturePath == null || texturePath.isEmpty()) {
            return "";
        }
        int slash = Math.max(texturePath.lastIndexOf('/'), texturePath.lastIndexOf('\\'));
        String name = slash >= 0 ? texturePath.substring(slash + 1) : texturePath;
        int dot = name.lastIndexOf('.');
        if (dot > 0) {
            name = name.substring(0, dot);
        }
        return name;
    }
}
