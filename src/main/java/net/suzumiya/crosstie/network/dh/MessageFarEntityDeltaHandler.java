package net.suzumiya.crosstie.network.dh;

import cpw.mods.fml.common.network.simpleimpl.IMessage;
import cpw.mods.fml.common.network.simpleimpl.IMessageHandler;
import cpw.mods.fml.common.network.simpleimpl.MessageContext;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import net.minecraft.client.Minecraft;
import net.suzumiya.crosstie.client.dh.DhFarEntityManager;

/**
 * {@link MessageFarEntityDelta} のクライアント側受信ハンドラ。
 *
 * <p>専用サーバーでの {@code ClassNotFoundException} を防ぐため、
 * クラス自体は Side 非限定とし {@code onMessage} のみ {@link SideOnly}({@link Side#CLIENT}) とする。</p>
 */
public class MessageFarEntityDeltaHandler implements IMessageHandler<MessageFarEntityDelta, IMessage> {

    @Override
    @SideOnly(Side.CLIENT)
    public IMessage onMessage(final MessageFarEntityDelta message, MessageContext ctx) {
        if (message == null) {
            return null;
        }
        Minecraft mc = Minecraft.getMinecraft();
        if (mc != null) {
            mc.func_152344_a(new Runnable() {
                @Override
                public void run() {
                    DhFarEntityManager.INSTANCE.applyDeltaPacket(message);
                }
            });
        }
        return null;
    }
}
