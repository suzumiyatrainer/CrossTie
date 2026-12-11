package net.suzumiya.crosstie.network.dh;

import cpw.mods.fml.common.network.simpleimpl.IMessage;
import cpw.mods.fml.common.network.simpleimpl.IMessageHandler;
import cpw.mods.fml.common.network.simpleimpl.MessageContext;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import net.minecraft.client.Minecraft;
import net.suzumiya.crosstie.client.dh.DhRtmProxyRenderer;

/**
 * {@link MessageFarTeSync} のクライアント側ハンドラ。
 */
public class MessageFarTeSyncHandler implements IMessageHandler<MessageFarTeSync, IMessage> {

    @Override
    @SideOnly(Side.CLIENT)
    public IMessage onMessage(final MessageFarTeSync message, MessageContext ctx) {
        if (message == null) {
            return null;
        }
        Minecraft mc = Minecraft.getMinecraft();
        if (mc != null) {
            mc.func_152344_a(new Runnable() {
                @Override
                public void run() {
                    DhRtmProxyRenderer.INSTANCE.applyServerChunkDescriptors(
                            message.dimId, message.chunkX, message.chunkZ, message.entries);
                }
            });
        }
        return null;
    }
}
