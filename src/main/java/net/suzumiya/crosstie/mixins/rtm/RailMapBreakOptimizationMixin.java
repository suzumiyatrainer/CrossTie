package net.suzumiya.crosstie.mixins.rtm;

import jp.ngt.rtm.rail.util.RailMap;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

import java.util.List;

/**
 * P2-T6: {@link RailMap#breakRail} において構成ブロック 1 個ごとに
 * {@code world.loadedTileEntityList.remove(rail)}（{@code ArrayList} の O(N) 線形探索＋配列シフト）を
 * 実行していた O(N×M) サーバースパイクを除去する（直後の {@code world.removeTileEntity} が安全に除去するため冗長）。
 * 共通クラスのみ使用（専用サーバー非破綻）。
 */
@Mixin(value = RailMap.class, remap = false)
public abstract class RailMapBreakOptimizationMixin {

    @Redirect(
            method = "breakRail",
            at = @At(
                    value = "INVOKE",
                    target = "Ljava/util/List;remove(Ljava/lang/Object;)Z",
                    remap = false
            ),
            require = 0,
            remap = false
    )
    private boolean crosstie$skipSlowLoadedTileEntityRemove(List<?> list, Object elem) {
        // world.removeTileEntity() が次 Tick に安全に一括除去するため、ArrayList.remove の O(N) 走査をスキップ
        return true;
    }

    @Redirect(
            method = { "lambda$breakRail$0", "lambda$breakRail$1", "lambda$breakRail$2" },
            at = @At(
                    value = "INVOKE",
                    target = "Ljava/util/List;remove(Ljava/lang/Object;)Z",
                    remap = false
            ),
            require = 0,
            remap = false
    )
    private static boolean crosstie$skipSlowLoadedTileEntityRemoveLambda(List<?> list, Object elem) {
        // lambda$breakRail$* は this 非キャプチャの static 合成メソッドのため static コールバックで受ける
        return true;
    }
}
