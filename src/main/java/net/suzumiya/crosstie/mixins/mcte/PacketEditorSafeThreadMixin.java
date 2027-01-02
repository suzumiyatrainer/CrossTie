package net.suzumiya.crosstie.mixins.mcte;

import cpw.mods.fml.common.network.simpleimpl.IMessage;
import cpw.mods.fml.common.network.simpleimpl.MessageContext;
import jp.ngt.mcte.MCTE;
import jp.ngt.mcte.editor.Editor;
import jp.ngt.mcte.editor.EditorManager;
import jp.ngt.mcte.network.PacketEditor;
import jp.ngt.mcte.network.PacketExportData;
import jp.ngt.ngtlib.block.NGTObject;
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
    private String playerName;

    @Shadow
    private String type;

    @Shadow
    private int[] start;

    @Shadow
    private int[] end;

    @Shadow
    private int[] clone;

    @Shadow
    public abstract IMessage onMessage(PacketEditor message, MessageContext ctx);

    @Unique
    private static final ThreadLocal<Boolean> CROSSTIE_DISPATCHED = new ThreadLocal<Boolean>();

    @Inject(method = "onMessage(Ljp/ngt/mcte/network/PacketEditor;Lcpw/mods/fml/common/network/simpleimpl/MessageContext;)Lcpw/mods/fml/common/network/simpleimpl/IMessage;",
            at = @At("HEAD"), cancellable = true, remap = false)
    private void crosstie$dispatchToServerThread(
            final PacketEditor message, final MessageContext ctx, CallbackInfoReturnable<IMessage> cir) {
        if (message == null || ctx == null || ctx.getServerHandler() == null) {
            return;
        }
        final EntityPlayerMP sender = ctx.getServerHandler().playerEntity;
        final String opType = ((PacketEditorSafeThreadMixin) (Object) message).type;

        if (Boolean.TRUE.equals(CROSSTIE_DISPATCHED.get())) {
            if (crosstie$handleExportWithSpaces(message, sender, opType)) {
                cir.setReturnValue(null);
            }
            return;
        }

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

        if (crosstie$handleExportWithSpaces(message, sender, opType)) {
            cir.setReturnValue(null);
            return;
        }

        SafeMcteQueue.beginBatch(sender, opType);
    }

    @Unique
    private static boolean crosstie$handleExportWithSpaces(PacketEditor message, EntityPlayerMP sender, String opType) {
        // export <path> は元の PacketEditor が split(" ") で分割するため、
        // パスに半角スペースを含むと保存先が破損する。ここで安全にフルパス処理を行う。
        if (opType == null || !opType.startsWith("export ")) {
            return false;
        }
        String exportPath = opType.substring("export ".length()).trim();
        PacketEditorSafeThreadMixin msg = (PacketEditorSafeThreadMixin) (Object) message;
        Editor editor = EditorManager.INSTANCE.getEditor(msg.playerName);
        if (editor != null && !exportPath.isEmpty()) {
            editor.getEntity().setPos(true, msg.start[0], msg.start[1], msg.start[2]);
            editor.getEntity().setPos(false, msg.end[0], msg.end[1], msg.end[2]);
            editor.getEntity().setCloneBox(msg.clone[0], msg.clone[1], msg.clone[2], msg.clone[3]);
            NGTObject ngto = editor.copy(editor.getSelectBox(), "").convertNGTO();
            if (ngto != null) {
                MCTE.NETWORK_WRAPPER.sendTo(new PacketExportData(exportPath, ngto), sender);
            }
        }
        return true;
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
