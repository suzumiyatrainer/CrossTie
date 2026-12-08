package net.suzumiya.crosstie.mixins.angelica;

import net.coderbot.iris.Iris;
import net.minecraft.client.renderer.EntityRenderer;
import net.suzumiya.crosstie.CrossTieConfig;
import org.lwjgl.opengl.GL11;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

// LWJGLから定数をインポート
import static org.lwjgl.opengl.GL11.GL_CULL_FACE;

@Mixin(value = EntityRenderer.class, priority = 500)
public abstract class AngelicaRenderDistanceWaterFixMixin {

    @Inject(method = "renderWorld", at = @At("HEAD"))
    private void crosstie$beforeRenderWorld(float partialTicks, long finishTimeNano, CallbackInfo ci) {
        if (!CrossTieConfig.fixAngelicaWaterRenderDistance) {
            return;
        }
        if (Iris.enabled) {
            // Angelica 2.2.51+ では GLStateManager.glEnable が GLSMEnable へ移動したため、
            // GL11 経由で呼び出し Angelica の GLSMRedirector に自動リダイレクトさせる（新旧両対応）。
            GL11.glEnable(GL_CULL_FACE);
        }
    }

    @Inject(method = "renderWorld", at = @At("RETURN"))
    private void crosstie$afterRenderWorld(float partialTicks, long finishTimeNano, CallbackInfo ci) {
        if (!CrossTieConfig.fixAngelicaWaterRenderDistance) {
            return;
        }
        if (Iris.enabled) {
            GL11.glDisable(GL_CULL_FACE);
        }
    }
}