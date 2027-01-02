package net.suzumiya.crosstie.mixins.webctcv121;

import net.minecraft.world.World;
import net.suzumiya.crosstie.utils.WebCtcV121Helper;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Map;

/**
 * E-2: WebCTC 1.2.1+ {@code org.webctc.adapter.rtm.RtmWorldSnapshotsKt} の
 * 毎周期 {@code loadedTileEntityList} 全件コピー・再スキャンを差分更新化する Mixin。
 */
@Mixin(targets = "org.webctc.adapter.rtm.RtmWorldSnapshotsKt", remap = false)
public abstract class RtmWorldSnapshotsV121Mixin {

    @SuppressWarnings("rawtypes")
    @Inject(method = "collectCurrentRails", at = @At("HEAD"), cancellable = true, require = 0)
    private static void crosstie$collectCurrentRailsFast(World world, Map previous,
            CallbackInfoReturnable<Map> cir) {
        Map fast = WebCtcV121Helper.collectCurrentRailsFast(world, previous);
        if (fast != null) {
            cir.setReturnValue(fast);
        }
    }

    @SuppressWarnings("rawtypes")
    @Inject(method = "collectCurrentSignals", at = @At("HEAD"), cancellable = true, require = 0)
    private static void crosstie$collectCurrentSignalsFast(World world, Map previous,
            CallbackInfoReturnable<Map> cir) {
        Map fast = WebCtcV121Helper.collectCurrentSignalsFast(world, previous);
        if (fast != null) {
            cir.setReturnValue(fast);
        }
    }
}
