package net.suzumiya.crosstie.mixins.rtm;

import jp.ngt.ngtlib.block.TileEntityPlaceable;
import jp.ngt.rtm.block.tileentity.TileEntityOrnament;
import org.spongepowered.asm.mixin.Mixin;

/**
 * 3-5: {@link TileEntityOrnament} 系の毎 tick 空回し廃止 ({@code canUpdate() = false}) を行う共通 Mixin。
 *
 * <p>クライアント専用の {@code getRenderBoundingBox()} キャッシュは {@link TileEntityOrnamentAabbMixin} へ分離。</p>
 */
@Mixin(TileEntityOrnament.class)
public abstract class TileEntityOrnamentOptimizationMixin extends TileEntityPlaceable {

    /**
     * Forge 追加メソッド ({@code remap = false})。全 Ornament サブクラスを毎 tick 更新リストから除外。
     * ({@code TileEntityPole} の旧データ移行は {@code TileEntityPoleOptimizationMixin.validate()} で実行)
     */
    @Override
    public boolean canUpdate() {
        return false;
    }
}
