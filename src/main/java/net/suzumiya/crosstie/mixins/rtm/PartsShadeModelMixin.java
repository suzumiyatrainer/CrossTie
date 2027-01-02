package net.suzumiya.crosstie.mixins.rtm;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import jp.ngt.ngtlib.renderer.DisplayList;
import jp.ngt.ngtlib.renderer.GLHelper;
import jp.ngt.ngtlib.renderer.model.GroupObject;
import jp.ngt.ngtlib.renderer.model.IModelNGT;
import jp.ngt.rtm.render.Parts;
import jp.ngt.rtm.render.PartsRenderer;
import net.suzumiya.crosstie.accessors.rtm.IPartsEmptyMaterialCheck;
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
 * <p>{@code RtmPartsMatrixPushMixin} の {@code glPushMatrix}/{@code glPopMatrix} ペアと競合しないよう、
 * {@code Parts.render()} 自体には {@code @Redirect} のみを使用し、空マテリアルスキップ判定は
 * {@link IPartsEmptyMaterialCheck} 経由で {@code RtmPartsMatrixPushMixin} の {@code glPushMatrix()} 前に呼び出す。</p>
 */
@SideOnly(Side.CLIENT)
@Mixin(value = Parts.class, remap = false)
public abstract class PartsShadeModelMixin implements IPartsEmptyMaterialCheck {

    @Shadow
    public String[] objNames;

    @Shadow
    private DisplayList[] gLists;

    @Shadow
    public abstract GroupObject[] getObjects(IModelNGT model);

    @Shadow
    public abstract boolean ignoreMatId(PartsRenderer renderer);

    @Unique
    private static final List<GroupObject> CROSSTIE$NON_EMPTY_GROUPS = Collections.singletonList(null);

    /** P2-R1: 該当マテリアル ID (0..63) のポリゴンが 0 枚と確定したビットマスク。 */
    @Unique
    private long crosstie$emptyMatMask = 0L;

    @Unique
    private static java.lang.reflect.Field crosstie$modelObjField;
    @Unique
    private static boolean crosstie$modelObjFieldTried = false;

    @Unique
    private static IModelNGT crosstie$extractModel(PartsRenderer<?, ?> renderer) {
        if (!crosstie$modelObjFieldTried) {
            crosstie$modelObjFieldTried = true;
            try {
                java.lang.reflect.Field f = PartsRenderer.class.getDeclaredField("modelObj");
                f.setAccessible(true);
                crosstie$modelObjField = f;
            } catch (Throwable ignored) {
            }
        }
        if (crosstie$modelObjField == null) {
            return null;
        }
        try {
            Object obj = crosstie$modelObjField.get(renderer);
            if (obj instanceof jp.ngt.rtm.render.ModelObject) {
                return ((jp.ngt.rtm.render.ModelObject) obj).model;
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    @org.spongepowered.asm.mixin.injection.Inject(
            method = "init(Ljp/ngt/rtm/render/PartsRenderer;)V",
            at = @At("HEAD"),
            require = 0,
            remap = false
    )
    private void crosstie$resetEmptyMatMask(PartsRenderer<?, ?> renderer,
            org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci) {
        this.crosstie$emptyMatMask = 0L;
    }

    @Override
    public boolean crosstie$shouldSkipEmptyMaterial(PartsRenderer<?, ?> renderer) {
        if (renderer == null || this.ignoreMatId(renderer)) {
            return false;
        }
        int matId = renderer.currentMatId;
        if (matId < 0 || matId >= 64) {
            return false;
        }
        long bit = 1L << matId;
        if ((this.crosstie$emptyMatMask & bit) != 0L) {
            return true;
        }
        if (!GLHelper.isCompiling() && this.gLists != null && matId < this.gLists.length
                && !GLHelper.isValid(this.gLists[matId])) {
            IModelNGT model = crosstie$extractModel(renderer);
            if (model != null && !model.getGroupObjects().isEmpty()
                    && !crosstie$hasAnyFaceForMaterial(model, (byte) matId)) {
                this.crosstie$emptyMatMask |= bit;
                return true;
            }
        }
        return false;
    }

    @Unique
    private boolean crosstie$hasAnyFaceForMaterial(IModelNGT model, byte matId) {
        GroupObject[] groups = this.getObjects(model);
        if (groups == null || groups.length == 0) {
            return true;
        }
        for (int g = 0; g < groups.length; g++) {
            GroupObject group = groups[g];
            if (group == null || group.faces == null) {
                // 非同期ロード途中などでグループ未解決の場合は空と断定せず通常パスへフォールバック
                return true;
            }
            for (int f = 0, fSize = group.faces.size(); f < fSize; f++) {
                jp.ngt.ngtlib.renderer.model.Face face = group.faces.get(f);
                if (face != null && face.materialId == matId) {
                    return true;
                }
            }
        }
        return false;
    }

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
