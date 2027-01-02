package net.suzumiya.crosstie.network;

import com.google.gson.JsonArray;
import cpw.mods.fml.common.network.simpleimpl.IMessage;
import cpw.mods.fml.common.network.simpleimpl.IMessageHandler;
import cpw.mods.fml.common.network.simpleimpl.MessageContext;
import io.netty.buffer.ByteBuf;
import net.minecraft.entity.player.EntityPlayerMP;
import net.suzumiya.crosstie.CrossTie;
import net.suzumiya.crosstie.packmanager.PackManifestEntry;
import net.suzumiya.crosstie.packmanager.PackUpdateService;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.zip.GZIPOutputStream;

/**
 * D-9: クライアント → サーバーのモデルパック一覧要求パケット。
 * プレイヤー別 5 秒クールダウン＋GZIP 圧縮＋24KB チャンク分割で {@link MessagePackListResponse} を返送する。
 */
public class MessagePackListRequest implements IMessage {

    private static final long COOLDOWN_MS = 5000L;
    private static final int CHUNK_SIZE = 24 * 1024;
    private static final Map<UUID, Long> LAST_REQ_MS = new ConcurrentHashMap<UUID, Long>();
    private static final AtomicInteger TRANSFER_SEQ = new AtomicInteger(1);

    public MessagePackListRequest() {
    }

    @Override
    public void fromBytes(ByteBuf buf) {
    }

    @Override
    public void toBytes(ByteBuf buf) {
    }

    public static void clearCooldowns() {
        LAST_REQ_MS.clear();
    }

    public static class Handler implements IMessageHandler<MessagePackListRequest, IMessage> {

        @Override
        public IMessage onMessage(MessagePackListRequest message, MessageContext ctx) {
            if (ctx == null || ctx.getServerHandler() == null) {
                return null;
            }
            EntityPlayerMP player = ctx.getServerHandler().playerEntity;
            if (player == null) {
                return null;
            }
            long now = System.currentTimeMillis();
            UUID uuid = player.getUniqueID();
            Long prev = LAST_REQ_MS.get(uuid);
            if (prev != null && (now - prev.longValue()) < COOLDOWN_MS) {
                return null;
            }
            LAST_REQ_MS.put(uuid, Long.valueOf(now));

            try {
                List<PackManifestEntry> list = PackUpdateService.INSTANCE.getEntries();
                JsonArray arr = new JsonArray();
                for (int i = 0; i < list.size(); i++) {
                    PackManifestEntry entry = list.get(i);
                    if (!entry.disabled) {
                        arr.add(entry.toSyncJson());
                    }
                }
                byte[] gzipped = gzip(arr.toString().getBytes(StandardCharsets.UTF_8));
                int transferId = TRANSFER_SEQ.getAndIncrement();
                int totalChunks = Math.max(1, (gzipped.length + CHUNK_SIZE - 1) / CHUNK_SIZE);
                for (int idx = 0; idx < totalChunks; idx++) {
                    int start = idx * CHUNK_SIZE;
                    int len = Math.min(CHUNK_SIZE, gzipped.length - start);
                    byte[] slice = new byte[len];
                    if (len > 0) {
                        System.arraycopy(gzipped, start, slice, 0, len);
                    }
                    CrossTiePacketHandler.INSTANCE.sendTo(
                            new MessagePackListResponse(transferId, idx, totalChunks, slice), player);
                }
            } catch (Throwable t) {
                CrossTie.LOGGER.warn("[CrossTie-PackManager] Failed to send server pack list", t);
            }
            return null;
        }

        private static byte[] gzip(byte[] raw) throws Exception {
            ByteArrayOutputStream baos = new ByteArrayOutputStream(Math.min(raw.length, 4096));
            GZIPOutputStream gos = new GZIPOutputStream(baos);
            try {
                gos.write(raw);
            } finally {
                gos.close();
            }
            return baos.toByteArray();
        }
    }
}
