package net.suzumiya.crosstie.mixins.rtm;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import jp.ngt.ngtlib.renderer.DisplayList;
import jp.ngt.ngtlib.renderer.GLHelper;
import jp.ngt.ngtlib.renderer.model.IModelNGT;
import jp.ngt.rtm.RTMConfig;
import jp.ngt.rtm.entity.train.parts.RenderArtillery;
import jp.ngt.rtm.modelpack.cfg.ModelConfig;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Overwrite;
import org.spongepowered.asm.mixin.Unique;

import java.util.IdentityHashMap;
import java.util.Map;

/**
 * P2-R2: {@link RenderArtillery} の各パーツ毎フレーム {@code model.renderOnly()} を
 * パーツ定義単位の DisplayList キャッシュへ置換する。
 */
@SideOnly(Side.CLIENT)
@Mixin(value = RenderArtillery.class, remap = false)
public abstract class RenderArtilleryCacheMixin {

    @Unique
    private static final Map<ModelConfig.Parts, DisplayList> CROSSTIE$ARTILLERY_DL_CACHE = new IdentityHashMap<ModelConfig.Parts, DisplayList>(32);

    /**
     * @author CrossTie
     * @reason 毎フレームの Arrays.stream 生成と非キャッシュ再テッセレーションを廃止し DisplayList 化する。
     */
    @Overwrite
    private void renderParts(IModelNGT model, ModelConfig.Parts parts) {
        if (model == null || parts == null || parts.objects == null || parts.objects.length == 0) {
            return;
        }
        if (GLHelper.isCompiling()) {
            model.renderOnly(RTMConfig.smoothing, parts.objects);
            return;
        }
        DisplayList dl = CROSSTIE$ARTILLERY_DL_CACHE.get(parts);
        if (!GLHelper.isValid(dl)) {
            dl = GLHelper.generateGLList();
            GLHelper.startCompile(dl);
            model.renderOnly(RTMConfig.smoothing, parts.objects);
            GLHelper.endCompile();
            CROSSTIE$ARTILLERY_DL_CACHE.put(parts, dl);
        } else {
            GLHelper.callList(dl);
        }
    }
}
