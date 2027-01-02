package net.suzumiya.crosstie.network;

import cpw.mods.fml.common.network.ByteBufUtils;
import cpw.mods.fml.common.network.simpleimpl.IMessage;
import cpw.mods.fml.common.network.simpleimpl.IMessageHandler;
import cpw.mods.fml.common.network.simpleimpl.MessageContext;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import io.netty.buffer.ByteBuf;
import net.minecraft.client.Minecraft;
import net.suzumiya.crosstie.server.MaterialOverrideSyncStore;
import net.suzumiya.crosstie.utils.texture.CrossTieTextureOverrideManager;

/**
 * 材質上書きの単発更新（SET / RESET_ONE / RESET_ALL）をサーバーからクライアントへ差分配信するパケット。
 */
public class MessageMaterialOverrideDelta implements IMessage {

    public static final byte TARGET_ENTITY = 0;
    public static final byte TARGET_TILE = 1;

    public static final byte ACTION_SET = 0;
    public static final byte ACTION_RESET_ONE = 1;
    public static final byte ACTION_RESET_ALL = 2;

    public byte targetType;
    public int dimId;
    public int idOrX;
    public int y;
    public int z;
    public byte action;
    public byte matId;
    public String path = "";

    public MessageMaterialOverrideDelta() {
    }

    public static MessageMaterialOverrideDelta forEntitySet(int dimId, int entityId, int matId, String path) {
        MessageMaterialOverrideDelta m = new MessageMaterialOverrideDelta();
        m.targetType = TARGET_ENTITY;
        m.dimId = dimId;
        m.idOrX = entityId;
        m.action = ACTION_SET;
        m.matId = (byte) (matId & 0xFF);
        m.path = path != null ? path : "";
        return m;
    }

    public static MessageMaterialOverrideDelta forEntityReset(int dimId, int entityId, int matId) {
        MessageMaterialOverrideDelta m = new MessageMaterialOverrideDelta();
        m.targetType = TARGET_ENTITY;
        m.dimId = dimId;
        m.idOrX = entityId;
        m.action = ACTION_RESET_ONE;
        m.matId = (byte) (matId & 0xFF);
        return m;
    }

    public static MessageMaterialOverrideDelta forEntityResetAll(int dimId, int entityId) {
        MessageMaterialOverrideDelta m = new MessageMaterialOverrideDelta();
        m.targetType = TARGET_ENTITY;
        m.dimId = dimId;
        m.idOrX = entityId;
        m.action = ACTION_RESET_ALL;
        return m;
    }

    public static MessageMaterialOverrideDelta forTileSet(int dimId, int x, int y, int z, int matId, String path) {
        MessageMaterialOverrideDelta m = new MessageMaterialOverrideDelta();
        m.targetType = TARGET_TILE;
        m.dimId = dimId;
        m.idOrX = x;
        m.y = y;
        m.z = z;
        m.action = ACTION_SET;
        m.matId = (byte) (matId & 0xFF);
        m.path = path != null ? path : "";
        return m;
    }

    public static MessageMaterialOverrideDelta forTileReset(int dimId, int x, int y, int z, int matId) {
        MessageMaterialOverrideDelta m = new MessageMaterialOverrideDelta();
        m.targetType = TARGET_TILE;
        m.dimId = dimId;
        m.idOrX = x;
        m.y = y;
        m.z = z;
        m.action = ACTION_RESET_ONE;
        m.matId = (byte) (matId & 0xFF);
        return m;
    }

    public static MessageMaterialOverrideDelta forTileResetAll(int dimId, int x, int y, int z) {
        MessageMaterialOverrideDelta m = new MessageMaterialOverrideDelta();
        m.targetType = TARGET_TILE;
        m.dimId = dimId;
        m.idOrX = x;
        m.y = y;
        m.z = z;
        m.action = ACTION_RESET_ALL;
        return m;
    }

    @Override
    public void toBytes(ByteBuf buf) {
        buf.writeByte(this.targetType);
        buf.writeInt(this.dimId);
        buf.writeInt(this.idOrX);
        if (this.targetType == TARGET_TILE) {
            buf.writeInt(this.y);
            buf.writeInt(this.z);
        }
        buf.writeByte(this.action);
        if (this.action != ACTION_RESET_ALL) {
            buf.writeByte(this.matId);
        }
        if (this.action == ACTION_SET) {
            String safe = this.path != null ? this.path : "";
            if (safe.length() > MaterialOverrideSyncStore.MAX_PATH_LENGTH) {
                safe = safe.substring(0, MaterialOverrideSyncStore.MAX_PATH_LENGTH);
            }
            ByteBufUtils.writeUTF8String(buf, safe);
        }
    }

    @Override
    public void fromBytes(ByteBuf buf) {
        this.targetType = buf.readByte();
        this.dimId = buf.readInt();
        this.idOrX = buf.readInt();
        if (this.targetType == TARGET_TILE) {
            this.y = buf.readInt();
            this.z = buf.readInt();
        }
        this.action = buf.readByte();
        if (this.action != ACTION_RESET_ALL) {
            this.matId = buf.readByte();
        }
        if (this.action == ACTION_SET) {
            this.path = ByteBufUtils.readUTF8String(buf);
        } else {
            this.path = "";
        }
    }

    public static class Handler implements IMessageHandler<MessageMaterialOverrideDelta, IMessage> {
        @Override
        @SideOnly(Side.CLIENT)
        public IMessage onMessage(MessageMaterialOverrideDelta msg, MessageContext ctx) {
            if (msg == null) {
                return null;
            }
            Minecraft mc = Minecraft.getMinecraft();
            if (mc == null || mc.theWorld == null || mc.theWorld.provider == null
                    || mc.theWorld.provider.dimensionId != msg.dimId) {
                return null;
            }
            int mat = msg.matId & 0xFF;
            if (msg.targetType == TARGET_ENTITY) {
                if (msg.action == ACTION_SET && MaterialOverrideSyncStore.isValidPath(msg.path)) {
                    CrossTieTextureOverrideManager.setTextureByEntityId(msg.idOrX, mat, msg.path);
                } else if (msg.action == ACTION_RESET_ONE) {
                    CrossTieTextureOverrideManager.resetTextureByEntityId(msg.idOrX, mat);
                } else if (msg.action == ACTION_RESET_ALL) {
                    CrossTieTextureOverrideManager.resetAllByEntityId(msg.idOrX);
                }
            } else if (msg.targetType == TARGET_TILE) {
                if (msg.action == ACTION_SET && MaterialOverrideSyncStore.isValidPath(msg.path)) {
                    CrossTieTextureOverrideManager.setTextureByTilePos(msg.idOrX, msg.y, msg.z, mat, msg.path);
                } else if (msg.action == ACTION_RESET_ONE) {
                    CrossTieTextureOverrideManager.resetTextureByTilePos(msg.idOrX, msg.y, msg.z, mat);
                } else if (msg.action == ACTION_RESET_ALL) {
                    CrossTieTextureOverrideManager.resetAllByTilePos(msg.idOrX, msg.y, msg.z);
                }
            }
            return null;
        }
    }
}
