package net.suzumiya.crosstie.mixins.ngtlib;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import net.suzumiya.crosstie.client.dh.DistantHorizonsCompat;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Distant Horizons (DH) 導入時のみ {@code jp.ngt.ngtlib.ClientProxy#getChunkLoadDistance()} の上限を
 * DH の LOD 描画距離半径まで拡張する Mixin。
 *
 * <p>RTM / MCTE の全 TileEntity の {@code getMaxRenderDistanceSquared()} は
 * {@code NGTUtil.getChunkLoadDistanceSq()} を参照しているため、このフックにより
 * DH 有効時のみクライアント描画距離以遠でも TileEntity 描画がバニラ側で弾かれなくなる。
 * DH 未導入または描画無効時は一切介入しない。</p>
 */
@SideOnly(Side.CLIENT)
@Mixin(targets = "jp.ngt.ngtlib.ClientProxy", remap = false)
public abstract class NGTClientProxyDistanceMixin {

    @Inject(method = "getChunkLoadDistance", at = @At("HEAD"), cancellable = true, require = 0, remap = false)
    private void crosstie$expandDistanceForDistantHorizons(CallbackInfoReturnable<Integer> cir) {
        if (DistantHorizonsCompat.isDhRenderingActive()) {
            cir.setReturnValue(DistantHorizonsCompat.getEffectiveRenderDistanceChunks(0) << 4);
        }
    }
}
