package net.suzumiya.crosstie.mixins.ngtlib;

import jp.ngt.ngtlib.renderer.model.MqoModel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Overwrite;
import org.spongepowered.asm.mixin.Unique;

/**
 * P2-L3: {@link MqoModel} の正規表現＋{@code IllegalStateException} 例外制御フローを
 * ゼロ正規表現・ゼロ例外の文字列スキャンへ置換する。
 * 共通クラスのみ使用（専用サーバー非破綻）。
 */
@Mixin(value = MqoModel.class, remap = false)
public abstract class MqoModelOptimizationMixin {

    /**
     * @author CrossTie
     * @reason V(...) の抽出から正規表現と IllegalStateException 制御フローを排除する。
     */
    @Overwrite
    private String getVertexIndex(String line) {
        return crosstie$extractParenValue(line, "V(");
    }

    /**
     * @author CrossTie
     * @reason UV(...) の抽出から正規表現と IllegalStateException 制御フローを排除する。
     */
    @Overwrite
    private String getUV(String line) {
        return crosstie$extractParenValue(line, "UV(");
    }

    /**
     * @author CrossTie
     * @reason M(...) の抽出から正規表現と IllegalStateException 制御フローを排除する。
     */
    @Overwrite
    private String getMaterial(String line) {
        return crosstie$extractParenValue(line, "M(");
    }

    /**
     * @author CrossTie
     * @reason Object "..." の抽出から正規表現と IllegalStateException 制御フローを排除する。
     */
    @Overwrite
    private String getGroupObjectName(String line) {
        if (line == null) {
            return "";
        }
        int firstQuote = line.indexOf('"');
        if (firstQuote < 0) {
            return "";
        }
        int secondQuote = line.indexOf('"', firstQuote + 1);
        if (secondQuote <= firstQuote) {
            return "";
        }
        return line.substring(firstQuote + 1, secondQuote);
    }

    @Unique
    private static String crosstie$extractParenValue(String line, String prefix) {
        if (line == null) {
            return "";
        }
        int pLen = prefix.length();
        int idx = line.indexOf(prefix);
        while (idx >= 0) {
            // 直前が英字でないことを確認（例: "UV(" に "V(" が誤マッチするのを防止）
            if (idx == 0 || !Character.isLetter(line.charAt(idx - 1))) {
                int start = idx + pLen;
                int end = line.indexOf(')', start);
                if (end >= start) {
                    return line.substring(start, end);
                }
                return "";
            }
            idx = line.indexOf(prefix, idx + 1);
        }
        return "";
    }
}
