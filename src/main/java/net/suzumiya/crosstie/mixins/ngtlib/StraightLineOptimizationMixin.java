package net.suzumiya.crosstie.mixins.ngtlib;

import jp.ngt.ngtlib.math.StraightLine;
import net.suzumiya.crosstie.rail.FastLineEvaluator;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

/**
 * P2-T1: {@link StraightLine} にゼロアロケーション座標評価を追加する（共通・専用サーバー安全）。
 */
@Mixin(value = StraightLine.class, remap = false)
public abstract class StraightLineOptimizationMixin implements FastLineEvaluator {

    @Shadow
    @Final
    public double startX;

    @Shadow
    @Final
    public double startY;

    @Shadow
    @Final
    public double endX;

    @Shadow
    @Final
    public double endY;

    @Override
    public void crosstie$evalPoint(double ratio, double[] out) {
        // StraightLine#getPoint(double) と 0-ULP 完全一致（dx == 0 / slope == NaN も安全）
        double d0 = Math.max(0.0D, Math.min(1.0D, ratio));
        out[0] = this.startX + ((this.endX - this.startX) * d0);
        out[1] = this.startY + ((this.endY - this.startY) * d0);
    }
}
