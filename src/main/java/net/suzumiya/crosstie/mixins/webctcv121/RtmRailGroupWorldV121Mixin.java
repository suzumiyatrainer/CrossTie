package net.suzumiya.crosstie.mixins.webctcv121;

import net.minecraft.world.World;
import net.suzumiya.crosstie.utils.WebCtcV121Helper;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Set;

/**
 * E-2: WebCTC 1.2.1+ {@code org.webctc.adapter.rtm.RtmRailGroupWorld#isOccupiedInWorld} の
 * 全 TE 線形走査を {@code world.getTileEntity(x, y, z)} の O(|positions|) 直接参照へ置換する Mixin。
 */
@Mixin(targets = "org.webctc.adapter.rtm.RtmRailGroupWorld", remap = false)
public abstract class RtmRailGroupWorldV121Mixin {

    @Shadow
    private World getWorld() {
        return null;
    }

    @SuppressWarnings("rawtypes")
    @Inject(method = "isOccupiedInWorld", at = @At("HEAD"), cancellable = true, require = 0)
    private void crosstie$isOccupiedInWorldFast(Set positions, CallbackInfoReturnable<Boolean> cir) {
        Boolean fast = WebCtcV121Helper.isOccupiedInWorldFast(this.getWorld(), positions);
        if (fast != null) {
            cir.setReturnValue(fast);
        }
    }
}
