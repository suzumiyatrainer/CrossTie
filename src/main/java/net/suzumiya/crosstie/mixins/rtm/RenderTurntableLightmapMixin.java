package net.suzumiya.crosstie.mixins.rtm;

import jp.ngt.rtm.rail.RenderTurntable;
import net.minecraft.client.renderer.EntityRenderer;
import net.suzumiya.crosstie.client.CrossTieAngelicaStateHelper;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * P3-2: {@link RenderTurntable} の冗長な {@code enableLightmap} による
 * Angelica {@code BatchStateGuard} 早期フラッシュを回避する。
 */
@Mixin(value = RenderTurntable.class, remap = false)
public abstract class RenderTurntableLightmapMixin {

    @Redirect(
            method = "renderTurntable",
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
            method = "renderTurntable",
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
