package net.suzumiya.crosstie.network.dh;

import cpw.mods.fml.common.network.ByteBufUtils;
import cpw.mods.fml.common.network.simpleimpl.IMessage;
import io.netty.buffer.ByteBuf;
import net.minecraft.nbt.NBTTagCompound;

import java.util.ArrayList;
import java.util.List;

/**
 * サーバーからクライアントへ、DH 遠景エンティティ描画用の初回 FULL 記述子（自動分割対応）
 * および撤去・消滅 ID リストを同期するパケット（両サイド共通 DTO）。
 */
public class MessageFarEntitySync implements IMessage {

    public static final byte KIND_TRAIN = 0;
    public static final byte KIND_FREIGHT_CAR = 1;
    public static final byte KIND_TANKER = 2;
    public static final byte KIND_CAR = 3;
    public static final byte KIND_SHIP = 4;
    public static final byte KIND_PLANE = 5;
    public static final byte KIND_CONTAINER = 6;
    public static final byte KIND_ARTILLERY = 7;
    public static final byte KIND_TIE = 8;
    public static final byte KIND_BUMPING_POST = 9;
    public static final byte KIND_ATC = 10;
    public static final byte KIND_TRAIN_DETECTOR = 11;
    public static final byte KIND_TRANSPONDER = 12;

    public static final int FLAG_HAS_TRAIN = 1;
    public static final int FLAG_HAS_CARGO = 2;
    public static final int FLAG_HAS_STATE_NBT = 4;
    public static final int FLAG_FROM_MCA = 8;
    public static final int FLAG_INDEPENDENT = 16;
    public static final int FLAG_HAS_ARTILLERY = 32;

    public static boolean isTrainKind(byte kind) {
        return kind >= KIND_TRAIN && kind <= KIND_TANKER;
    }

    public static boolean isVehicleKind(byte kind) {
        return kind >= KIND_CAR && kind <= KIND_PLANE;
    }

    public static boolean isCargoKind(byte kind) {
        return kind >= KIND_CONTAINER && kind <= KIND_TIE;
    }

    public static boolean isInstalledKind(byte kind) {
        return kind >= KIND_BUMPING_POST && kind <= KIND_TRANSPONDER;
    }

    public static final class EntityDescriptor {
        public int entityId;
        public long uuidMost;
        public long uuidLeast;
        public byte kind;
        public byte flags;
        public String modelName = "";
        public double x;
        public double y;
        public double z;
        public float yaw;
        public float pitch;
        public float roll;
        public float speed;
        public byte packedLight;

        // Train-specific
        public byte[] trainState;
        public byte cabDir;
        public long formationId;
        public byte entryId;
        public byte entryDir;
        public short formationSize;
        public float bogie0Yaw;
        public float bogie0Pitch;
        public float bogie0Roll;
        public float bogie1Yaw;
        public float bogie1Pitch;
        public float bogie1Roll;

        // Cargo-specific
        public int parentEntityId;
        public float partX;
        public float partY;
        public float partZ;
        public byte cargoId;
        public float barrelYaw;
        public float barrelPitch;

        // ResourceState NBT (DataMap / Color / Name)
        public NBTTagCompound stateNbt;
    }

    public int dimId;
    public List<EntityDescriptor> adds = new ArrayList<EntityDescriptor>();
    public List<Integer> removes = new ArrayList<Integer>();

    public MessageFarEntitySync() {
    }

    public MessageFarEntitySync(int dimId) {
        this.dimId = dimId;
    }

