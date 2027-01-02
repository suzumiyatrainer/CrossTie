package net.suzumiya.crosstie.mixins.rtm;

import net.suzumiya.crosstie.modelpack.ModelPackCrashReportWriter;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * {@code CrashableFutureTask#setException(Throwable)} をフックし、
 * RTM モデルパックの並列読み込み中に発生した JSON 構文エラー・3D モデル欠落/書式異常・
 * {@code ModelPackException} 等をクラッシュ直前に D-5 診断レポートへ出力する Mixin。
 */
@Mixin(targets = "jp.ngt.rtm.modelpack.CrashableFutureTask", remap = false)
public abstract class CrashableFutureTaskErrorMixin {

    @Inject(method = "setException", at = @At("HEAD"), require = 0, remap = false)
    private void crosstie$captureParallelModelPackCrash(Throwable t, CallbackInfo ci) {
        ModelPackCrashReportWriter.reportModelPackCrash(t, "CrashableFutureTask");
    }
}
