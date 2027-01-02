package net.suzumiya.crosstie.network;

import cpw.mods.fml.common.network.ByteBufUtils;
import cpw.mods.fml.common.network.simpleimpl.IMessage;
import cpw.mods.fml.common.network.simpleimpl.IMessageHandler;
import cpw.mods.fml.common.network.simpleimpl.MessageContext;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import io.netty.buffer.ByteBuf;
import net.suzumiya.crosstie.client.PipetteClientHandler;

/**
 * B-6: スポイト結果をクライアントへ返す通知パケット。
 */
public class MessagePipetteFeedback implements IMessage {

    public boolean success;
    public String summary = "";

    public MessagePipetteFeedback() {
    }

    public MessagePipetteFeedback(boolean success, String summary) {
        this.success = success;
        this.summary = summary != null ? summary : "";
    }

    @Override
    public void fromBytes(ByteBuf buf) {
        this.success = buf.readBoolean();
        this.summary = ByteBufUtils.readUTF8String(buf);
    }

    @Override
    public void toBytes(ByteBuf buf) {
        buf.writeBoolean(this.success);
        ByteBufUtils.writeUTF8String(buf, this.summary);
    }

    public static class Handler implements IMessageHandler<MessagePipetteFeedback, IMessage> {

        @Override
        @SideOnly(Side.CLIENT)
        public IMessage onMessage(MessagePipetteFeedback message, MessageContext ctx) {
            if (message != null) {
                PipetteClientHandler.showFeedback(message.success, message.summary);
            }
            return null;
        }
    }
}
