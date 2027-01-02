package net.suzumiya.crosstie.mixins.rtm;

import jp.ngt.ngtlib.math.ILine;
import jp.ngt.rtm.rail.util.RailMapBasic;
import net.suzumiya.crosstie.rail.FastLineEvaluator;
import net.suzumiya.crosstie.rail.FastRailPosEvaluator;
import net.suzumiya.crosstie.rail.FastRatioRailPosEvaluator;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

/**
 * P2-T1: {@link RailMapBasic} にゼロアロケーション座標評価を追加する（共通・専用サーバー安全）。
 * 呼び出し側（{@code RailPosSearchHelper}）にて {@code RailMapBasic} / {@code RailMapSwitch} のみへ厳格限定。
 */
@Mixin(value = RailMapBasic.class, remap = false)
public abstract class RailMapBasicFastPosMixin implements FastRailPosEvaluator, FastRatioRailPosEvaluator {

    @Shadow
    protected ILine lineHorizontal;

    @Shadow
    public abstract double[] getRailPos(int par1, int par2);

    @Override
    public void crosstie$evalRailPos(int split, int index, double[] out) {
        if (this.lineHorizontal instanceof FastLineEvaluator && split > 0) {
            ((FastLineEvaluator) this.lineHorizontal).crosstie$evalPoint((double) index / (double) split, out);
            return;
        }
        double[] p = this.getRailPos(split, index);
        out[0] = p[0];
        out[1] = p[1];
    }

    @Override
    public void crosstie$evalRailPosRatio(double ratio, double[] out) {
        if (this.lineHorizontal instanceof FastLineEvaluator) {
            ((FastLineEvaluator) this.lineHorizontal).crosstie$evalPoint(ratio, out);
            return;
        }
        if (this.lineHorizontal != null) {
            double[] p = this.lineHorizontal.getPoint(10000, (int) Math.round(ratio * 10000.0D));
            out[0] = p[0];
            out[1] = p[1];
            return;
        }
        double[] p = this.getRailPos(10000, (int) Math.round(ratio * 10000.0D));
        out[0] = p[0];
        out[1] = p[1];
    }
}
