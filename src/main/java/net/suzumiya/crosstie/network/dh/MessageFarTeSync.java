package net.suzumiya.crosstie.network.dh;

import cpw.mods.fml.common.network.ByteBufUtils;
import cpw.mods.fml.common.network.simpleimpl.IMessage;
import io.netty.buffer.ByteBuf;
import net.minecraft.nbt.NBTTagCompound;

import java.util.ArrayList;
import java.util.List;

/**
 * サーバーからクライアントへ、DH 遠景プロキシ描画用の RTM TileEntity 記述子を
 * チャンク単位で同期するパケット。
 */
public class MessageFarTeSync implements IMessage {

    public static final byte KIND_MACHINE = 0;
    public static final byte KIND_ORNAMENT = 1;
    public static final byte KIND_SIGNAL = 2;
    public static final byte KIND_CONNECTOR = 3;
    public static final byte KIND_RAIL = 4;
    public static final byte KIND_SIGNBOARD = 5;
    public static final byte KIND_RAILROAD_SIGN = 6;
    public static final byte KIND_FLAG = 7;
    public static final byte KIND_CONVERTER = 8;
    public static final byte KIND_PAINT = 9;

    public static final class FarTeDescriptor {
        public final byte kind;
        public final int x;
        public final int y;
        public final int z;
        public final int meta;
        public final String modelName;
        public final float offsetX;
        public final float offsetY;
        public final float offsetZ;
        public final float yaw;
        public final float pitch;
        public final float roll;
        public final float scale;
        public final NBTTagCompound railNbt;

        public FarTeDescriptor(byte kind, int x, int y, int z, int meta, String modelName,
                               float offsetX, float offsetY, float offsetZ,
                               float yaw, float pitch, float roll, float scale,
                               NBTTagCompound railNbt) {
            this.kind = kind;
            this.x = x;
            this.y = y;
            this.z = z;
            this.meta = meta;
            this.modelName = modelName != null ? modelName : "";
            this.offsetX = offsetX;
            this.offsetY = offsetY;
            this.offsetZ = offsetZ;
            this.yaw = yaw;
            this.pitch = pitch;
            this.roll = roll;
            this.scale = scale;
            this.railNbt = railNbt;
        }
    }

    public int dimId;
    public int chunkX;
    public int chunkZ;
    public List<FarTeDescriptor> entries = new ArrayList<FarTeDescriptor>();

    public MessageFarTeSync() {
    }

    public MessageFarTeSync(int dimId, int chunkX, int chunkZ, List<FarTeDescriptor> entries) {
        this.dimId = dimId;
        this.chunkX = chunkX;
        this.chunkZ = chunkZ;
        this.entries = entries != null ? entries : new ArrayList<FarTeDescriptor>();
    }

    @Override
    public void fromBytes(ByteBuf buf) {
        this.dimId = buf.readInt();
        this.chunkX = buf.readInt();
        this.chunkZ = buf.readInt();
        int count = buf.readInt();
        this.entries = new ArrayList<FarTeDescriptor>(Math.max(count, 0));
        for (int i = 0; i < count; i++) {
            byte kind = buf.readByte();
            int x = buf.readInt();
            int y = buf.readInt();
            int z = buf.readInt();
            int meta = buf.readShort();
            String modelName = ByteBufUtils.readUTF8String(buf);
            float ox = buf.readFloat();
            float oy = buf.readFloat();
            float oz = buf.readFloat();
            float yaw = buf.readFloat();
            float pitch = buf.readFloat();
            float roll = buf.readFloat();
            float scale = buf.readFloat();
            NBTTagCompound railNbt = null;
            if (buf.readBoolean()) {
                railNbt = ByteBufUtils.readTag(buf);
            }
            this.entries.add(new FarTeDescriptor(kind, x, y, z, meta, modelName,
                    ox, oy, oz, yaw, pitch, roll, scale, railNbt));
        }
    }

    @Override
    public void toBytes(ByteBuf buf) {
        buf.writeInt(this.dimId);
        buf.writeInt(this.chunkX);
        buf.writeInt(this.chunkZ);
        int count = this.entries != null ? this.entries.size() : 0;
        buf.writeInt(count);
        for (int i = 0; i < count; i++) {
            FarTeDescriptor d = this.entries.get(i);
            buf.writeByte(d.kind);
            buf.writeInt(d.x);
            buf.writeInt(d.y);
            buf.writeInt(d.z);
            buf.writeShort(d.meta);
            ByteBufUtils.writeUTF8String(buf, d.modelName);
            buf.writeFloat(d.offsetX);
            buf.writeFloat(d.offsetY);
            buf.writeFloat(d.offsetZ);
            buf.writeFloat(d.yaw);
            buf.writeFloat(d.pitch);
            buf.writeFloat(d.roll);
            buf.writeFloat(d.scale);
            if (d.railNbt != null) {
                buf.writeBoolean(true);
                ByteBufUtils.writeTag(buf, d.railNbt);
            } else {
                buf.writeBoolean(false);
            }
        }
    }
}
