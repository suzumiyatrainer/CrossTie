package net.suzumiya.crosstie.mixins.ngtlib;

import jp.ngt.ngtlib.renderer.model.PolygonModel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Overwrite;
import org.spongepowered.asm.mixin.Shadow;

/**
 * P2-L3: {@link PolygonModel#preParse} の全行 {@code Pattern("\\s+").replaceAll(" ").trim()} を
 * ゼロ正規表現の高速空白正規化へ置換する。共通クラスのみ使用（専用サーバー非破綻）。
 */
@Mixin(value = PolygonModel.class, remap = false)
public abstract class PolygonModelOptimizationMixin {

    @Shadow
    protected int lineCount;

    @Shadow
    protected abstract void parseLine(String currentLine, int lineCount);

    /**
     * @author CrossTie
     * @reason OBJ/MQO の全行で正規表現 Matcher を生成するコストを排除する。
     */
    @Overwrite
    private void preParse(String line) {
        if (line == null) {
            this.parseLine("", ++this.lineCount);
            return;
        }
        int len = line.length();
        int start = 0;
        while (start < len && line.charAt(start) <= ' ') {
            start++;
        }
        int end = len;
        while (end > start && line.charAt(end - 1) <= ' ') {
            end--;
        }
        if (start >= end) {
            this.parseLine("", ++this.lineCount);
            return;
        }

        // タブや連続空白が無い通常行（大半）は substring のみでゼロ正規表現・最小アロケーション
        boolean needsCollapse = false;
        boolean prevSpace = false;
        for (int i = start; i < end; i++) {
            char c = line.charAt(i);
            if (c <= ' ') {
                if (c != ' ' || prevSpace) {
                    needsCollapse = true;
                    break;
                }
                prevSpace = true;
            } else {
                prevSpace = false;
            }
        }

        String normalized;
        if (!needsCollapse) {
            normalized = (start == 0 && end == len) ? line : line.substring(start, end);
        } else {
            StringBuilder sb = new StringBuilder(end - start);
            boolean inWs = false;
            for (int i = start; i < end; i++) {
                char c = line.charAt(i);
                if (c <= ' ') {
                    if (!inWs) {
                        sb.append(' ');
                        inWs = true;
                    }
                } else {
                    sb.append(c);
                    inWs = false;
                }
            }
            normalized = sb.toString();
        }
        this.parseLine(normalized, ++this.lineCount);
    }
}
