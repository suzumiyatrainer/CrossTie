package net.suzumiya.crosstie.mixins.minecraft;

import net.minecraft.block.Block;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.world.World;
import net.suzumiya.crosstie.client.dh.DhWorldReadSetHook;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * DH 遠景の動的 JS モデル向けに、{@link World#getBlock} / {@link World#getBlockMetadata} /
 * {@link World#getTileEntity} へ超軽量な ThreadLocal フックを挿入する Mixin。
 *
 * <p>DistantHorizons 導入かつクライアント環境でのみ適用され、通常フレーム時は
 * {@link DhWorldReadSetHook#getActiveContext()} の null チェック 1 回のみで素通りする。</p>
 */
@Mixin(World.class)
public abstract class WorldDhReadSetMixin {

    @Inject(method = { "getBlock", "func_147439_a" }, at = @At("HEAD"), cancellable = true, remap = false)
    private void crosstie$dhInterceptGetBlock(int x, int y, int z, CallbackInfoReturnable<Block> cir) {
        if (DhWorldReadSetHook.getActiveContext() == null) {
            return;
        }
        Block override = DhWorldReadSetHook.interceptGetBlock(x, y, z);
        if (override != null) {
            cir.setReturnValue(override);
        }
    }

    @Inject(method = { "getBlockMetadata", "func_72805_g" }, at = @At("HEAD"), cancellable = true, remap = false)
    private void crosstie$dhInterceptGetBlockMetadata(int x, int y, int z, CallbackInfoReturnable<Integer> cir) {
        if (DhWorldReadSetHook.getActiveContext() == null) {
            return;
        }
        int override = DhWorldReadSetHook.interceptGetBlockMetadata(x, y, z);
        if (override >= 0) {
            cir.setReturnValue(Integer.valueOf(override));
        }
    }

    @Inject(method = { "getTileEntity", "func_147438_o" }, at = @At("HEAD"), cancellable = true, remap = false)
    private void crosstie$dhInterceptGetTileEntity(int x, int y, int z, CallbackInfoReturnable<TileEntity> cir) {
        if (DhWorldReadSetHook.getActiveContext() == null) {
            return;
        }
        TileEntity override = DhWorldReadSetHook.interceptGetTileEntity(x, y, z);
        if (override != null) {
            cir.setReturnValue(override);
        }
    }
}
