package net.suzumiya.crosstie.mixins.ngtlib;

import net.minecraft.client.renderer.EntityRenderer;
import net.suzumiya.crosstie.client.CrossTieAngelicaStateHelper;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * P3-2: {@code NGTZModel$NGTOParts#renderBlocks(int)} 末尾の冗長な {@code enableLightmap} による
 * Angelica {@code BatchStateGuard} 早期フラッシュを回避する。
 */
@Mixin(targets = "jp.ngt.ngtlib.renderer.model.NGTZModel$NGTOParts", remap = false)
public abstract class NGTZModelPartsLightmapMixin {

    @Redirect(
            method = "renderBlocks(I)V",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/client/renderer/EntityRenderer;enableLightmap(D)V"
            ),
            require = 0
    )
    private void crosstie$skipRedundantEnableLightmapMcp(EntityRenderer er, double partialTicks) {
        if (!CrossTieAngelicaStateHelper.isLightmapAlreadyEnabled()) {
            er.enableLightmap(partialTicks);
        }
    }

    @Redirect(
            method = "renderBlocks(I)V",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/client/renderer/EntityRenderer;func_78463_b(D)V"
            ),
            require = 0
    )
    private void crosstie$skipRedundantEnableLightmapSrg(EntityRenderer er, double partialTicks) {
        if (!CrossTieAngelicaStateHelper.isLightmapAlreadyEnabled()) {
            er.enableLightmap(partialTicks);
        }
    }
}
