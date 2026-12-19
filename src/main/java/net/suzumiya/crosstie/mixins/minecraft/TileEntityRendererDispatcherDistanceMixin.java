package net.suzumiya.crosstie.mixins.minecraft;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import jp.ngt.ngtlib.block.TileEntityCustom;
import net.minecraft.client.renderer.tileentity.TileEntityRendererDispatcher;
import net.minecraft.tileentity.TileEntity;
import net.suzumiya.crosstie.client.dh.DhRtmProxyRenderer;
import net.suzumiya.crosstie.utils.AabbCacheHelper;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * {@link TileEntityRendererDispatcher#renderTileEntity(TileEntity, float)} の描画距離判定において、
 * {@link TileEntityCustom}（RTM / MCTE / NGTLib のオフセット・大型 TileEntity）の距離を
 * TE の原点座標ではなく {@link TileEntity#getRenderBoundingBox()} までの最短距離で評価する。
 *
 * <p>これにより、オフセット設定や大型モデルによって実際の表示位置がカメラ付近にあるにもかかわらず、
 * TE 本体の座標が遠いためにバニラ側でカリングされて消えてしまう問題を防止する。</p>
 */
@SideOnly(Side.CLIENT)
@Mixin(TileEntityRendererDispatcher.class)
public abstract class TileEntityRendererDispatcherDistanceMixin {

    @Inject(method = { "renderTileEntity", "func_147544_a" }, at = @At("HEAD"), cancellable = true, require = 0)
    private void crosstie$prefillOrGuardUnsyncedDhTile(TileEntity tile, float partialTicks, CallbackInfo ci) {
        if (tile instanceof TileEntityCustom
                && DhRtmProxyRenderer.INSTANCE.prepareOrGuardLiveTileBeforeRender(tile)) {
            ci.cancel();
        }
    }

    @Redirect(
            method = { "renderTileEntity", "func_147544_a" },
            at = @At(value = "INVOKE", target = "Lnet/minecraft/tileentity/TileEntity;getDistanceFrom(DDD)D"),
            require = 0)
    private double crosstie$useRenderBoundsDistanceMcp(TileEntity tile, double x, double y, double z) {
        if (tile instanceof TileEntityCustom) {
            return AabbCacheHelper.distanceSqToRenderBounds(tile, x, y, z);
        }
        return tile.getDistanceFrom(x, y, z);
    }

    @Redirect(
            method = { "renderTileEntity", "func_147544_a" },
            at = @At(value = "INVOKE", target = "Lnet/minecraft/tileentity/TileEntity;func_145835_a(DDD)D", remap = false),
            require = 0)
    private double crosstie$useRenderBoundsDistanceSrg(TileEntity tile, double x, double y, double z) {
        if (tile instanceof TileEntityCustom) {
            return AabbCacheHelper.distanceSqToRenderBounds(tile, x, y, z);
        }
        return tile.getDistanceFrom(x, y, z);
    }
}
