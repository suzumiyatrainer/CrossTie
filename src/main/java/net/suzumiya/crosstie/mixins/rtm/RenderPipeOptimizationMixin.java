package net.suzumiya.crosstie.mixins.rtm;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import jp.ngt.rtm.block.tileentity.RenderPipe;
import jp.ngt.rtm.block.tileentity.TileEntityPipe;
import net.suzumiya.crosstie.client.dh.DistantHorizonsCompat;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * P2-R3: {@link RenderPipe} への距離カリング導入（クライアント専用）。
 */
@SideOnly(Side.CLIENT)
@Mixin(value = RenderPipe.class, remap = false)
public abstract class RenderPipeOptimizationMixin {

    @Inject(method = "renderPipeAt", at = @At("HEAD"), cancellable = true, require = 0, remap = false)
    private void crosstie$cullDistantPipe(TileEntityPipe tileEntity, double par2, double par4, double par6,
            float par8, CallbackInfo ci) {
        double distSq = par2 * par2 + par4 * par4 + par6 * par6;
        if (distSq > DistantHorizonsCompat.getClientRenderDistanceSq(1)) {
            ci.cancel();
        }
    }
}
