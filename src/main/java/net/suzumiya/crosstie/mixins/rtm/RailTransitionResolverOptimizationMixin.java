package net.suzumiya.crosstie.mixins.rtm;

import jp.ngt.rtm.rail.TileEntityLargeRailCore;
import jp.ngt.rtm.rail.util.RailMap;
import net.minecraft.world.World;
import net.suzumiya.crosstie.CrossTieConfig;
import net.suzumiya.crosstie.rail.RailPosSearchHelper;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * P2-T3 / P2-T1: {@code RailTransitionResolver#findCrossedConnectedCore} の高速早期脱出および
 * {@code findNearestPointAround} のゼロアロケーション 2 段階探索化。
 * 共通クラスのみ使用（専用サーバー非破綻）。
 */
@Mixin(targets = "jp.kaiz.kaizpatch.rtm.rail.util.RailTransitionResolver", remap = false)
public abstract class RailTransitionResolverOptimizationMixin {

    @Unique
    private static final ThreadLocal<double[]> CROSSTIE_NEAREST_WORK_BUF = ThreadLocal.withInitial(() -> new double[2]);

    @Inject(method = "findNearestPointAround", at = @At("HEAD"), cancellable = true, require = 0, remap = false)
    private static void crosstie$fastFindNearestPointAround(
            RailMap map,
            int split,
            int previousIndex,
            double x,
            double z,
            float movement,
            CallbackInfoReturnable<Integer> cir) {
        if (!CrossTieConfig.enableCoarseToFineBogieSearch || map == null || split <= 0) {
            return;
        }
        int indexMin;
        int indexMax;
        if (previousIndex < 0 || previousIndex > split) {
            indexMin = 0;
            indexMax = split;
        } else {
            int indexMargin = Math.max(1, (int) Math.ceil((Math.abs(movement) + 0.25D) * 360.0D));
            indexMin = Math.max(0, previousIndex - indexMargin);
            indexMax = Math.min(split, previousIndex + indexMargin);
        }
        int idx = RailPosSearchHelper.findNearestIndex(
                map, split, indexMin, indexMax, x, z, CROSSTIE_NEAREST_WORK_BUF.get());
        if (idx >= 0) {
            cir.setReturnValue(Integer.valueOf(idx));
        }
    }

    @Inject(method = "findCrossedConnectedCore", at = @At("HEAD"), cancellable = true, require = 0, remap = false)
    private static void crosstie$fastExitMidRail(
            World world,
            TileEntityLargeRailCore currentCore,
            RailMap currentMap,
            int split,
            int previousIndex,
            double currentX,
            double currentZ,
            double targetX,
            double targetZ,
            float movingYaw,
            CallbackInfoReturnable<TileEntityLargeRailCore> cir) {
        if (currentCore == null || currentMap == null || split <= 0 || previousIndex < 0) {
            cir.setReturnValue(null);
            return;
        }
        // 移動距離（メートル）+ 余裕 1.5m をインデックス幅へ換算し、両端から十分離れていれば接続コア探索不要
        double dx = targetX - currentX;
        double dz = targetZ - currentZ;
        double moveDist = Math.sqrt(dx * dx + dz * dz);
        double length = currentMap.getLength();
        if (length > 0.0D) {
            double splitsPerMeter = (double) split / length;
            int margin = (int) Math.ceil((moveDist + 1.5D) * splitsPerMeter) + 2;
            if (previousIndex > margin && (split - previousIndex) > margin) {
                cir.setReturnValue(null);
            }
        }
    }
}
