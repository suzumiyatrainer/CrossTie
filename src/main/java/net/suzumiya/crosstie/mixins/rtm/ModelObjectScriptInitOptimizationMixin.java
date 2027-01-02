package net.suzumiya.crosstie.mixins.rtm;

import jp.kaiz.kaizpatch.fixrtm.model.CachedModelUtil;
import jp.ngt.ngtlib.renderer.model.IModelNGT;
import jp.ngt.rtm.modelpack.ModelPackManager;
import jp.ngt.rtm.modelpack.cfg.ModelConfig;
import jp.ngt.rtm.modelpack.modelset.ModelSetBase;
import jp.ngt.rtm.render.ModelObject;
import jp.ngt.rtm.render.PartsRenderer;
import net.suzumiya.crosstie.CrossTieConfig;
import net.suzumiya.crosstie.client.script.CrossTieScriptInitFastPath;
import net.suzumiya.crosstie.client.script.ScriptInitSafetyAnalyzer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import javax.script.ScriptEngine;

/**
 * P2-L4②: モデル非接触スクリプトの初期化時に不要な {@code deepCopy()}・2 回の署名計算・
 * 共有モデルの {@code prepareSharedUse()} 同期ディスク復元を安全に省略する（クライアント専用）。
 */
@Mixin(value = ModelObject.class, remap = false)
public abstract class ModelObjectScriptInitOptimizationMixin {

    @Shadow
    public IModelNGT model;

    @Unique
    private String crosstie$rendererPath;

    @Unique
    private boolean crosstie$preSafeNoModelAccess;

    @Unique
    private boolean crosstie$didSkipPrepareSharedUse;

    @Inject(
            method = "<init>(Ljp/ngt/rtm/modelpack/cfg/ModelConfig$ModelSource;Ljp/ngt/rtm/modelpack/modelset/ModelSetBase;Ljp/ngt/rtm/render/PartsRenderer;[Ljava/lang/Object;)V",
            at = @At(
                    value = "INVOKE",
                    target = "Ljp/ngt/rtm/modelpack/ModelPackManager;loadModel(Ljava/lang/String;IZLjp/ngt/rtm/modelpack/cfg/ModelConfig;)Ljp/ngt/ngtlib/renderer/model/IModelNGT;"
            ),
            require = 0
    )
    private void crosstie$preAnalyzeScript(
            ModelConfig.ModelSource par1,
            ModelSetBase par2,
            PartsRenderer par3,
            Object[] par4,
            CallbackInfo ci) {
        this.crosstie$rendererPath = (par1 != null) ? par1.rendererPath : null;
        this.crosstie$preSafeNoModelAccess = false;
        this.crosstie$didSkipPrepareSharedUse = false;

        if (!CrossTieConfig.enableScriptInitFastPath
                || par3 != null
                || this.crosstie$rendererPath == null
                || this.crosstie$rendererPath.isEmpty()) {
            return;
        }
        try {
            ScriptInitSafetyAnalyzer.AnalysisRecord record =
                    ScriptInitSafetyAnalyzer.analyzeByPath(this.crosstie$rendererPath);
            if (record != null
                    && record.safety == ScriptInitSafetyAnalyzer.SafetyResult.SAFE_NO_MODEL_ACCESS
                    && ScriptInitSafetyAnalyzer.isSafeStaticRenderClassName(record.staticRenderClass)) {
                this.crosstie$preSafeNoModelAccess = true;
            }
        } catch (Throwable ignored) {
            // スクリプト欠落時は本来の ModelPackException / D-5 診断レポートへ流す
            this.crosstie$preSafeNoModelAccess = false;
        }
    }

    @Redirect(
            method = "<init>(Ljp/ngt/rtm/modelpack/cfg/ModelConfig$ModelSource;Ljp/ngt/rtm/modelpack/modelset/ModelSetBase;Ljp/ngt/rtm/render/PartsRenderer;[Ljava/lang/Object;)V",
            at = @At(
                    value = "INVOKE",
                    target = "Ljp/ngt/rtm/modelpack/ModelPackManager;loadModel(Ljava/lang/String;IZLjp/ngt/rtm/modelpack/cfg/ModelConfig;)Ljp/ngt/ngtlib/renderer/model/IModelNGT;"
            ),
            require = 0
    )
    private IModelNGT crosstie$loadModelMaybeSkipPrepare(
            ModelPackManager mgr, String filePath, int drawMode, boolean addModelMap, ModelConfig cfg) {
        if (!this.crosstie$preSafeNoModelAccess) {
            return mgr.loadModel(filePath, drawMode, addModelMap, cfg);
        }
        CrossTieScriptInitFastPath.beginSkipPrepareSharedUse();
        try {
            return mgr.loadModel(filePath, drawMode, addModelMap, cfg);
        } finally {
            this.crosstie$didSkipPrepareSharedUse = CrossTieScriptInitFastPath.endSkipPrepareSharedUse();
        }
    }

    @Redirect(
            method = "<init>(Ljp/ngt/rtm/modelpack/cfg/ModelConfig$ModelSource;Ljp/ngt/rtm/modelpack/modelset/ModelSetBase;Ljp/ngt/rtm/render/PartsRenderer;[Ljava/lang/Object;)V",
            at = @At(
                    value = "INVOKE",
                    target = "Ljp/ngt/rtm/render/PartsRenderer;getScript()Ljavax/script/ScriptEngine;"
            ),
            require = 0
    )
    private ScriptEngine crosstie$bypassScriptCopyIfSafe(PartsRenderer renderer) {
        ScriptEngine se = renderer.getScript();
        if (se == null || !CrossTieConfig.enableScriptInitFastPath) {
            return se;
        }
        if (CachedModelUtil.supportsIsolatedInitCopy(this.model)
                && ScriptInitSafetyAnalyzer.isSafeForFastInit(renderer, se, this.crosstie$rendererPath)) {
            // else 節 (this.model = sharedModel; renderer.init(...); compact();) へ分岐させる
            // renderer.script フィールド自体は変更しないため、JS init() は正常実行される
            return null;
        }
        return se;
    }

    @Redirect(
            method = "<init>(Ljp/ngt/rtm/modelpack/cfg/ModelConfig$ModelSource;Ljp/ngt/rtm/modelpack/modelset/ModelSetBase;Ljp/ngt/rtm/render/PartsRenderer;[Ljava/lang/Object;)V",
            at = @At(
                    value = "INVOKE",
                    target = "Ljp/kaiz/kaizpatch/fixrtm/model/CachedModelUtil;compact(Ljp/ngt/ngtlib/renderer/model/IModelNGT;)V"
            ),
            require = 0
    )
    private void crosstie$skipCompactIfSkippedPrepare(IModelNGT model) {
        // 自分がロードせず UNLOADED 共有参照を取っただけの場合は、他スレッドの READY 状態を誤破棄しない
        if (this.crosstie$didSkipPrepareSharedUse) {
            return;
        }
        CachedModelUtil.compact(model);
    }
}
