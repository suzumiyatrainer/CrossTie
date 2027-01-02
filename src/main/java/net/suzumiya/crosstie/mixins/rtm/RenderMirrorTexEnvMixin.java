package net.suzumiya.crosstie.mixins.rtm;

import jp.ngt.rtm.block.tileentity.RenderMirror;
import net.suzumiya.crosstie.client.CrossTieAngelicaStateHelper;
import org.lwjgl.opengl.GL11;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * P3-2: {@link RenderMirror} の冗長な {@code GL11.glTexEnvf(GL_TEXTURE_ENV, GL_TEXTURE_ENV_MODE, ...)}
 * 呼び出しによる Angelica {@code BatchStateGuard} 早期フラッシュを回避する。
 */
@Mixin(value = RenderMirror.class, remap = false)
public abstract class RenderMirrorTexEnvMixin {

    @Redirect(
            method = "render",
            at = @At(
                    value = "INVOKE",
                    target = "Lorg/lwjgl/opengl/GL11;glTexEnvf(IIF)V"
            ),
            require = 0
    )
    private void crosstie$skipRedundantTexEnvf(int target, int pname, float param) {
        if (target == GL11.GL_TEXTURE_ENV
                && pname == GL11.GL_TEXTURE_ENV_MODE
                && CrossTieAngelicaStateHelper.isTexEnvModeAlready((int) param)) {
            return;
        }
        GL11.glTexEnvf(target, pname, param);
    }
}
