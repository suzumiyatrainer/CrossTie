package net.suzumiya.crosstie.network.dh;

import cpw.mods.fml.common.network.ByteBufUtils;
import cpw.mods.fml.common.network.simpleimpl.IMessage;
import io.netty.buffer.ByteBuf;
import net.minecraft.nbt.NBTTagCompound;

import java.util.ArrayList;
import java.util.List;

/**
 * サーバーからクライアントへ、DH 遠景エンティティの走行（3tick 同位相バッチ）・状態・
 * ResourceState (DataMap)・編成・光量差分を極軽量に送信するパケット（両サイド共通 DTO）。
 */
public class MessageFarEntityDelta implements IMessage {

    public static final int DELTA_POSE = 1;
    public static final int DELTA_TRAIN_STATE = 2;
    public static final int DELTA_FORMATION = 4;
    public static final int DELTA_MODEL = 8;
    public static final int DELTA_STATE_NBT = 16;
    public static final int DELTA_LIGHT = 32;
    public static final int DELTA_BOGIE_ROT = 64;
    public static final int DELTA_ARTILLERY = 128;

    public static final class EntityDelta {
        public int entityId;
        public byte mask;
        public double x;
        public double y;
        public double z;
        public float yaw;
        public float pitch;
        public float roll;
        public float speed;

        public byte[] trainState;
        public byte cabDir;

        public long formationId;
        public byte entryId;
        public byte entryDir;
        public short formationSize;

        public String modelName;
        public NBTTagCompound stateNbt;
        public byte packedLight;

        public short bogie0Yaw;
        public short bogie0Pitch;
        public short bogie0Roll;
        public short bogie1Yaw;
        public short bogie1Pitch;
        public short bogie1Roll;

        public float barrelYaw;
        public float barrelPitch;
    }

    public static short packAngle(float deg) {
        float wrapped = deg % 360.0F;
        if (wrapped >= 180.0F) {
            wrapped -= 360.0F;
        } else if (wrapped < -180.0F) {
            wrapped += 360.0F;
        }
        int v = Math.round(wrapped * (32767.0F / 180.0F));
        if (v > 32767) v = 32767;
        if (v < -32767) v = -32767;
        return (short) v;
    }

    public static float unpackAngle(short packed) {
        return ((float) packed) * (180.0F / 32767.0F);
    }

    public int dimId;
    public List<EntityDelta> entries = new ArrayList<EntityDelta>();

    public MessageFarEntityDelta() {
    }

    public MessageFarEntityDelta(int dimId) {
        this.dimId = dimId;
    }

    @Override
    public void fromBytes(ByteBuf buf) {
        this.dimId = buf.readInt();
        int count = buf.readUnsignedShort();
        this.entries = new ArrayList<EntityDelta>(count);
        for (int i = 0; i < count; i++) {
            EntityDelta d = new EntityDelta();
            d.entityId = buf.readInt();
            d.mask = buf.readByte();
            int m = d.mask & 0xFF;

            if ((m & DELTA_POSE) != 0) {
                d.x = buf.readDouble();
                d.y = buf.readDouble();
                d.z = buf.readDouble();
                d.yaw = unpackAngle(buf.readShort());
                d.pitch = unpackAngle(buf.readShort());
                d.roll = unpackAngle(buf.readShort());
                d.speed = buf.readFloat();
            }
            if ((m & DELTA_TRAIN_STATE) != 0) {
                d.trainState = new byte[16];
                buf.readBytes(d.trainState);
                d.cabDir = buf.readByte();
            }
            if ((m & DELTA_FORMATION) != 0) {
                d.formationId = buf.readLong();
                d.entryId = buf.readByte();
                d.entryDir = buf.readByte();
                d.formationSize = buf.readShort();
            }
            if ((m & DELTA_MODEL) != 0) {
                d.modelName = ByteBufUtils.readUTF8String(buf);
            }
            if ((m & DELTA_STATE_NBT) != 0) {
                d.stateNbt = ByteBufUtils.readTag(buf);
            }
            if ((m & DELTA_LIGHT) != 0) {
                d.packedLight = buf.readByte();
            }
            if ((m & DELTA_BOGIE_ROT) != 0) {
                d.bogie0Yaw = buf.readShort();
                d.bogie0Pitch = buf.readShort();
                d.bogie0Roll = buf.readShort();
                d.bogie1Yaw = buf.readShort();
                d.bogie1Pitch = buf.readShort();
                d.bogie1Roll = buf.readShort();
            }
            if ((m & DELTA_ARTILLERY) != 0) {
                d.barrelYaw = buf.readFloat();
                d.barrelPitch = buf.readFloat();
            }
            this.entries.add(d);
        }
    }

    @Override
    public void toBytes(ByteBuf buf) {
        buf.writeInt(this.dimId);
        int count = (this.entries != null) ? Math.min(this.entries.size(), 65535) : 0;
        buf.writeShort(count);
        for (int i = 0; i < count; i++) {
            EntityDelta d = this.entries.get(i);
            buf.writeInt(d.entityId);
            buf.writeByte(d.mask);
            int m = d.mask & 0xFF;

            if ((m & DELTA_POSE) != 0) {
                buf.writeDouble(d.x);
                buf.writeDouble(d.y);
                buf.writeDouble(d.z);
                buf.writeShort(packAngle(d.yaw));
                buf.writeShort(packAngle(d.pitch));
                buf.writeShort(packAngle(d.roll));
                buf.writeFloat(d.speed);
            }
            if ((m & DELTA_TRAIN_STATE) != 0) {
                byte[] st = d.trainState;
                if (st == null || st.length < 16) {
                    byte[] padded = new byte[16];
                    if (st != null) {
                        System.arraycopy(st, 0, padded, 0, st.length);
                    }
                    buf.writeBytes(padded);
                } else {
                    buf.writeBytes(st, 0, 16);
                }
                buf.writeByte(d.cabDir);
            }
            if ((m & DELTA_FORMATION) != 0) {
                buf.writeLong(d.formationId);
                buf.writeByte(d.entryId);
                buf.writeByte(d.entryDir);
                buf.writeShort(d.formationSize);
            }
            if ((m & DELTA_MODEL) != 0) {
                ByteBufUtils.writeUTF8String(buf, d.modelName != null ? d.modelName : "");
            }
            if ((m & DELTA_STATE_NBT) != 0) {
                ByteBufUtils.writeTag(buf, d.stateNbt != null ? d.stateNbt : new NBTTagCompound());
            }
            if ((m & DELTA_LIGHT) != 0) {
                buf.writeByte(d.packedLight);
            }
            if ((m & DELTA_BOGIE_ROT) != 0) {
                buf.writeShort(d.bogie0Yaw);
                buf.writeShort(d.bogie0Pitch);
                buf.writeShort(d.bogie0Roll);
                buf.writeShort(d.bogie1Yaw);
                buf.writeShort(d.bogie1Pitch);
                buf.writeShort(d.bogie1Roll);
            }
            if ((m & DELTA_ARTILLERY) != 0) {
                buf.writeFloat(d.barrelYaw);
                buf.writeFloat(d.barrelPitch);
            }
        }
    }
}
