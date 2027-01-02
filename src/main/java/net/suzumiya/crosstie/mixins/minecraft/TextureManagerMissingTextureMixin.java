package net.suzumiya.crosstie.mixins.minecraft;

import net.minecraft.client.renderer.texture.ITextureObject;
import net.minecraft.client.renderer.texture.TextureManager;
import net.minecraft.util.ResourceLocation;
import net.suzumiya.crosstie.modelpack.ModelPackCrashReportWriter;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * {@link TextureManager#loadTexture(ResourceLocation, ITextureObject)} が {@code IOException} により
 * {@code false} を返した（Missing Texture になった）際、RTM 関連リソースの欠落を
 * D-5 セッション診断レポートへ記録するクライアント専用 Mixin。
 */
@Mixin(TextureManager.class)
public abstract class TextureManagerMissingTextureMixin {

    @Inject(
            method = { "loadTexture", "func_110579_a" },
            at = @At("RETURN"),
            require = 0)
    private void crosstie$captureMissingTexture(ResourceLocation location, ITextureObject textureObj,
            CallbackInfoReturnable<Boolean> cir) {
        if (!cir.getReturnValueZ() && location != null) {
            ModelPackCrashReportWriter.reportMissingTexture(location);
        }
    }
}
