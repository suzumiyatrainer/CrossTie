package net.suzumiya.crosstie.mixins.rtm;

import jp.ngt.rtm.block.tileentity.TileEntityPaint;
import net.minecraft.tileentity.TileEntity;
import org.spongepowered.asm.mixin.Mixin;

/**
 * 3-4: {@link TileEntityPaint} の毎 tick 空回し廃止 ({@code canUpdate() = false}) を行う共通 Mixin。
 *
 * <p>クライアント専用の {@code RenderPaint} 用 DisplayList キャッシュ管理は
 * {@link TileEntityPaintDisplayListMixin} へ分離。</p>
 */
@Mixin(TileEntityPaint.class)
public abstract class TileEntityPaintOptimizationMixin extends TileEntity {

    @Override
    public boolean canUpdate() {
        return false;
    }
}
