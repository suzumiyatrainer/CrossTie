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

import java.util.ArrayList;
import java.util.List;

/**
 * 途中参加・再接近・チャンク配信・DH 遠景同期時に材質上書きスナップショットを一括送信するパケット。
 */
public class MessageMaterialOverrideSync implements IMessage {

    public static final int MAX_ENTRIES = 256;

    public static final class Entry {
        public byte targetType;
        public int idOrX;
        public int y;
        public int z;
        public byte matId;
        public String path;

        public static Entry forEntity(int entityId, int matId, String path) {
            Entry e = new Entry();
            e.targetType = MessageMaterialOverrideDelta.TARGET_ENTITY;
            e.idOrX = entityId;
            e.matId = (byte) (matId & 0xFF);
            e.path = path != null ? path : "";
            return e;
        }

        public static Entry forTile(int x, int y, int z, int matId, String path) {
            Entry e = new Entry();
            e.targetType = MessageMaterialOverrideDelta.TARGET_TILE;
            e.idOrX = x;
            e.y = y;
            e.z = z;
            e.matId = (byte) (matId & 0xFF);
            e.path = path != null ? path : "";
            return e;
        }
    }

    public int dimId;
    public List<Entry> entries = new ArrayList<Entry>();

    public MessageMaterialOverrideSync() {
    }

    public MessageMaterialOverrideSync(int dimId, List<Entry> entries) {
        this.dimId = dimId;
        this.entries = entries != null ? entries : new ArrayList<Entry>();
    }

    @Override
    public void toBytes(ByteBuf buf) {
        buf.writeInt(this.dimId);
        int count = Math.min(MAX_ENTRIES, this.entries != null ? this.entries.size() : 0);
        buf.writeInt(count);
        for (int i = 0; i < count; i++) {
            Entry e = this.entries.get(i);
            buf.writeByte(e.targetType);
            buf.writeInt(e.idOrX);
            if (e.targetType == MessageMaterialOverrideDelta.TARGET_TILE) {
                buf.writeInt(e.y);
                buf.writeInt(e.z);
            }
            buf.writeByte(e.matId);
            String safe = e.path != null ? e.path : "";
            if (safe.length() > MaterialOverrideSyncStore.MAX_PATH_LENGTH) {
                safe = safe.substring(0, MaterialOverrideSyncStore.MAX_PATH_LENGTH);
            }
            ByteBufUtils.writeUTF8String(buf, safe);
        }
    }

    @Override
    public void fromBytes(ByteBuf buf) {
        this.dimId = buf.readInt();
        int count = buf.readInt();
        if (count < 0 || count > MAX_ENTRIES) {
            this.entries = new ArrayList<Entry>();
            return;
        }
        this.entries = new ArrayList<Entry>(count);
        for (int i = 0; i < count; i++) {
            Entry e = new Entry();
            e.targetType = buf.readByte();
            e.idOrX = buf.readInt();
            if (e.targetType == MessageMaterialOverrideDelta.TARGET_TILE) {
                e.y = buf.readInt();
                e.z = buf.readInt();
            }
            e.matId = buf.readByte();
            e.path = ByteBufUtils.readUTF8String(buf);
            this.entries.add(e);
        }
    }

    public static class Handler implements IMessageHandler<MessageMaterialOverrideSync, IMessage> {
        @Override
        @SideOnly(Side.CLIENT)
        public IMessage onMessage(MessageMaterialOverrideSync msg, MessageContext ctx) {
            if (msg == null || msg.entries == null || msg.entries.isEmpty()) {
                return null;
            }
            Minecraft mc = Minecraft.getMinecraft();
            if (mc == null || mc.theWorld == null || mc.theWorld.provider == null
                    || mc.theWorld.provider.dimensionId != msg.dimId) {
                return null;
            }
            for (int i = 0; i < msg.entries.size(); i++) {
                Entry e = msg.entries.get(i);
                if (e == null || !MaterialOverrideSyncStore.isValidPath(e.path)) {
                    continue;
                }
                int mat = e.matId & 0xFF;
                if (e.targetType == MessageMaterialOverrideDelta.TARGET_ENTITY) {
                    CrossTieTextureOverrideManager.setTextureByEntityId(e.idOrX, mat, e.path);
                } else if (e.targetType == MessageMaterialOverrideDelta.TARGET_TILE) {
                    CrossTieTextureOverrideManager.setTextureByTilePos(e.idOrX, e.y, e.z, mat, e.path);
                }
            }
            return null;
        }
    }
}
