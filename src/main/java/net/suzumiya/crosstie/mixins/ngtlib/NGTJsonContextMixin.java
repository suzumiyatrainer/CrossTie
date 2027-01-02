package net.suzumiya.crosstie.mixins.ngtlib;

import net.suzumiya.crosstie.modelpack.ModelPackLoadContext;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.io.File;

/**
 * {@code NGTJson#readFromJson(File)} の前後で読み込み対象ファイルパスと生 JSON テキストを
 * {@link ModelPackLoadContext}（ThreadLocal）へ記録する Mixin。
 */
@Mixin(targets = "jp.ngt.ngtlib.io.NGTJson", remap = false)
public abstract class NGTJsonContextMixin {

    @Inject(method = "readFromJson", at = @At("HEAD"), require = 0, remap = false)
    private static void crosstie$recordJsonFileStart(File file, CallbackInfoReturnable<String> cir) {
        ModelPackLoadContext.recordFileStart(file);
    }

    @Inject(method = "readFromJson", at = @At("RETURN"), require = 0, remap = false)
    private static void crosstie$recordJsonFileContent(File file, CallbackInfoReturnable<String> cir) {
        ModelPackLoadContext.recordJsonContent(file, cir.getReturnValue());
    }
}
