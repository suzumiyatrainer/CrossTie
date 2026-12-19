package net.suzumiya.crosstie.network.dh;

import cpw.mods.fml.common.network.simpleimpl.IMessage;
import cpw.mods.fml.common.network.simpleimpl.IMessageHandler;
import cpw.mods.fml.common.network.simpleimpl.MessageContext;
import io.netty.buffer.ByteBuf;
import net.minecraft.entity.player.EntityPlayerMP;
import net.suzumiya.crosstie.client.dh.DhWorldReadSetHook;
import net.suzumiya.crosstie.dh.DhPersistentCacheIO;
import net.suzumiya.crosstie.server.dh.FarTeIndex;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;

/**
 * クライアントからサーバーへ、初回ロード時に自動記録した動的 JS TE の Read-Set（参照座標群）を
 * RLE 圧縮形式で 1 回だけ登録するパケット。
 */
public class MessageRegisterReadSet implements IMessage {

    public int dimId;
    public int teX;
    public int teY;
    public int teZ;
    public long[] coords;

    public MessageRegisterReadSet() {
    }

    public MessageRegisterReadSet(int dimId, int teX, int teY, int teZ, long[] coords) {
        this.dimId = dimId;
        this.teX = teX;
        this.teY = teY;
        this.teZ = teZ;
        this.coords = coords;
    }

    @Override
    public void fromBytes(ByteBuf buf) {
        this.dimId = buf.readInt();
        this.teX = buf.readInt();
        this.teY = buf.readUnsignedByte();
        this.teZ = buf.readInt();
        int len = buf.readUnsignedShort();
        if (len <= 0 || len > 2048) {
            this.coords = new long[0];
            return;
        }
        byte[] rle = new byte[len];
        buf.readBytes(rle);
        try {
            this.coords = DhPersistentCacheIO.readReadSetRle(
                    new DataInputStream(new ByteArrayInputStream(rle)), this.teX, this.teY, this.teZ);
        } catch (Throwable ignored) {
            this.coords = new long[0];
        }
    }

    @Override
    public void toBytes(ByteBuf buf) {
        buf.writeInt(this.dimId);
        buf.writeInt(this.teX);
        buf.writeByte(this.teY & 0xFF);
        buf.writeInt(this.teZ);
        try {
            ByteArrayOutputStream baos = new ByteArrayOutputStream(32);
            DataOutputStream dos = new DataOutputStream(baos);
            DhPersistentCacheIO.writeReadSetRle(dos, this.teX, this.teY, this.teZ, this.coords);
            dos.flush();
            byte[] rle = baos.toByteArray();
            if (rle.length > 2048) {
                buf.writeShort(0);
            } else {
                buf.writeShort(rle.length);
                buf.writeBytes(rle);
            }
        } catch (Throwable ignored) {
            buf.writeShort(0);
        }
    }

    public static class Handler implements IMessageHandler<MessageRegisterReadSet, IMessage> {
        @Override
        public IMessage onMessage(MessageRegisterReadSet message, MessageContext ctx) {
            if (message == null || message.coords == null || message.coords.length == 0) {
                return null;
            }
            if (message.coords.length > DhWorldReadSetHook.MAX_READ_SET_COORDS) {
                return null;
            }
            EntityPlayerMP player = ctx.getServerHandler() != null ? ctx.getServerHandler().playerEntity : null;
            if (player != null && player.worldObj != null && player.worldObj.provider != null
                    && player.worldObj.provider.dimensionId == message.dimId) {
                FarTeIndex.INSTANCE.registerReadSet(message.dimId, message.teX, message.teY, message.teZ, message.coords);
            }
            return null;
        }
    }
}