    @Override
    public void fromBytes(ByteBuf buf) {
        this.dimId = buf.readInt();

        int addCount = buf.readUnsignedShort();
        this.adds = new ArrayList<EntityDescriptor>(addCount);
        for (int i = 0; i < addCount; i++) {
            EntityDescriptor d = new EntityDescriptor();
            d.entityId = buf.readInt();
            d.uuidMost = buf.readLong();
            d.uuidLeast = buf.readLong();
            d.kind = buf.readByte();
            d.flags = buf.readByte();
            d.modelName = ByteBufUtils.readUTF8String(buf);
            d.x = buf.readDouble();
            d.y = buf.readDouble();
            d.z = buf.readDouble();
            d.yaw = buf.readFloat();
            d.pitch = buf.readFloat();
            d.roll = buf.readFloat();
            d.speed = buf.readFloat();
            d.packedLight = buf.readByte();

            int f = d.flags & 0xFF;
            if ((f & FLAG_HAS_TRAIN) != 0) {
                d.trainState = new byte[16];
                buf.readBytes(d.trainState);
                d.cabDir = buf.readByte();
                d.formationId = buf.readLong();
                d.entryId = buf.readByte();
                d.entryDir = buf.readByte();
                d.formationSize = buf.readShort();
                d.bogie0Yaw = buf.readFloat();
                d.bogie0Pitch = buf.readFloat();
                d.bogie0Roll = buf.readFloat();
                d.bogie1Yaw = buf.readFloat();
                d.bogie1Pitch = buf.readFloat();
                d.bogie1Roll = buf.readFloat();
            }
            if ((f & FLAG_HAS_CARGO) != 0) {
                d.parentEntityId = buf.readInt();
                d.partX = buf.readFloat();
                d.partY = buf.readFloat();
                d.partZ = buf.readFloat();
                d.cargoId = buf.readByte();
            }
            if ((f & FLAG_HAS_ARTILLERY) != 0) {
                d.barrelYaw = buf.readFloat();
                d.barrelPitch = buf.readFloat();
            }
            if ((f & FLAG_HAS_STATE_NBT) != 0) {
                d.stateNbt = ByteBufUtils.readTag(buf);
            }
            this.adds.add(d);
        }

        int remCount = buf.readUnsignedShort();
        this.removes = new ArrayList<Integer>(remCount);
        for (int i = 0; i < remCount; i++) {
            this.removes.add(Integer.valueOf(buf.readInt()));
        }
    }

    @Override
    public void toBytes(ByteBuf buf) {
        buf.writeInt(this.dimId);

        int addCount = (this.adds != null) ? Math.min(this.adds.size(), 65535) : 0;
        buf.writeShort(addCount);
        for (int i = 0; i < addCount; i++) {
            EntityDescriptor d = this.adds.get(i);
            buf.writeInt(d.entityId);
            buf.writeLong(d.uuidMost);
            buf.writeLong(d.uuidLeast);
            buf.writeByte(d.kind);
            buf.writeByte(d.flags);
            ByteBufUtils.writeUTF8String(buf, d.modelName != null ? d.modelName : "");
            buf.writeDouble(d.x);
            buf.writeDouble(d.y);
            buf.writeDouble(d.z);
            buf.writeFloat(d.yaw);
            buf.writeFloat(d.pitch);
            buf.writeFloat(d.roll);
            buf.writeFloat(d.speed);
            buf.writeByte(d.packedLight);

            int f = d.flags & 0xFF;
            if ((f & FLAG_HAS_TRAIN) != 0) {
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
                buf.writeLong(d.formationId);
                buf.writeByte(d.entryId);
                buf.writeByte(d.entryDir);
                buf.writeShort(d.formationSize);
                buf.writeFloat(d.bogie0Yaw);
                buf.writeFloat(d.bogie0Pitch);
                buf.writeFloat(d.bogie0Roll);
                buf.writeFloat(d.bogie1Yaw);
                buf.writeFloat(d.bogie1Pitch);
                buf.writeFloat(d.bogie1Roll);
            }
            if ((f & FLAG_HAS_CARGO) != 0) {
                buf.writeInt(d.parentEntityId);
                buf.writeFloat(d.partX);
                buf.writeFloat(d.partY);
                buf.writeFloat(d.partZ);
                buf.writeByte(d.cargoId);
            }
            if ((f & FLAG_HAS_ARTILLERY) != 0) {
                buf.writeFloat(d.barrelYaw);
                buf.writeFloat(d.barrelPitch);
            }
            if ((f & FLAG_HAS_STATE_NBT) != 0) {
                ByteBufUtils.writeTag(buf, d.stateNbt != null ? d.stateNbt : new NBTTagCompound());
            }
        }

        int remCount = (this.removes != null) ? Math.min(this.removes.size(), 65535) : 0;
        buf.writeShort(remCount);
        for (int i = 0; i < remCount; i++) {
            buf.writeInt(this.removes.get(i).intValue());
        }
    }
}
