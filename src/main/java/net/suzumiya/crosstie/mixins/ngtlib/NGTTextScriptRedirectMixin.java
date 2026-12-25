package net.suzumiya.crosstie.mixins.ngtlib;

import java.util.List;

import net.minecraft.util.ResourceLocation;
import net.suzumiya.crosstie.utils.ScriptGlRedirector;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * {@code ModelPackManager.getResource()} 経由で取得した {@code .js} リソースを
 * {@code NGTText.readText} / {@code NGTText.getText} で読み込み、スクリプト内で
 * 動的 {@code eval(...)} するモデルパック（例: E7_v20220916 の {@code includeScripts}）に対し、
 * Angelica GLSM への GL11 リダイレクトおよび lwjgl3ify 互換リダイレクトを適用する。
 */
@Mixin(targets = "jp.ngt.ngtlib.io.NGTText", remap = false)
public abstract class NGTTextScriptRedirectMixin {

    @Inject(method = "getText(Lnet/minecraft/util/ResourceLocation;Z)Ljava/lang/String;", at = @At("RETURN"), cancellable = true, require = 0, remap = false)
    private static void crosstie$redirectGetText(ResourceLocation resource, boolean indention,
            CallbackInfoReturnable<String> cir) {
        if (!ScriptGlRedirector.isJavaScriptResource(resource)) {
            return;
        }
        String text = cir.getReturnValue();
        if (text == null || text.isEmpty()) {
            return;
        }
        String transformed = ScriptGlRedirector.transformResourceScript(text);
        if (transformed != null && !transformed.equals(text)) {
            cir.setReturnValue(transformed);
        }
    }

    @Inject(method = "readText(Lnet/minecraft/util/ResourceLocation;)Ljava/util/List;", at = @At("RETURN"), cancellable = true, require = 0, remap = false)
    private static void crosstie$redirectReadText1(ResourceLocation resource,
            CallbackInfoReturnable<List<String>> cir) {
        if (!ScriptGlRedirector.isJavaScriptResource(resource)) {
            return;
        }
        List<String> lines = cir.getReturnValue();
        if (lines == null || lines.isEmpty()) {
            return;
        }
        List<String> transformed = ScriptGlRedirector.transformResourceScriptLines(lines);
        if (transformed != lines) {
            cir.setReturnValue(transformed);
        }
    }

    @Inject(method = "readText(Lnet/minecraft/util/ResourceLocation;Ljava/lang/String;)Ljava/util/List;", at = @At("RETURN"), cancellable = true, require = 0, remap = false)
    private static void crosstie$redirectReadText2(ResourceLocation resource, String encoding,
            CallbackInfoReturnable<List<String>> cir) {
        if (!ScriptGlRedirector.isJavaScriptResource(resource)) {
            return;
        }
        List<String> lines = cir.getReturnValue();
        if (lines == null || lines.isEmpty()) {
            return;
        }
        List<String> transformed = ScriptGlRedirector.transformResourceScriptLines(lines);
        if (transformed != lines) {
            cir.setReturnValue(transformed);
        }
    }
}
