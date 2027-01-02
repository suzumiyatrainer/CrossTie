package net.suzumiya.crosstie.network;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import cpw.mods.fml.common.network.simpleimpl.IMessage;
import cpw.mods.fml.common.network.simpleimpl.IMessageHandler;
import cpw.mods.fml.common.network.simpleimpl.MessageContext;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import io.netty.buffer.ByteBuf;
import net.suzumiya.crosstie.CrossTie;
import net.suzumiya.crosstie.client.packmanager.PackParityCache;
import net.suzumiya.crosstie.packmanager.PackManifestEntry;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.GZIPInputStream;

/**
 * D-9: サーバー → クライアントのモデルパック一覧応答パケット（GZIP 圧縮＋分割転送対応）。
 */
public class MessagePackListResponse implements IMessage {

    public int transferId;
    public int chunkIndex;
    public int totalChunks;
    public byte[] payload = new byte[0];

    public MessagePackListResponse() {
    }

    public MessagePackListResponse(int transferId, int chunkIndex, int totalChunks, byte[] payload) {
        this.transferId = transferId;
        this.chunkIndex = chunkIndex;
        this.totalChunks = totalChunks;
        this.payload = payload != null ? payload : new byte[0];
    }

    @Override
    public void fromBytes(ByteBuf buf) {
        this.transferId = buf.readInt();
        this.chunkIndex = buf.readShort();
        this.totalChunks = buf.readShort();
        int len = buf.readInt();
        if (len < 0 || len > 30 * 1024) {
            this.payload = new byte[0];
            return;
        }
        this.payload = new byte[len];
        if (len > 0) {
            buf.readBytes(this.payload);
        }
    }

    @Override
    public void toBytes(ByteBuf buf) {
        buf.writeInt(this.transferId);
        buf.writeShort(this.chunkIndex);
        buf.writeShort(this.totalChunks);
        buf.writeInt(this.payload.length);
        if (this.payload.length > 0) {
            buf.writeBytes(this.payload);
        }
    }

    public static class Handler implements IMessageHandler<MessagePackListResponse, IMessage> {

        @Override
        @SideOnly(Side.CLIENT)
        public IMessage onMessage(MessagePackListResponse message, MessageContext ctx) {
            if (message == null) {
                return null;
            }
            byte[] merged = PackParityCache.appendChunk(
                    message.transferId, message.chunkIndex, message.totalChunks, message.payload);
            if (merged == null) {
                return null;
            }
            try {
                String json = gunzip(merged);
                JsonElement el = new JsonParser().parse(json);
                if (el != null && el.isJsonArray()) {
                    JsonArray arr = el.getAsJsonArray();
                    List<PackManifestEntry> list = new ArrayList<PackManifestEntry>(arr.size());
                    for (int i = 0; i < arr.size(); i++) {
                        JsonElement item = arr.get(i);
                        if (item != null && item.isJsonObject()) {
                            list.add(PackManifestEntry.fromSyncJson(item.getAsJsonObject()));
                        }
                    }
                    PackParityCache.updateServerEntries(list);
                }
            } catch (Throwable t) {
                CrossTie.LOGGER.warn("[CrossTie-PackManager] Failed to decode server pack list", t);
            }
            return null;
        }

        private static String gunzip(byte[] data) throws Exception {
            ByteArrayOutputStream baos = new ByteArrayOutputStream(4096);
            GZIPInputStream gis = new GZIPInputStream(new ByteArrayInputStream(data));
            byte[] buf = new byte[4096];
            int total = 0;
            try {
                int n;
                while ((n = gis.read(buf)) >= 0) {
                    total += n;
                    if (total > 2 * 1024 * 1024) {
                        break;
                    }
                    baos.write(buf, 0, n);
                }
            } finally {
                gis.close();
            }
            return new String(baos.toByteArray(), StandardCharsets.UTF_8);
        }
    }
}
