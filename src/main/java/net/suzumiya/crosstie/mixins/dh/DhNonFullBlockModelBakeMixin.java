package net.suzumiya.crosstie.mixins.dh;

import net.suzumiya.crosstie.client.dh.DhNonFullBlockModelBaker;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Distant Horizons 3.4.1 (1.7.10) では {@code ClientBlockStateTextureCache#bakeModel} が
 * 常に空配列を返すため、すべての非フルブロック（フェンス・階段・ハーフ・各 Mod の特殊形状ブロック）が
 * フルブロックにフォールバックされる。
 *
 * <p>本 Mixin で {@code bakeModel} をフックし、{@link DhNonFullBlockModelBaker} 経由で
 * {@code RenderBlocks} から 3D 形状クワッドを自動抽出して返すことで、全バニラ・全 Mod の
 * 非フルブロックを DH LOD 上で本来の形状のまま描画する。</p>
 */
@Mixin(targets = "com.seibel.distanthorizons.common.wrappers.block.ClientBlockStateTextureCache", remap = false)
public abstract class DhNonFullBlockModelBakeMixin {

    @SuppressWarnings({ "rawtypes", "unchecked" })
    @Inject(method = "bakeModel", at = @At("HEAD"), cancellable = true, remap = false)
    private static void crosstie$bakeNonFullBlockModel(@Coerce Object blockStateWrapper,
            CallbackInfoReturnable cir) {
        Object quads = DhNonFullBlockModelBaker.tryBakeModel(blockStateWrapper);
        if (quads != null) {
            cir.setReturnValue(quads);
        }
    }
}
