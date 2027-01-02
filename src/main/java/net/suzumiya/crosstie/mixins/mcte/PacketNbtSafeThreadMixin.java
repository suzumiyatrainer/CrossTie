package net.suzumiya.crosstie.mixins.mcte;

import cpw.mods.fml.common.network.simpleimpl.IMessage;
import cpw.mods.fml.common.network.simpleimpl.MessageContext;
import jp.ngt.mcte.network.PacketNBT;
import net.suzumiya.crosstie.server.SafeMcteQueue;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * {@link PacketNBT}（MCTE NGTO インポート時のサーバー反映）を必ずサーバースレッド上で実行し、
 * Netty スレッド競合によって 1 回目のインポートが反映されない不具合を防ぐ共通 Mixin。
 */
@Mixin(value = PacketNBT.class, remap = false)
public abstract class PacketNbtSafeThreadMixin {

    @Shadow
    public abstract IMessage onMessage(PacketNBT message, MessageContext ctx);

    @Unique
    private static final ThreadLocal<Boolean> CROSSTIE_NBT_DISPATCHED = new ThreadLocal<Boolean>();

    @Inject(method = "onMessage(Ljp/ngt/mcte/network/PacketNBT;Lcpw/mods/fml/common/network/simpleimpl/MessageContext;)Lcpw/mods/fml/common/network/simpleimpl/IMessage;",
            at = @At("HEAD"), cancellable = true, remap = false)
    private void crosstie$dispatchNbtToServerThread(
            final PacketNBT message, final MessageContext ctx, CallbackInfoReturnable<IMessage> cir) {
        if (Boolean.TRUE.equals(CROSSTIE_NBT_DISPATCHED.get())) {
            return;
        }
        if (message == null || ctx == null || ctx.getServerHandler() == null) {
            return;
        }
        if (!SafeMcteQueue.INSTANCE.isOnServerThread()) {
            final PacketNBT self = (PacketNBT) (Object) this;
            SafeMcteQueue.INSTANCE.runOnServerThread(new Runnable() {
                @Override
                public void run() {
                    CROSSTIE_NBT_DISPATCHED.set(Boolean.TRUE);
                    try {
                        self.onMessage(message, ctx);
                    } finally {
                        CROSSTIE_NBT_DISPATCHED.remove();
                    }
                }
            });
            cir.setReturnValue(null);
        }
    }
}
