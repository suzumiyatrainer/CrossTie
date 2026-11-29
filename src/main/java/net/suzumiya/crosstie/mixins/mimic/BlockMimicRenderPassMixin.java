package net.suzumiya.crosstie.mixins.mimic;

import net.minecraft.block.Block;
import net.suzumiya.crosstie.compat.mimic.MimicBlockCompat;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * SSPC / BambooMod / Ha10gen's BuildingMaterialMod の擬態ブロックが、
 * 擬態先ブロックの透明度に応じてレンダーパス 0 (不透明/カットアウト) と
 * レンダーパス 1 (半透明: 色付きガラス・氷等) の両方で描画候補となるようにする Mixin。
 *
 * <p>実際の描画パス選別は {@code RenderBlocksRecipePlusGrassMixin} の
 * {@code renderBlockByRenderType} HEAD 注入側で、現在のパスと擬態先の
 * {@link Block#getRenderBlockPass()} が一致する場合のみ描画することで二重描画を防ぐ。
 */
@Mixin(value = Block.class, remap = false)
public abstract class BlockMimicRenderPassMixin {

    @Inject(method = "canRenderInPass", at = @At("HEAD"), cancellable = true, remap = false)
    private void crosstie$allowBothRenderPassesForMimic(int pass, CallbackInfoReturnable<Boolean> cir) {
        if (MimicBlockCompat.isMimicBlock((Block) (Object) this)) {
            cir.setReturnValue(Boolean.valueOf(pass == 0 || pass == 1));
        }
    }
}
