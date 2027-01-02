package net.suzumiya.crosstie.mixins.kaizpatch;

import jp.ngt.rtm.rail.util.RailMap;
import jp.ngt.rtm.rail.util.RailMapBasic;
import net.suzumiya.crosstie.CrossTieConfig;
import net.suzumiya.crosstie.rail.FastRailPosEvaluator;
import net.suzumiya.crosstie.rail.FastRatioRailPosEvaluator;
import net.suzumiya.crosstie.rail.RailPosSearchHelper;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Overwrite;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;

/**
 * P2-T1: {@code RailMapSection}（KaizPatchX 分割レール）のゼロアロケーション座標評価と
 * {@code getNearlestPoint} の 2 段階探索化（共通・専用サーバー安全）。
 */
@Mixin(targets = "jp.kaiz.kaizpatch.rtm.rail.util.RailMapSection", remap = false)
public abstract class RailMapSectionOptimizationMixin extends RailMap
        implements FastRailPosEvaluator, FastRatioRailPosEvaluator {

    @Shadow
    @Final
    private RailMapBasic source;

    @Shadow
    @Final
    private double startRatio;

    @Shadow
    @Final
    private double ratioLength;

    @Unique
    private final double[] crosstie$sectionWorkBuf = new double[2];

    @Override
    public void crosstie$evalRailPos(int split, int index, double[] out) {
        double localRatio = (split <= 0) ? 0.0D : (double) index / (double) split;
        double clamped = Math.max(0.0D, Math.min(1.0D, localRatio));
        double mappedRatio = this.startRatio + this.ratioLength * clamped;
        this.crosstie$evalRailPosRatio(mappedRatio, out);
    }

    @Override
    public void crosstie$evalRailPosRatio(double ratio, double[] out) {
        if (this.source instanceof FastRatioRailPosEvaluator && RailPosSearchHelper.isDirectFastRailMap(this.source)) {
            ((FastRatioRailPosEvaluator) this.source).crosstie$evalRailPosRatio(ratio, out);
            return;
        }
        if (this.source != null) {
            double[] p = this.source.getRailPos(ratio);
            out[0] = p[0];
            out[1] = p[1];
        }
    }

    /**
     * @author CrossTie
     * @reason 超長大分割レールの全点線形走査＋配列確保をゼロアロケーション 2 段階探索へ置換。
     */
    @Overwrite
    public int getNearlestPoint(int split, double x, double z) {
        if (split <= 0) {
            return 0;
        }
        if (!CrossTieConfig.enableCoarseToFineBogieSearch) {
            int best = 0;
            double bestDist = Double.MAX_VALUE;
            for (int i = 0; i <= split; i++) {
                double[] p = this.getRailPos(split, i);
                double dx = x - p[1];
                double dz = z - p[0];
                double d = dx * dx + dz * dz;
                if (d < bestDist) {
                    bestDist = d;
                    best = i;
                }
            }
            return best;
        }
        int idx = RailPosSearchHelper.findNearestIndex(this, split, 0, split, x, z, this.crosstie$sectionWorkBuf);
        return idx >= 0 ? idx : 0;
    }
}
