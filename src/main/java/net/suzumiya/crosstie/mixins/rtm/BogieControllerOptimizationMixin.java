package net.suzumiya.crosstie.mixins.rtm;

import jp.ngt.rtm.entity.train.EntityTrainBase;
import jp.ngt.rtm.entity.train.util.BogieController;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * P2-T4 (Server): {@link BogieController#moveTrainWithBogie} において
 * 完全停車中（{@code speed == 0.0F && !forceMove}）かつ親車両の座標・姿勢が前回と完全一致している場合、
 * 毎 Tick の 2 台車分 {@code Vec3} 生成・回転計算・{@code setPosition}（AABB 再計算）をスキップする。
 * 共通クラスのみ使用（専用サーバー非破綻）。
 */
@Mixin(value = BogieController.class, remap = false)
public abstract class BogieControllerOptimizationMixin {

    @Unique
    private boolean crosstie$hasCachedIdlePose = false;
    @Unique
    private double crosstie$lastX;
    @Unique
    private double crosstie$lastY;
    @Unique
    private double crosstie$lastZ;
    @Unique
    private float crosstie$lastYaw;
    @Unique
    private float crosstie$lastPitch;

    @Inject(method = "moveTrainWithBogie", at = @At("HEAD"), cancellable = true, require = 0, remap = false)
    private void crosstie$skipIdleBogieRecalc(EntityTrainBase train, EntityTrainBase prevTrain,
            float speed, boolean forceMove, CallbackInfo ci) {
        if (train == null) {
            return;
        }
        if (speed == 0.0F && !forceMove) {
            if (this.crosstie$hasCachedIdlePose
                    && this.crosstie$lastX == train.posX
                    && this.crosstie$lastY == train.posY
                    && this.crosstie$lastZ == train.posZ
                    && this.crosstie$lastYaw == train.rotationYaw
                    && this.crosstie$lastPitch == train.rotationPitch) {
                ci.cancel();
                return;
            }
            this.crosstie$lastX = train.posX;
            this.crosstie$lastY = train.posY;
            this.crosstie$lastZ = train.posZ;
            this.crosstie$lastYaw = train.rotationYaw;
            this.crosstie$lastPitch = train.rotationPitch;
            this.crosstie$hasCachedIdlePose = true;
        } else {
            this.crosstie$hasCachedIdlePose = false;
        }
    }
}
