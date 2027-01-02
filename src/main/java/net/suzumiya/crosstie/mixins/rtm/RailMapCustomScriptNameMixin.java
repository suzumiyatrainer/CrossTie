package net.suzumiya.crosstie.mixins.rtm;

import net.suzumiya.crosstie.script.ScriptOriginContext;
import net.suzumiya.crosstie.script.ScriptOriginMeta;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * {@code RailMapCustom} が 1 引数 {@code ScriptUtil.doScript(String)} を呼ぶ際に
 * スクリプト名を {@link ScriptOriginContext} へ連携して {@code <unnamed script>} を解消する Mixin。
 */
@Mixin(targets = "jp.ngt.rtm.rail.util.RailMapCustom", remap = false)
public abstract class RailMapCustomScriptNameMixin {

    @Inject(method = "init", at = @At("HEAD"), require = 0)
    private void crosstie$pushInitScriptName(String scriptName, String args, CallbackInfo ci) {
        ScriptOriginContext.push(ScriptOriginMeta.forRtm(scriptName, "RailMapCustom", "", 0));
    }

    @Inject(method = "init", at = @At("RETURN"), require = 0)
    private void crosstie$popInitScriptName(String scriptName, String args, CallbackInfo ci) {
        ScriptOriginContext.pop();
    }

    @Inject(method = "getDefaultArgs(Ljava/lang/String;)Ljava/lang/String;", at = @At("HEAD"), require = 0)
    private static void crosstie$pushDefaultArgsScriptName(String scriptName, CallbackInfoReturnable<String> cir) {
        ScriptOriginContext.push(ScriptOriginMeta.forRtm(scriptName, "RailMapCustom", "", 0));
    }

    @Inject(method = "getDefaultArgs(Ljava/lang/String;)Ljava/lang/String;", at = @At("RETURN"), require = 0)
    private static void crosstie$popDefaultArgsScriptName(String scriptName, CallbackInfoReturnable<String> cir) {
        ScriptOriginContext.pop();
    }
}
