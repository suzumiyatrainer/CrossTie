package net.suzumiya.crosstie.network;

import cpw.mods.fml.common.network.simpleimpl.IMessage;
import cpw.mods.fml.common.network.simpleimpl.IMessageHandler;
import cpw.mods.fml.common.network.simpleimpl.MessageContext;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import io.netty.buffer.ByteBuf;
import net.minecraft.client.Minecraft;
import net.suzumiya.crosstie.client.packmanager.GuiModelPackManager;

/**
 * D-9: サーバー側 {@code /ct pm [s]} コマンド実行プレイヤーのクライアントで
 * {@link GuiModelPackManager} を開くためのパケット。
 */
public class MessageOpenPackManager implements IMessage {

    public boolean openServerView;

    public MessageOpenPackManager() {
    }

    public MessageOpenPackManager(boolean openServerView) {
        this.openServerView = openServerView;
    }

    @Override
    public void fromBytes(ByteBuf buf) {
        this.openServerView = buf.readBoolean();
    }

    @Override
    public void toBytes(ByteBuf buf) {
        buf.writeBoolean(this.openServerView);
    }

    public static class Handler implements IMessageHandler<MessageOpenPackManager, IMessage> {

        @Override
        @SideOnly(Side.CLIENT)
        public IMessage onMessage(MessageOpenPackManager message, MessageContext ctx) {
            if (message == null) {
                return null;
            }
            Minecraft mc = Minecraft.getMinecraft();
            if (mc != null) {
                mc.displayGuiScreen(new GuiModelPackManager(mc.currentScreen, message.openServerView));
            }
            return null;
        }
    }
}
