package net.suzumiya.crosstie.network;

import cpw.mods.fml.common.network.simpleimpl.IMessage;
import cpw.mods.fml.common.network.simpleimpl.IMessageHandler;
import cpw.mods.fml.common.network.simpleimpl.MessageContext;
import io.netty.buffer.ByteBuf;
import net.minecraft.entity.player.EntityPlayerMP;
import net.suzumiya.crosstie.server.PipetteServerHelper;

/**
 * B-6: クライアントのホイールクリック操作からサーバーへスポイト対象を通知するパケット。
 */
public class MessagePipetteRequest implements IMessage {

    public boolean isEntity;
    public int x;
    public int y;
    public int z;
    public int entityId;
    public boolean includeOffset;

    public MessagePipetteRequest() {
    }

    public static MessagePipetteRequest forBlock(int x, int y, int z, boolean includeOffset) {
        MessagePipetteRequest msg = new MessagePipetteRequest();
        msg.isEntity = false;
        msg.x = x;
        msg.y = y;
        msg.z = z;
        msg.includeOffset = includeOffset;
        return msg;
    }

    public static MessagePipetteRequest forEntity(int entityId, boolean includeOffset) {
        MessagePipetteRequest msg = new MessagePipetteRequest();
        msg.isEntity = true;
        msg.entityId = entityId;
        msg.includeOffset = includeOffset;
        return msg;
    }

    @Override
    public void fromBytes(ByteBuf buf) {
        this.isEntity = buf.readBoolean();
        if (this.isEntity) {
            this.entityId = buf.readInt();
        } else {
            this.x = buf.readInt();
            this.y = buf.readInt();
            this.z = buf.readInt();
        }
        this.includeOffset = buf.readBoolean();
    }

    @Override
    public void toBytes(ByteBuf buf) {
        buf.writeBoolean(this.isEntity);
        if (this.isEntity) {
            buf.writeInt(this.entityId);
        } else {
            buf.writeInt(this.x);
            buf.writeInt(this.y);
            buf.writeInt(this.z);
        }
        buf.writeBoolean(this.includeOffset);
    }

    public static class Handler implements IMessageHandler<MessagePipetteRequest, IMessage> {

        @Override
        public IMessage onMessage(MessagePipetteRequest message, MessageContext ctx) {
            if (message == null || ctx == null || ctx.getServerHandler() == null) {
                return null;
            }
            EntityPlayerMP player = ctx.getServerHandler().playerEntity;
            if (player == null) {
                return null;
            }
            PipetteServerHelper.PipetteResult res = message.isEntity
                    ? PipetteServerHelper.handleEntityPipette(player, message.entityId, message.includeOffset)
                    : PipetteServerHelper.handleBlockPipette(player, message.x, message.y, message.z,
                            message.includeOffset);
            if (res == null) {
                return null;
            }
            return new MessagePipetteFeedback(res.success, res.summary);
        }
    }
}
