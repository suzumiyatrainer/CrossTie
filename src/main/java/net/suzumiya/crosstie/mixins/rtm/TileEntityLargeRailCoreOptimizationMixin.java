package net.suzumiya.crosstie.mixins.rtm;

import jp.ngt.rtm.rail.TileEntityLargeRailBase;
import jp.ngt.rtm.rail.TileEntityLargeRailCore;
import jp.ngt.rtm.rail.util.RailPosition;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Overwrite;
import org.spongepowered.asm.mixin.Shadow;

/**
 * 2-3: {@link TileEntityLargeRailCore} の毎フレーム Stream アロケーション排除を行う共通 Mixin。
 *
 * <p>クライアント専用の分岐レール動的パーツ用 DisplayList 管理は
 * {@link TileEntityLargeRailCoreSwitchDisplayListMixin} へ分離。</p>
 */
@Mixin(value = TileEntityLargeRailCore.class, remap = false)
public abstract class TileEntityLargeRailCoreOptimizationMixin extends TileEntityLargeRailBase {

    @Shadow
    protected RailPosition[] railPositions;

    /**
     * @author CrossTie
     * @reason 毎フレーム呼ばれる isLoaded() から Arrays.stream() + Lambda アロケーションを排除。
     */
    @Overwrite
    public boolean isLoaded() {
        RailPosition[] rps = this.railPositions;
        if (rps == null || rps.length == 0) {
            return false;
        }
        for (int i = 0; i < rps.length; i++) {
            if (rps[i] == null) {
                return false;
            }
        }
        return true;
    }
}
