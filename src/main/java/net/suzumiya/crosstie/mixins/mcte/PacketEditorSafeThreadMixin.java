package net.suzumiya.crosstie.mixins.mcte;

import cpw.mods.fml.common.network.simpleimpl.IMessage;
import cpw.mods.fml.common.network.simpleimpl.MessageContext;
import jp.ngt.mcte.network.PacketEditor;
import net.minecraft.entity.player.EntityPlayerMP;
import net.suzumiya.crosstie.server.SafeMcteQueue;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * {@link PacketEditor} の処理を必ずサーバースレッド上で実行し、
 * 大規模編集操作時の進捗コンテキストを紐づける。
 */
@Mixin(value = PacketEditor.class, remap = false)
public abstract class PacketEditorSafeThreadMixin {

    @Shadow
    private String type;

    @Shadow
    public abstract IMessage onMessage(PacketEditor message, MessageContext ctx);

    @Unique
    private static final ThreadLocal<Boolean> CROSSTIE_DISPATCHED = new ThreadLocal<Boolean>();

    @Inject(method = "onMessage(Ljp/ngt/mcte/network/PacketEditor;Lcpw/mods/fml/common/network/simpleimpl/MessageContext;)Lcpw/mods/fml/common/network/simpleimpl/IMessage;",
            at = @At("HEAD"), cancellable = true, remap = false)
    private void crosstie$dispatchToServerThread(
            final PacketEditor message, final MessageContext ctx, CallbackInfoReturnable<IMessage> cir) {
        if (Boolean.TRUE.equals(CROSSTIE_DISPATCHED.get())) {
            return;
        }
        if (message == null || ctx == null || ctx.getServerHandler() == null) {
            return;
        }

        final EntityPlayerMP sender = ctx.getServerHandler().playerEntity;
        final String opType = ((PacketEditorSafeThreadMixin) (Object) message).type;
        final PacketEditor self = (PacketEditor) (Object) this;

        if (!SafeMcteQueue.INSTANCE.isOnServerThread()) {
            SafeMcteQueue.INSTANCE.runOnServerThread(new Runnable() {
                @Override
                public void run() {
                    crosstie$runOnServer(self, message, ctx, sender, opType);
                }
            });
            cir.setReturnValue(null);
            return;
        }

        SafeMcteQueue.beginBatch(sender, opType);
    }

    @Inject(method = "onMessage(Ljp/ngt/mcte/network/PacketEditor;Lcpw/mods/fml/common/network/simpleimpl/MessageContext;)Lcpw/mods/fml/common/network/simpleimpl/IMessage;",
            at = @At("RETURN"), remap = false)
    private void crosstie$endBatchOnReturn(
            PacketEditor message, MessageContext ctx, CallbackInfoReturnable<IMessage> cir) {
        if (!Boolean.TRUE.equals(CROSSTIE_DISPATCHED.get())) {
            SafeMcteQueue.endBatch();
        }
    }

    @Unique
    private static void crosstie$runOnServer(
            PacketEditor handler, PacketEditor message, MessageContext ctx, EntityPlayerMP sender, String opType) {
        SafeMcteQueue.beginBatch(sender, opType);
        CROSSTIE_DISPATCHED.set(Boolean.TRUE);
        try {
            handler.onMessage(message, ctx);
        } finally {
            CROSSTIE_DISPATCHED.remove();
            SafeMcteQueue.endBatch();
        }
    }
}
