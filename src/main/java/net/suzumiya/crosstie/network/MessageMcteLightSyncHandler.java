package net.suzumiya.crosstie.network;

import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.TickEvent;
import cpw.mods.fml.common.network.simpleimpl.IMessage;
import cpw.mods.fml.common.network.simpleimpl.IMessageHandler;
import cpw.mods.fml.common.network.simpleimpl.MessageContext;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import net.minecraft.client.Minecraft;
import net.minecraft.world.World;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.chunk.NibbleArray;
import net.minecraft.world.chunk.storage.ExtendedBlockStorage;

import java.io.ByteArrayOutputStream;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.zip.Inflater;

/**
 * クライアント側で {@link MessageMcteLightSync} を受信し、
 * クライアントメインスレッド上でチャンクの光源配列と描画を更新するハンドラ。
 */
public class MessageMcteLightSyncHandler implements IMessageHandler<MessageMcteLightSync, IMessage> {

    private static final int SECTION_LIGHT_LEN = 2048;

    @Override
    @SideOnly(Side.CLIENT)
    public IMessage onMessage(MessageMcteLightSync message, MessageContext ctx) {
        if (message != null) {
            ClientSyncTicker.INSTANCE.enqueue(message);
        }
        return null;
    }

    @SideOnly(Side.CLIENT)
    public static final class ClientSyncTicker {
        public static final ClientSyncTicker INSTANCE = new ClientSyncTicker();

        private static final int MAX_APPLY_PER_TICK = 32;
        private final ConcurrentLinkedQueue<MessageMcteLightSync> queue =
                new ConcurrentLinkedQueue<MessageMcteLightSync>();

        private ClientSyncTicker() {
        }

        public void enqueue(MessageMcteLightSync msg) {
            queue.add(msg);
        }

        @SubscribeEvent
        public void onClientTick(TickEvent.ClientTickEvent event) {
            if (event.phase != TickEvent.Phase.END) {
                return;
            }
            Minecraft mc = Minecraft.getMinecraft();
            World world = (mc != null) ? mc.theWorld : null;
            if (world == null) {
                queue.clear();
                return;
            }

            int processed = 0;
            MessageMcteLightSync msg;
            while (processed < MAX_APPLY_PER_TICK && (msg = queue.poll()) != null) {
                applyLightSync(world, msg);
                processed++;
            }
        }

        private static void applyLightSync(World world, MessageMcteLightSync msg) {
            if (world.provider.dimensionId != msg.dimensionId) {
                return;
            }
            if (msg.sectionY < 0 || msg.sectionY >= 16) {
                return;
            }
            Chunk chunk = world.getChunkFromChunkCoords(msg.chunkX, msg.chunkZ);
            if (chunk == null || !chunk.isChunkLoaded) {
                return;
            }

            if (msg.flags != 0 && msg.compressedData != null && msg.compressedData.length > 0) {
                byte[] raw = decompress(msg.compressedData);
                if (raw != null) {
                    ExtendedBlockStorage[] storages = chunk.getBlockStorageArray();
                    ExtendedBlockStorage storage = storages[msg.sectionY];
                    if (storage != null) {
                        int offset = 0;
                        if ((msg.flags & MessageMcteLightSync.FLAG_BLOCK_LIGHT) != 0
                                && offset + SECTION_LIGHT_LEN <= raw.length) {
                            NibbleArray blockLight = storage.getBlocklightArray();
                            if (blockLight == null) {
                                blockLight = new NibbleArray(4096, 4);
                                storage.setBlocklightArray(blockLight);
                            }
                            System.arraycopy(raw, offset, blockLight.data, 0, SECTION_LIGHT_LEN);
                            offset += SECTION_LIGHT_LEN;
                        }
                        if ((msg.flags & MessageMcteLightSync.FLAG_SKY_LIGHT) != 0
                                && !world.provider.hasNoSky
                                && offset + SECTION_LIGHT_LEN <= raw.length) {
                            NibbleArray skyLight = storage.getSkylightArray();
                            if (skyLight == null) {
                                skyLight = new NibbleArray(4096, 4);
                                storage.setSkylightArray(skyLight);
                            }
                            System.arraycopy(raw, offset, skyLight.data, 0, SECTION_LIGHT_LEN);
                        }
                    }
                }
            }

            int minX = msg.chunkX << 4;
            int minY = msg.sectionY << 4;
            int minZ = msg.chunkZ << 4;
            world.markBlockRangeForRenderUpdate(minX, minY, minZ, minX + 15, minY + 15, minZ + 15);
        }

        private static byte[] decompress(byte[] compressed) {
            Inflater inflater = new Inflater();
            try {
                inflater.setInput(compressed);
                ByteArrayOutputStream baos = new ByteArrayOutputStream(SECTION_LIGHT_LEN * 2);
                byte[] buf = new byte[1024];
                while (!inflater.finished()) {
                    int count = inflater.inflate(buf);
                    if (count <= 0) {
                        break;
                    }
                    baos.write(buf, 0, count);
                }
                return baos.toByteArray();
            } catch (Exception ignored) {
                return null;
            } finally {
                inflater.end();
            }
        }
    }
}
