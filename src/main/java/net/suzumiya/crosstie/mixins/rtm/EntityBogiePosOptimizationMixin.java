package net.suzumiya.crosstie.mixins.rtm;

import jp.ngt.ngtlib.math.NGTMath;
import jp.ngt.rtm.entity.train.EntityBogie;
import jp.ngt.rtm.entity.train.EntityTrainBase;
import jp.ngt.rtm.rail.util.RailMap;
import net.minecraft.util.MathHelper;
import net.suzumiya.crosstie.CrossTieConfig;
import net.suzumiya.crosstie.rail.KaizPatchRailTransitionBridge;
import net.suzumiya.crosstie.rail.RailPosSearchHelper;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * P2-T1: {@link EntityBogie#updateBogiePos(float, float, EntityBogie)} の追従台車探索を
 * スライディング 3 点ウィンドウ＋インプレース精密化（0-byte alloc）へ置換する。
 * バニラ {@code Entity} フィールドはすべて {@code self} 経由でアクセス（難読化・専用サーバー完全安全）。
 */
@Mixin(value = EntityBogie.class, remap = false)
public abstract class EntityBogiePosOptimizationMixin {

    @Shadow
    private static int SPLITS_PER_METER;

    @Shadow
    public float movingYaw;

    @Shadow
    private RailMap currentRailMap;

    @Shadow
    private int split;

    @Shadow
    private int prevPosIndex;

    @Shadow
    private double[] posBuf;

    @Shadow
    private float[] rotationBuf;

    @Shadow
    private float jointDelay;

    @Shadow
    public abstract boolean isFront();

    @Shadow
    public abstract EntityTrainBase getTrain();

    @Shadow
    public abstract double[] getPosBuf();

    @Shadow
    protected abstract boolean updateCollision();

    @Shadow
    protected abstract boolean resetRailObj(double px, double py, double pz);

    @Shadow
    protected abstract void playJointSound();

    @Unique
    private final double[] crosstie$posWorkBuf = new double[2];

    @Inject(method = "updateBogiePos", at = @At("HEAD"), cancellable = true, require = 0)
    private void crosstie$fastUpdateBogiePos(
            float speed, float trainLength, EntityBogie frontBogie, CallbackInfoReturnable<Boolean> cir) {
        if (!CrossTieConfig.enableCoarseToFineBogieSearch) {
            return;
        }
        EntityBogie self = (EntityBogie) (Object) this;
        if (this.updateCollision()) {
            cir.setReturnValue(Boolean.FALSE);
            return;
        }

        this.movingYaw = MathHelper.wrapAngleTo180_float(self.rotationYaw + (this.isFront() ? 0.0F : 180.0F));

        double px = self.posX + (double) NGTMath.sin(this.movingYaw) * (double) speed;
        double py = self.posY;
        double pz = self.posZ + (double) NGTMath.cos(this.movingYaw) * (double) speed;

        if (!this.resetRailObj(px, py, pz)) {
            this.getTrain().stopTrain(true);
            cir.setReturnValue(Boolean.FALSE);
            return;
        }

        RailMap rm = this.currentRailMap;
        int pIndex;
        if (frontBogie == null) {
            pIndex = KaizPatchRailTransitionBridge.findNearestPointAround(
                    rm, this.split, this.prevPosIndex, px, pz, speed);
        } else if (this.prevPosIndex == -1) {
            pIndex = RailPosSearchHelper.findNearestIndex(
                    rm, this.split, 0, this.split, px, pz, this.crosstie$posWorkBuf);
            if (pIndex < 0) {
                pIndex = rm.getNearlestPoint(this.split, px, pz);
            }
        } else {
            int indexInc = (int) ((Math.abs(speed) + 0.25F) * (float) SPLITS_PER_METER);
            int indexMin = Math.max(this.prevPosIndex - indexInc, 0);
            int indexMax = Math.min(this.prevPosIndex + indexInc, this.split);
            double[] fp = frontBogie.getPosBuf();
            double dy = fp[1] - py;
            double dySq = dy * dy;
            pIndex = RailPosSearchHelper.findTrailingBogieIndex(
                    rm, this.split, indexMin, indexMax, fp[0], fp[2], dySq, trainLength, this.crosstie$posWorkBuf);
        }
        this.prevPosIndex = pIndex;

        RailPosSearchHelper.evalRailPos(rm, this.split, pIndex, this.crosstie$posWorkBuf);
        double zx0 = this.crosstie$posWorkBuf[0];
        double zx1 = this.crosstie$posWorkBuf[1];
        py = rm.getRailHeight(this.split, pIndex) + self.yOffset;
        float railYaw = MathHelper.wrapAngleTo180_float(rm.getRailRotation(this.split, pIndex));
        float movYaw = EntityBogie.fixBogieYaw(this.movingYaw, railYaw);
        float yaw = EntityBogie.fixBogieYaw(self.rotationYaw, movYaw);
        float pitch = EntityBogie.fixBogiePitch(rm.getRailPitch(this.split, pIndex), railYaw, yaw);
        float cant = rm.getCant(this.split, pIndex);

        if (Math.abs(MathHelper.wrapAngleTo180_float(railYaw - yaw)) > 90.0F) {
            cant *= -1.0F;
        }

        if ((self.posX == zx1) && (self.posZ == zx0)) {
            cir.setReturnValue(Boolean.TRUE);
            return;
        }

        this.posBuf[0] = zx1;
        this.posBuf[1] = py;
        this.posBuf[2] = zx0;
        this.rotationBuf[0] = yaw;
        this.rotationBuf[1] = pitch;
        this.rotationBuf[2] = movYaw;
        this.rotationBuf[3] = cant;

        if (this.jointDelay > 0.0F) {
            this.jointDelay -= Math.abs(speed);
            if (this.jointDelay <= 0.0F) {
                this.playJointSound();
            }
        }

        cir.setReturnValue(Boolean.TRUE);
    }
}
