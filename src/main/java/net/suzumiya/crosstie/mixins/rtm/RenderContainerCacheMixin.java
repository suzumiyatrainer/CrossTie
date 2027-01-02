package net.suzumiya.crosstie.mixins.rtm;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import jp.ngt.ngtlib.renderer.DisplayList;
import jp.ngt.ngtlib.renderer.GLHelper;
import jp.ngt.ngtlib.renderer.model.IModelNGT;
import jp.ngt.rtm.entity.train.parts.RenderContainer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

import java.util.IdentityHashMap;
import java.util.Map;

/**
 * P2-R2: {@link RenderContainer} の毎フレーム {@code model.renderAll()} を
 * モデル単位の DisplayList キャッシュへ置換する。
 */
@SideOnly(Side.CLIENT)
@Mixin(value = RenderContainer.class, remap = false)
public abstract class RenderContainerCacheMixin {

    @Unique
    private static final Map<IModelNGT, DisplayList> CROSSTIE$CONTAINER_DL_CACHE = new IdentityHashMap<IModelNGT, DisplayList>(32);

    @Redirect(
            method = "renderContainer",
            at = @At(
                    value = "INVOKE",
                    target = "Ljp/ngt/ngtlib/renderer/model/IModelNGT;renderAll(Z)V",
                    remap = false
            ),
            require = 0,
            remap = false
    )
    private void crosstie$renderContainerCached(IModelNGT model, boolean smoothing) {
        if (model == null) {
            return;
        }
        if (GLHelper.isCompiling()) {
            model.renderAll(smoothing);
            return;
        }
        DisplayList dl = CROSSTIE$CONTAINER_DL_CACHE.get(model);
        if (!GLHelper.isValid(dl)) {
            dl = GLHelper.generateGLList();
            GLHelper.startCompile(dl);
            model.renderAll(smoothing);
            GLHelper.endCompile();
            CROSSTIE$CONTAINER_DL_CACHE.put(model, dl);
        } else {
            GLHelper.callList(dl);
        }
    }
}
