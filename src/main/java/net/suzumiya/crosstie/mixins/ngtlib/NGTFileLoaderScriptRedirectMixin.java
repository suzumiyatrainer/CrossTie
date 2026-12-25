package net.suzumiya.crosstie.mixins.ngtlib;

import java.io.IOException;
import java.io.InputStream;

import net.minecraft.util.ResourceLocation;
import net.suzumiya.crosstie.utils.ScriptGlRedirector;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * {@code ModelPackManager.getResource()} で取得した {@code .js} リソースを
 * {@code NGTFileLoader.getInputStream(ResourceLocation)} 経由で直接読み込むモデルパック
 * （{@code NGTText} 経由・自前 {@code BufferedReader} 経由の両方を含む）に対し、
 * Angelica GLSM への GL11 リダイレクトおよび lwjgl3ify 互換リダイレクトを適用する。
 */
@Mixin(targets = "jp.ngt.ngtlib.io.NGTFileLoader", remap = false)
public abstract class NGTFileLoaderScriptRedirectMixin {

    @Inject(method = "getInputStream(Lnet/minecraft/util/ResourceLocation;)Ljava/io/InputStream;", at = @At("RETURN"), cancellable = true, require = 0, remap = false)
    private static void crosstie$redirectJsResourceStream(ResourceLocation par1,
            CallbackInfoReturnable<InputStream> cir) throws IOException {
        if (!ScriptGlRedirector.isJavaScriptResource(par1)) {
            return;
        }
        InputStream in = cir.getReturnValue();
        if (in == null) {
            return;
        }
        cir.setReturnValue(ScriptGlRedirector.transformResourceScriptStream(in));
    }
}
