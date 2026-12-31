package net.suzumiya.crosstie.network.dh;

import cpw.mods.fml.common.network.simpleimpl.IMessage;
import cpw.mods.fml.common.network.simpleimpl.IMessageHandler;
import cpw.mods.fml.common.network.simpleimpl.MessageContext;
import io.netty.buffer.ByteBuf;
import net.minecraft.entity.player.EntityPlayerMP;
import net.suzumiya.crosstie.server.dh.DhFarEntityTracker;

/**
 * クライアントからサーバーへ、DH 遠景エンティティ描画の Opt-in 能力・距離設定を通知するパケット。
 *
 * <p>DH 未導入または {@code isDHTrainRendererActivated == false} のプレイヤーには
 * サーバーから遠景エンティティ同期パケットを 1 バイトも送信しないために使用する。</p>
 */
public class MessageDhEntityClientCaps implements IMessage {

    public boolean enabled;
    public int effectiveRangeChunks;
    public int clientRenderDistanceChunks;
    public boolean includeVehicles;

    public MessageDhEntityClientCaps() {
    }

    public MessageDhEntityClientCaps(boolean enabled, int effectiveRangeChunks, int clientRenderDistanceChunks,
            boolean includeVehicles) {
        this.enabled = enabled;
        this.effectiveRangeChunks = effectiveRangeChunks;
        this.clientRenderDistanceChunks = clientRenderDistanceChunks;
        this.includeVehicles = includeVehicles;
    }

    @Override
    public void fromBytes(ByteBuf buf) {
        this.enabled = buf.readBoolean();
        this.effectiveRangeChunks = buf.readUnsignedShort();
        this.clientRenderDistanceChunks = buf.readUnsignedShort();
        this.includeVehicles = buf.isReadable() ? buf.readBoolean() : this.enabled;
    }

    @Override
    public void toBytes(ByteBuf buf) {
        buf.writeBoolean(this.enabled);
        buf.writeShort(Math.max(0, Math.min(this.effectiveRangeChunks, 65535)));
        buf.writeShort(Math.max(0, Math.min(this.clientRenderDistanceChunks, 65535)));
        buf.writeBoolean(this.includeVehicles);
    }

    public static class Handler implements IMessageHandler<MessageDhEntityClientCaps, IMessage> {
        @Override
        public IMessage onMessage(MessageDhEntityClientCaps message, MessageContext ctx) {
            if (message == null || ctx == null || ctx.getServerHandler() == null) {
                return null;
            }
            EntityPlayerMP player = ctx.getServerHandler().playerEntity;
            if (player != null) {
                DhFarEntityTracker.INSTANCE.updatePlayerCaps(
                        player,
                        message.enabled,
                        message.effectiveRangeChunks,
                        message.clientRenderDistanceChunks,
                        message.includeVehicles);
            }
            return null;
        }
    }
}
