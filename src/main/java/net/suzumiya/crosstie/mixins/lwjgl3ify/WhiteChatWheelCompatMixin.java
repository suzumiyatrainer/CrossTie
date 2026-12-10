package net.suzumiya.crosstie.mixins.lwjgl3ify;

import org.lwjglx.input.Mouse;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Uses lwjgl3ify's current SDL wheel event for White-Chat's chat-history scrolling. */
@Mixin(targets = "dev.whitejpn.wechat.ChatBridge", remap = false)
public abstract class WhiteChatWheelCompatMixin {

    @Inject(method = "wheelDelta()I", at = @At("HEAD"), cancellable = true, remap = false)
    private static void crosstie$readLwjgl3ifyWheelEvent(CallbackInfoReturnable<Integer> cir) {
        cir.setReturnValue(Mouse.getEventDWheel());
    }
}
