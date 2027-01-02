package net.suzumiya.crosstie.mixins.ngtlib;

import net.minecraft.world.EnumSkyBlock;
import net.minecraft.world.World;
import net.suzumiya.crosstie.client.MiniatureArmorLightContext;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 装備中 MCTE ミニチュアのブロック DisplayList コンパイル時のみ、
 * {@code NGTWorld#getLightValue} が {@code posY < 0} により最大輝度 {@code (15, 15)} を
 * 強制返却する挙動をバイパスし、装着エンティティの現在輝度（およびミニチュア内の発光ブロック輝度）を
 * 返すようにするクライアント専用 Mixin。
 */
@Mixin(targets = "jp.ngt.ngtlib.world.NGTWorld", remap = false)
public abstract class NGTWorldBrightnessMixin {

    @Inject(method = "getLightValue", at = @At("HEAD"), cancellable = true, remap = false)
    private void crosstie$syncArmorMiniatureLightValue(int x, int y, int z, int defaultValue, boolean blend,
            CallbackInfoReturnable<Integer> cir) {
        if (!MiniatureArmorLightContext.isCompilingBlocks()) {
            return;
        }
        int skyLight = MiniatureArmorLightContext.getSkyLight();
        int blockLight = MiniatureArmorLightContext.getBlockLight();
        if (blockLight < defaultValue) {
            blockLight = defaultValue;
        }
        int internalBlockLight = ((World) (Object) this).getSkyBlockTypeBrightness(EnumSkyBlock.Block, x, y, z);
        if (blockLight < internalBlockLight) {
            blockLight = internalBlockLight;
        }
        int result = blend ? ((skyLight << 20) | (blockLight << 4)) : Math.max(skyLight, blockLight);
        cir.setReturnValue(result);
    }
}
