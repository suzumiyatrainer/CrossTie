package net.suzumiya.crosstie.mixins.mcte;

import cpw.mods.fml.common.network.simpleimpl.IMessage;
import cpw.mods.fml.common.network.simpleimpl.MessageContext;
import jp.ngt.mcte.network.PacketMCTEKey;
import net.minecraft.entity.player.EntityPlayerMP;
import net.suzumiya.crosstie.server.SafeMcteQueue;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * {@link PacketMCTEKey} の処理（Undo等）を必ずサーバースレッド上で実行する。
 */
@Mixin(value = PacketMCTEKey.class, remap = false)
public abstract class PacketMCTEKeySafeThreadMixin {

    @Shadow
    public abstract IMessage onMessage(PacketMCTEKey message, MessageContext ctx);

    @Unique
    private static final ThreadLocal<Boolean> CROSSTIE_DISPATCHED = new ThreadLocal<Boolean>();

    @Inject(method = "onMessage(Ljp/ngt/mcte/network/PacketMCTEKey;Lcpw/mods/fml/common/network/simpleimpl/MessageContext;)Lcpw/mods/fml/common/network/simpleimpl/IMessage;",
            at = @At("HEAD"), cancellable = true, remap = false)
    private void crosstie$dispatchToServerThread(
            final PacketMCTEKey message, final MessageContext ctx, CallbackInfoReturnable<IMessage> cir) {
        if (Boolean.TRUE.equals(CROSSTIE_DISPATCHED.get())) {
            return;
        }
        if (message == null || ctx == null || ctx.getServerHandler() == null) {
            return;
        }

        final EntityPlayerMP sender = ctx.getServerHandler().playerEntity;
        final PacketMCTEKey self = (PacketMCTEKey) (Object) this;

        if (!SafeMcteQueue.INSTANCE.isOnServerThread()) {
            SafeMcteQueue.INSTANCE.runOnServerThread(new Runnable() {
                @Override
                public void run() {
                    crosstie$runOnServer(self, message, ctx, sender);
                }
            });
            cir.setReturnValue(null);
            return;
        }

        SafeMcteQueue.beginBatch(sender, "KeyAction");
    }

    @Inject(method = "onMessage(Ljp/ngt/mcte/network/PacketMCTEKey;Lcpw/mods/fml/common/network/simpleimpl/MessageContext;)Lcpw/mods/fml/common/network/simpleimpl/IMessage;",
            at = @At("RETURN"), remap = false)
    private void crosstie$endBatchOnReturn(
            PacketMCTEKey message, MessageContext ctx, CallbackInfoReturnable<IMessage> cir) {
        if (!Boolean.TRUE.equals(CROSSTIE_DISPATCHED.get())) {
            SafeMcteQueue.endBatch();
        }
    }

    @Unique
    private static void crosstie$runOnServer(
            PacketMCTEKey handler, PacketMCTEKey message, MessageContext ctx, EntityPlayerMP sender) {
        SafeMcteQueue.beginBatch(sender, "KeyAction");
        CROSSTIE_DISPATCHED.set(Boolean.TRUE);
        try {
            handler.onMessage(message, ctx);
        } finally {
            CROSSTIE_DISPATCHED.remove();
            SafeMcteQueue.endBatch();
        }
    }
}
