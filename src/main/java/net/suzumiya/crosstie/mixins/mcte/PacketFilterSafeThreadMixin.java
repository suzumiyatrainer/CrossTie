package net.suzumiya.crosstie.mixins.mcte;

import cpw.mods.fml.common.network.simpleimpl.IMessage;
import cpw.mods.fml.common.network.simpleimpl.MessageContext;
import jp.ngt.mcte.editor.filter.FilterManager;
import jp.ngt.mcte.network.PacketFilter;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.world.World;
import net.suzumiya.crosstie.server.SafeMcteQueue;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * {@link PacketFilter} の処理を必ずサーバースレッド上で実行し、
 * 大規模フィルター操作時の進捗コンテキストを紐づける。
 */
@Mixin(value = PacketFilter.class, remap = false)
public abstract class PacketFilterSafeThreadMixin {

    @Shadow
    private String playerName;
    @Shadow
    private String filterName;
    @Shadow
    private String cfgData;
    @Shadow
    private String script;

    @Unique
    private static final ThreadLocal<Boolean> CROSSTIE_DISPATCHED = new ThreadLocal<Boolean>();

    @Inject(method = "onMessage(Ljp/ngt/mcte/network/PacketFilter;Lcpw/mods/fml/common/network/simpleimpl/MessageContext;)Lcpw/mods/fml/common/network/simpleimpl/IMessage;",
            at = @At("HEAD"), cancellable = true, remap = false)
    private void crosstie$dispatchToServerThread(
            PacketFilter message, MessageContext ctx, CallbackInfoReturnable<IMessage> cir) {
        if (Boolean.TRUE.equals(CROSSTIE_DISPATCHED.get())) {
            return;
        }
        if (message == null || ctx == null || ctx.getServerHandler() == null) {
            return;
        }

        final EntityPlayerMP sender = ctx.getServerHandler().playerEntity;
        if (sender == null) {
            return;
        }

        final PacketFilterSafeThreadMixin msgAccessor = (PacketFilterSafeThreadMixin) (Object) message;
        final String pName = msgAccessor.playerName;
        final String fName = msgAccessor.filterName;
        final String cData = msgAccessor.cfgData;
        final String scr = msgAccessor.script;

        if (!SafeMcteQueue.INSTANCE.isOnServerThread()) {
            SafeMcteQueue.INSTANCE.runOnServerThread(new Runnable() {
                @Override
                public void run() {
                    crosstie$executeFilter(sender, pName, fName, cData, scr);
                }
            });
            cir.setReturnValue(null);
            return;
        }

        crosstie$executeFilter(sender, pName, fName, cData, scr);
        cir.setReturnValue(null);
    }

    @Unique
    private static void crosstie$executeFilter(
            EntityPlayerMP sender, String playerName, String filterName, String cfgData, String script) {
        World world = sender.worldObj;
        EntityPlayer player = (world != null && playerName != null) ? world.getPlayerEntityByName(playerName) : sender;
        if (player == null) {
            player = sender;
        }
        SafeMcteQueue.beginBatch(player, filterName);
        CROSSTIE_DISPATCHED.set(Boolean.TRUE);
        try {
            FilterManager.INSTANCE.execFilter(player, filterName, cfgData, script);
        } finally {
            CROSSTIE_DISPATCHED.remove();
            SafeMcteQueue.endBatch();
        }
    }
}
