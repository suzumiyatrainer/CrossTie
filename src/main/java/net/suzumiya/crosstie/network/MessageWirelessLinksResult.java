package net.suzumiya.crosstie.network;

import cpw.mods.fml.common.network.simpleimpl.IMessage;
import cpw.mods.fml.common.network.simpleimpl.IMessageHandler;
import cpw.mods.fml.common.network.simpleimpl.MessageContext;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import io.netty.buffer.ByteBuf;
import net.suzumiya.crosstie.client.wiring.WiringGraphCollector;

/**
 * サーバーからクライアントへ同一チャンネルの {@code TileEntitySC_Wireless} 座標一覧を返すパケット（B-7）。
 */
public class MessageWirelessLinksResult implements IMessage {

    public int dimId;
    public int channel;
    public int[] coords = new int[0];

    public MessageWirelessLinksResult() {
    }

    public MessageWirelessLinksResult(int dimId, int channel, int[] coords) {
        this.dimId = dimId;
        this.channel = channel;
        this.coords = coords != null ? coords : new int[0];
    }

    @Override
    public void fromBytes(ByteBuf buf) {
        this.dimId = buf.readInt();
        this.channel = buf.readInt();
        int count = Math.max(0, Math.min(128, buf.readInt()));
        this.coords = new int[count * 3];
        for (int i = 0; i < this.coords.length; i++) {
            this.coords[i] = buf.readInt();
        }
    }

    @Override
    public void toBytes(ByteBuf buf) {
        buf.writeInt(this.dimId);
        buf.writeInt(this.channel);
        int count = this.coords != null ? (this.coords.length / 3) : 0;
        buf.writeInt(count);
        for (int i = 0; i < count * 3; i++) {
            buf.writeInt(this.coords[i]);
        }
    }

    public static class Handler implements IMessageHandler<MessageWirelessLinksResult, IMessage> {

        @Override
        @SideOnly(Side.CLIENT)
        public IMessage onMessage(MessageWirelessLinksResult message, MessageContext ctx) {
            if (message != null) {
                WiringGraphCollector.acceptServerWirelessLinks(message.dimId, message.channel, message.coords);
            }
            return null;
        }
    }
}
