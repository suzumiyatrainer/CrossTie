package net.suzumiya.crosstie.mixins.rtm;

import jp.ngt.rtm.CommonProxy;
import net.minecraft.crash.CrashReport;
import net.suzumiya.crosstie.modelpack.ModelPackCrashReportWriter;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * {@code ModelPackLoadThread#run()} で並列タスク外（メインロードスレッド直下）の例外により
 * {@code RTMCore.proxy.reportCrash(CrashReport)} が呼ばれる直前に
 * {@link CrashReport#getCrashCause()} を取得し、D-5 診断レポートを出力する Mixin。
 */
@Mixin(targets = "jp.ngt.rtm.modelpack.ModelPackLoadThread", remap = false)
public abstract class ModelPackLoadThreadErrorMixin {

    @Redirect(
            method = "run",
            at = @At(
                    value = "INVOKE",
                    target = "Ljp/ngt/rtm/CommonProxy;reportCrash(Lnet/minecraft/crash/CrashReport;)V",
                    remap = false),
            require = 0,
            remap = false)
    private void crosstie$captureLoadThreadCrash(CommonProxy proxy, CrashReport crashReport) {
        if (crashReport != null) {
            ModelPackCrashReportWriter.reportModelPackCrash(crashReport.getCrashCause(), "ModelPackLoadThread");
        }
        proxy.reportCrash(crashReport);
    }
}
