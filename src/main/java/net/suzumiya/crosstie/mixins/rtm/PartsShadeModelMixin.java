package net.suzumiya.crosstie.mixins.rtm;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import jp.ngt.ngtlib.renderer.DisplayList;
import jp.ngt.ngtlib.renderer.GLHelper;
import jp.ngt.ngtlib.renderer.model.GroupObject;
import jp.ngt.ngtlib.renderer.model.IModelNGT;
import jp.ngt.rtm.render.Parts;
import jp.ngt.rtm.render.PartsRenderer;
import net.suzumiya.crosstie.client.CrossTieShadeModelTracker;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

import java.util.Collections;
import java.util.List;
import java.util.stream.Stream;

/**
 * 3-3: {@link Parts#render} の毎パーツ {@code glShadeModel} を {@link CrossTieShadeModelTracker} 経由にし、
 * {@code Arrays.stream(this.gLists).forEach(GLHelper::callList)} の Stream 生成も排除する。
 * また R-02 対策として、有効な {@code gLists[matId]} が存在する場合は
 * {@code model.getGroupObjects()} を呼ばず即 {@code GLHelper.callList} へ直行させる。
 *
 * <p>{@code RtmPartsMatrixPushMixin} / {@code PartsDoorGhostFixMixin} と競合しないよう {@code @Redirect} のみを使用。</p>
 */
@SideOnly(Side.CLIENT)
@Mixin(value = Parts.class, remap = false)
public abstract class PartsShadeModelMixin {

    @Shadow
    private DisplayList[] gLists;

    @Unique
    private static final List<GroupObject> CROSSTIE$NON_EMPTY_GROUPS = Collections.singletonList(null);

    @Redirect(
            method = "render(Ljp/ngt/rtm/render/PartsRenderer;)V",
            at = @At(
                    value = "INVOKE",
                    target = "Ljp/ngt/ngtlib/renderer/model/IModelNGT;getGroupObjects()Ljava/util/List;",
                    remap = false
            ),
            require = 0,
            remap = false
    )
    private List<GroupObject> crosstie$skipGroupObjectsWhenListValid(IModelNGT model, PartsRenderer<?, ?> renderer) {
        if (!GLHelper.isCompiling() && this.gLists != null && renderer != null) {
            int i = renderer.currentMatId;
            if (i >= 0 && i < this.gLists.length && GLHelper.isValid(this.gLists[i])) {
                return CROSSTIE$NON_EMPTY_GROUPS;
            }
        }
        return model.getGroupObjects();
    }

    @Redirect(
            method = "render(Ljp/ngt/rtm/render/PartsRenderer;)V",
            at = @At(
                    value = "INVOKE",
                    target = "Lorg/lwjgl/opengl/GL11;glShadeModel(I)V",
                    remap = false
            ),
            require = 0,
            remap = false
    )
    private void crosstie$redirectPartsShadeModel(int mode) {
        CrossTieShadeModelTracker.applyShadeModel(mode);
    }

    @Redirect(
            method = "render(Ljp/ngt/rtm/render/PartsRenderer;)V",
            at = @At(
                    value = "INVOKE",
                    target = "Ljava/util/Arrays;stream([Ljava/lang/Object;)Ljava/util/stream/Stream;",
                    remap = false
            ),
            require = 0,
            remap = false
    )
    private Stream<Object> crosstie$fastCallDisplayLists(Object[] array) {
        if (array != null) {
            for (int i = 0; i < array.length; i++) {
                Object elem = array[i];
                if (elem instanceof DisplayList) {
                    GLHelper.callList((DisplayList) elem);
                }
            }
        }
        return Stream.empty();
    }
}
