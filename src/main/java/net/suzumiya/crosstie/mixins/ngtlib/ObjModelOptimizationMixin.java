package net.suzumiya.crosstie.mixins.ngtlib;

import jp.ngt.ngtlib.renderer.model.ObjModel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Overwrite;

/**
 * P2-L3: {@link ObjModel} の {@code isValidFaceLine} / {@code getValidType} における
 * 最大 8 回の重い正規表現マッチングを 1 パスの文字走査へ置換する（Hodgepodge 手法の横展開）。
 * 共通クラスのみ使用（専用サーバー非破綻）。
 */
@Mixin(value = ObjModel.class, remap = false)
public abstract class ObjModelOptimizationMixin {

    /**
     * @author CrossTie
     * @reason face 行の正規表現 4 連発をゼロ正規表現の高速判定へ置換する。
     */
    @Overwrite
    private static boolean isValidFaceLine(String line) {
        return getValidType(line) >= 0;
    }

    /**
     * @author CrossTie
     * @reason "f v/vt/vn" (0), "f v/vt" (1), "f v//vn" (2), "f v" (3) を 1 パス走査で判別する。
     */
    @Overwrite
    private static byte getValidType(String line) {
        if (line == null || line.length() < 4 || line.charAt(0) != 'f' || line.charAt(1) != ' ') {
            return -1;
        }
        int len = line.length();
        int idx = 2;
        while (idx < len && line.charAt(idx) == ' ') {
            idx++;
        }
        if (idx >= len) {
            return -1;
        }

        // 先頭トークンから face フォーマット種別を判定（0: v/vt/vn, 1: v/vt, 2: v//vn, 3: v）
        int firstEnd = line.indexOf(' ', idx);
        if (firstEnd < 0) {
            return -1;
        }
        int slash1 = line.indexOf('/', idx);
        if (slash1 < 0 || slash1 >= firstEnd) {
            return 3; // v
        }
        int slash2 = line.indexOf('/', slash1 + 1);
        if (slash2 < 0 || slash2 >= firstEnd) {
            return 1; // v/vt
        }
        if (slash2 == slash1 + 1) {
            return 2; // v//vn
        }
        return 0; // v/vt/vn
    }
}
