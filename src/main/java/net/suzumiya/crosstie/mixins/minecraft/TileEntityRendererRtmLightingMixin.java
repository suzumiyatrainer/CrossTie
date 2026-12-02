package net.suzumiya.crosstie.mixins.minecraft;

import net.minecraft.client.renderer.tileentity.TileEntityRendererDispatcher;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.world.World;
import net.suzumiya.crosstie.client.RtmLightingHelper;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * {@link TileEntityRendererDispatcher#renderTileEntity(TileEntity, float)} が
 * TESR 描画前に設定するライトマップ光源値について、RTM の架線柱・腕金・碍子・ストラクチャー・
 * 信号機・機械類が周辺ブロックに埋まっている／塞がっている場合に暗くなる問題を改善する Mixin。
 *
 * <p>対象は {@link RtmLightingHelper#isRtmLightingTarget(TileEntity)} に該当する
 * RTM TileEntity のみに限定し、バニラおよび他 Mod の TileEntity には影響しない。
 * CrossTie は refmap 非生成構成のため、SRG 名 ({@code func_147544_a} / {@code func_72802_i}) と
 * MCP 名の両方を {@code remap = false} で指定する。
 */
@Mixin(value = TileEntityRendererDispatcher.class, remap = false)
public abstract class TileEntityRendererRtmLightingMixin {

    @Redirect(
            method = { "func_147544_a", "renderTileEntity" },
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/World;func_72802_i(IIII)I"),
            remap = false,
            require = 0)
    private int crosstie$resolveRtmTesrLightSrg(World world, int x, int y, int z, int defaultLight,
            TileEntity tileEntity, float partialTicks) {
        if (RtmLightingHelper.isRtmLightingTarget(tileEntity)) {
            return RtmLightingHelper.resolveBrightnessForTileEntity(world, tileEntity);
        }
        return world.getLightBrightnessForSkyBlocks(x, y, z, defaultLight);
    }

    @Redirect(
            method = { "func_147544_a", "renderTileEntity" },
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/World;getLightBrightnessForSkyBlocks(IIII)I"),
            remap = false,
            require = 0)
    private int crosstie$resolveRtmTesrLightMcp(World world, int x, int y, int z, int defaultLight,
            TileEntity tileEntity, float partialTicks) {
        if (RtmLightingHelper.isRtmLightingTarget(tileEntity)) {
            return RtmLightingHelper.resolveBrightnessForTileEntity(world, tileEntity);
        }
        return world.getLightBrightnessForSkyBlocks(x, y, z, defaultLight);
    }
}
