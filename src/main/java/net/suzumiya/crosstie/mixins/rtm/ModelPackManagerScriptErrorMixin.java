package net.suzumiya.crosstie.mixins.rtm;

import jp.ngt.rtm.modelpack.ModelPackException;
import net.suzumiya.crosstie.script.ScriptCrashReportWriter;
import net.suzumiya.crosstie.script.ScriptOriginMeta;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

import java.io.IOException;

/**
 * {@code ModelPackManager#getScript(String)} でスクリプトファイル欠落（{@code FileNotFoundException} や
 * fixRTM 専用 {@code .kt} 参照等）が起きた場合にもクラッシュレポートを出力する Mixin。
 */
@Mixin(targets = "jp.ngt.rtm.modelpack.ModelPackManager", remap = false)
public abstract class ModelPackManagerScriptErrorMixin {

    @Shadow
    private String loadScript(String fileName) throws IOException {
        return null;
    }

    @Redirect(method = "getScript", at = @At(value = "INVOKE", target = "Ljp/ngt/rtm/modelpack/ModelPackManager;loadScript(Ljava/lang/String;)Ljava/lang/String;"), require = 0)
    private String crosstie$captureLoadScriptIoError(jp.ngt.rtm.modelpack.ModelPackManager self, String fileName)
            throws IOException {
        try {
            return this.loadScript(fileName);
        } catch (IOException e) {
            ScriptOriginMeta meta = ScriptOriginMeta.forRtm(fileName, "", "", 0);
            ScriptCrashReportWriter.report(meta, "<loadScript>",
                    new ModelPackException("Failed to load script", fileName, e), true);
            throw e;
        }
    }
}
