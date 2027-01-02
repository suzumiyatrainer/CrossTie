package net.suzumiya.crosstie.mixins.kaizpatch;

import jp.kaiz.kaizpatch.fixrtm.model.CachedModelUtil;
import jp.ngt.ngtlib.renderer.model.IModelNGT;
import jp.ngt.rtm.modelpack.ModelPackManager;
import net.suzumiya.crosstie.client.script.CrossTieScriptInitFastPath;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * P2-L4②: {@link ModelPackManager#loadModel} キャッシュヒット時の無条件
 * {@code CachedModelUtil.prepareSharedUse} を、モデル非接触スクリプト経由の呼び出し時にスキップする。
 */
@Mixin(value = ModelPackManager.class, remap = false)
public abstract class ModelPackManagerPrepareSharedUseMixin {

    @Redirect(
            method = "loadModel(Ljava/lang/String;IZLjp/ngt/rtm/modelpack/cfg/ModelConfig;)Ljp/ngt/ngtlib/renderer/model/IModelNGT;",
            at = @At(
                    value = "INVOKE",
                    target = "Ljp/kaiz/kaizpatch/fixrtm/model/CachedModelUtil;prepareSharedUse(Ljp/ngt/ngtlib/renderer/model/IModelNGT;)V"
            ),
            require = 0
    )
    private void crosstie$maybeSkipPrepareSharedUse(IModelNGT model) {
        if (CrossTieScriptInitFastPath.tryConsumeSkipPrepareSharedUse(model)) {
            return;
        }
        CachedModelUtil.prepareSharedUse(model);
    }
}
