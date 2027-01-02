package net.suzumiya.crosstie.network;

import cpw.mods.fml.common.network.simpleimpl.IMessage;
import cpw.mods.fml.common.network.simpleimpl.IMessageHandler;
import cpw.mods.fml.common.network.simpleimpl.MessageContext;
import io.netty.buffer.ByteBuf;
import jp.ngt.rtm.electric.TileEntitySignalConverter;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.world.World;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * クライアントからサーバーへ同一チャンネルの {@code TileEntitySC_Wireless} 座標一覧を
 * 読み取り専用で照会するパケット（B-7 サーバー補完用）。
 */
public class MessageQueryWirelessLinks implements IMessage {

    public int dimId;
    public int originX;
    public int originY;
    public int originZ;
    public int channel;

    public MessageQueryWirelessLinks() {
    }

    public MessageQueryWirelessLinks(int dimId, int originX, int originY, int originZ, int channel) {
        this.dimId = dimId;
        this.originX = originX;
        this.originY = originY;
        this.originZ = originZ;
        this.channel = channel;
    }

    @Override
    public void fromBytes(ByteBuf buf) {
        this.dimId = buf.readInt();
        this.originX = buf.readInt();
        this.originY = buf.readInt();
        this.originZ = buf.readInt();
        this.channel = buf.readInt();
    }

    @Override
    public void toBytes(ByteBuf buf) {
        buf.writeInt(this.dimId);
        buf.writeInt(this.originX);
        buf.writeInt(this.originY);
        buf.writeInt(this.originZ);
        buf.writeInt(this.channel);
    }

    public static class Handler implements IMessageHandler<MessageQueryWirelessLinks, IMessage> {

        private static final long MIN_INTERVAL_MS = 450L;
        private static final int MAX_RESULTS = 64;
        private static final Map<UUID, Long> LAST_QUERY_MS = new ConcurrentHashMap<>();

        private static volatile boolean adapterFieldChecked = false;
        private static volatile Field adapterMapField = null;

        @Override
        public IMessage onMessage(MessageQueryWirelessLinks message, MessageContext ctx) {
            if (message == null || ctx == null || ctx.getServerHandler() == null) {
                return null;
            }
            EntityPlayerMP player = ctx.getServerHandler().playerEntity;
            if (player == null || player.worldObj == null || player.worldObj.provider == null) {
                return null;
            }
            int playerDim = player.worldObj.provider.dimensionId;
            if (playerDim != message.dimId) {
                return null;
            }

            long now = System.currentTimeMillis();
            UUID uuid = player.getUniqueID();
            Long prev = LAST_QUERY_MS.get(uuid);
            if (prev != null && (now - prev) < MIN_INTERVAL_MS) {
                return null;
            }
            LAST_QUERY_MS.put(uuid, now);

            List<int[]> found = collectWirelessCoords(player.worldObj, message.channel);
            if (found.size() > 1) {
                final int ox = message.originX;
                final int oy = message.originY;
                final int oz = message.originZ;
                Collections.sort(found, new Comparator<int[]>() {
                    @Override
                    public int compare(int[] a, int[] b) {
                        double da = distSq(a, ox, oy, oz);
                        double db = distSq(b, ox, oy, oz);
                        return Double.compare(da, db);
                    }
                });
            }

            int count = Math.min(MAX_RESULTS, found.size());
            int[] packed = new int[count * 3];
            for (int i = 0; i < count; i++) {
                int[] pos = found.get(i);
                packed[i * 3] = pos[0];
                packed[i * 3 + 1] = pos[1];
                packed[i * 3 + 2] = pos[2];
            }
            return new MessageWirelessLinksResult(playerDim, message.channel, packed);
        }

        private static double distSq(int[] p, int ox, int oy, int oz) {
            double dx = p[0] - ox;
            double dy = p[1] - oy;
            double dz = p[2] - oz;
            return dx * dx + dy * dy + dz * dz;
        }

        @SuppressWarnings("unchecked")
        private static List<int[]> collectWirelessCoords(World world, int channel) {
            List<int[]> result = new ArrayList<>();
            try {
                Field f = resolveAdapterMapField();
                if (f != null) {
                    Object mapObj = f.get(null);
                    if (mapObj instanceof Map) {
                        Object listObj = ((Map<?, ?>) mapObj).get(Integer.valueOf(channel));
                        if (listObj instanceof List) {
                            List<?> snapshot = new ArrayList<>((List<?>) listObj);
                            for (int i = 0; i < snapshot.size(); i++) {
                                Object item = snapshot.get(i);
                                if (!(item instanceof TileEntitySignalConverter.TileEntitySC_Wireless)) {
                                    continue;
                                }
                                TileEntitySignalConverter.TileEntitySC_Wireless te =
                                        (TileEntitySignalConverter.TileEntitySC_Wireless) item;
                                if (te.isInvalid() || te.getWorldObj() != world) {
                                    continue;
                                }
                                if (te.getChannel() != channel) {
                                    continue;
                                }
                                if (!world.blockExists(te.xCoord, te.yCoord, te.zCoord)) {
                                    continue;
                                }
                                result.add(new int[] { te.xCoord, te.yCoord, te.zCoord });
                            }
                            return result;
                        }
                    }
                }
            } catch (Throwable ignored) {
            }

            // フォールバック: loadedTileEntityList を走査
            try {
                List<?> tiles = new ArrayList<>(world.loadedTileEntityList);
                for (int i = 0; i < tiles.size(); i++) {
                    Object item = tiles.get(i);
                    if (item instanceof TileEntitySignalConverter.TileEntitySC_Wireless) {
                        TileEntitySignalConverter.TileEntitySC_Wireless te =
                                (TileEntitySignalConverter.TileEntitySC_Wireless) item;
                        if (!te.isInvalid() && te.getChannel() == channel) {
                            result.add(new int[] { te.xCoord, te.yCoord, te.zCoord });
                        }
                    }
                }
            } catch (Throwable ignored) {
            }
            return result;
        }

        private static Field resolveAdapterMapField() {
            if (adapterFieldChecked) {
                return adapterMapField;
            }
            adapterFieldChecked = true;
            try {
                Field f = TileEntitySignalConverter.TileEntitySC_Wireless.class.getDeclaredField("ADAPTER_MAP");
                f.setAccessible(true);
                adapterMapField = f;
            } catch (Throwable ignored) {
                adapterMapField = null;
            }
            return adapterMapField;
        }
    }
}
