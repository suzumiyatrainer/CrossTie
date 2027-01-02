package net.suzumiya.crosstie.client.wiring;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import jp.ngt.ngtlib.math.Vec3;
import jp.ngt.rtm.electric.Connection;
import jp.ngt.rtm.electric.Connection.ConnectionType;
import jp.ngt.rtm.electric.EntityElectricalWiring;
import jp.ngt.rtm.electric.IProvideElectricity;
import jp.ngt.rtm.electric.TileEntityConnector;
import jp.ngt.rtm.electric.TileEntityElectricalWiring;
import jp.ngt.rtm.electric.TileEntitySignal;
import jp.ngt.rtm.electric.TileEntitySignalConverter;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.I18n;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.AxisAlignedBB;
import net.minecraft.util.MovingObjectPosition;
import net.minecraft.world.World;
import net.suzumiya.crosstie.CrossTieConfig;
import net.suzumiya.crosstie.network.CrossTiePacketHandler;
import net.suzumiya.crosstie.network.MessageQueryWirelessLinks;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.Set;

/**
 * 視線先の RTM 配線・信号設備から接続グラフ（WIRE / DIRECT / TO_ENTITY / SC_Wireless）を
 * BFS 収集・キャッシュするクライアント専用コレクタ。
 */
@SideOnly(Side.CLIENT)
public final class WiringGraphCollector {

    private static final double RAYCAST_RANGE = 16.0D;
    private static final long REBUILD_INTERVAL_MS = 500L;
    private static final long WIRELESS_QUERY_INTERVAL_MS = 1500L;
    private static final double MAX_WIRELESS_RAY_LEN = 64.0D;

    private static final Object SERVER_CACHE_LOCK = new Object();
    private static int serverCacheDim = Integer.MIN_VALUE;
    private static final Map<Integer, List<int[]>> SERVER_WIRELESS_CACHE = new HashMap<>();
    private static final Map<Integer, Long> LAST_WIRELESS_QUERY_MS = new HashMap<>();
    private static volatile boolean serverCacheDirty = false;

    private static int cachedDim = Integer.MIN_VALUE;
    private static int cachedX;
    private static int cachedY;
    private static int cachedZ;
    private static int cachedEntityId = -1;
    private static long cachedAtMs = 0L;
    private static WiringOverlaySnapshot cachedSnapshot = null;

    private WiringGraphCollector() {
    }

    public static void clearAll() {
        cachedDim = Integer.MIN_VALUE;
        cachedEntityId = -1;
        cachedAtMs = 0L;
        cachedSnapshot = null;
        synchronized (SERVER_CACHE_LOCK) {
            serverCacheDim = Integer.MIN_VALUE;
            SERVER_WIRELESS_CACHE.clear();
            LAST_WIRELESS_QUERY_MS.clear();
            serverCacheDirty = false;
        }
    }

    public static void acceptServerWirelessLinks(int dimId, int channel, int[] coords) {
        List<int[]> list = new ArrayList<>();
        if (coords != null) {
            for (int i = 0; i + 2 < coords.length; i += 3) {
                list.add(new int[] { coords[i], coords[i + 1], coords[i + 2] });
            }
        }
        synchronized (SERVER_CACHE_LOCK) {
            if (serverCacheDim != dimId) {
                SERVER_WIRELESS_CACHE.clear();
                serverCacheDim = dimId;
            }
            SERVER_WIRELESS_CACHE.put(Integer.valueOf(channel), list);
            serverCacheDirty = true;
        }
    }

    public static WiringOverlaySnapshot getOrUpdate(Minecraft mc, float partialTicks) {
        if (mc == null || mc.theWorld == null || mc.renderViewEntity == null) {
            return null;
        }
        World world = mc.theWorld;
        int dimId = world.provider != null ? world.provider.dimensionId : 0;
        TargetHit hit = raycastTarget(world, mc.renderViewEntity, partialTicks);
        if (hit == null) {
            cachedSnapshot = null;
            cachedEntityId = -1;
            cachedDim = Integer.MIN_VALUE;
            return null;
        }

        long now = System.currentTimeMillis();
        boolean sameTarget = (cachedDim == dimId)
                && (cachedEntityId == hit.entityId)
                && (hit.entityId >= 0 || (cachedX == hit.x && cachedY == hit.y && cachedZ == hit.z));
        if (sameTarget && cachedSnapshot != null && !serverCacheDirty && (now - cachedAtMs) < REBUILD_INTERVAL_MS) {
            return cachedSnapshot;
        }

        serverCacheDirty = false;
        cachedDim = dimId;
        cachedX = hit.x;
        cachedY = hit.y;
        cachedZ = hit.z;
        cachedEntityId = hit.entityId;
        cachedAtMs = now;
        cachedSnapshot = buildSnapshot(world, dimId, hit);
        return cachedSnapshot;
    }

    private static WiringOverlaySnapshot buildSnapshot(World world, int dimId, TargetHit hit) {
        int maxHops = Math.max(4, Math.min(128, CrossTieConfig.wiringOverlayMaxHops));
        int maxNodes = Math.max(32, Math.min(1024, CrossTieConfig.wiringOverlayMaxNodes));

        List<WiringOverlaySnapshot.Edge> edges = new ArrayList<>();
        List<WiringOverlaySnapshot.NodeBox> nodeBoxes = new ArrayList<>();
        Set<Long> visitedWireNodes = new HashSet<>();
        Set<String> seenEdgeKeys = new HashSet<>();
        Set<Long> seenBoxKeys = new HashSet<>();

        Queue<BfsNode> queue = new ArrayDeque<>();
        List<TileEntitySignalConverter.TileEntitySC_Wireless> wirelessOrigins = new ArrayList<>();

        String originLabel = "";
        int directCount = 0;
        int wireCount = 0;
        int entityCount = 0;
        boolean reachedLimit = false;

        if (hit.entity != null) {
            TileEntityElectricalWiring ew = hit.entity.tileEW;
            if (ew != null) {
                originLabel = "EntityEW";
                addNodeBox(nodeBoxes, seenBoxKeys, WiringOverlaySnapshot.NodeKind.ORIGIN,
                        ew.xCoord, ew.yCoord, ew.zCoord);
                long key = packPos(ew.xCoord, ew.yCoord, ew.zCoord);
                visitedWireNodes.add(key);
                queue.add(new BfsNode(ew, 0));
            }
        } else {
            TileEntity te = world.getTileEntity(hit.x, hit.y, hit.z);
            if (te == null) {
                return null;
            }
            addNodeBox(nodeBoxes, seenBoxKeys, WiringOverlaySnapshot.NodeKind.ORIGIN,
                    hit.x, hit.y, hit.z);

            if (te instanceof TileEntityElectricalWiring) {
                TileEntityElectricalWiring ew = (TileEntityElectricalWiring) te;
                originLabel = formatWiringOriginLabel(ew);
                long key = packPos(ew.xCoord, ew.yCoord, ew.zCoord);
                visitedWireNodes.add(key);
                queue.add(new BfsNode(ew, 0));
            } else if (te instanceof IProvideElectricity) {
                originLabel = formatDeviceOriginLabel(te);
                if (te instanceof TileEntitySignalConverter.TileEntitySC_Wireless) {
                    wirelessOrigins.add((TileEntitySignalConverter.TileEntitySC_Wireless) te);
                }
                // 逆引き: この座標へ DIRECT 接続している TileEntityElectricalWiring を収集
                List<TileEntityElectricalWiring> directConnectors = findDirectConnectorsTo(world, hit.x, hit.y, hit.z);
                for (int i = 0; i < directConnectors.size(); i++) {
                    TileEntityElectricalWiring connEw = directConnectors.get(i);
                    long key = packPos(connEw.xCoord, connEw.yCoord, connEw.zCoord);
                    if (visitedWireNodes.add(key)) {
                        queue.add(new BfsNode(connEw, 0));
                    }
                    double[] p1 = getWireAnchor(connEw);
                    if (addEdgeUnique(edges, seenEdgeKeys, WiringOverlaySnapshot.EdgeType.DIRECT,
                            p1[0], p1[1], p1[2], hit.x + 0.5D, hit.y + 0.5D, hit.z + 0.5D, false)) {
                        directCount++;
                    }
                    addConnectorOrDeviceBox(nodeBoxes, seenBoxKeys, connEw);
                }
            } else {
                return null;
            }
        }

        // BFS で WIRE / DIRECT / TO_ENTITY ネットワークを探索
        while (!queue.isEmpty()) {
            BfsNode current = queue.poll();
            TileEntityElectricalWiring curEw = current.tile;
            if (curEw == null) {
                continue;
            }
            addConnectorOrDeviceBox(nodeBoxes, seenBoxKeys, curEw);

            List<Connection> conns = curEw.getConnectionList();
            if (conns == null || conns.isEmpty()) {
                continue;
            }

            double[] p1 = getWireAnchor(curEw);
            for (int i = 0; i < conns.size(); i++) {
                Connection c = conns.get(i);
                if (c == null || c.type == ConnectionType.NONE || c.type == ConnectionType.TO_PLAYER) {
                    continue;
                }

                if (c.type == ConnectionType.DIRECT) {
                    double x2 = c.x + 0.5D;
                    double y2 = c.y + 0.5D;
                    double z2 = c.z + 0.5D;
                    if (addEdgeUnique(edges, seenEdgeKeys, WiringOverlaySnapshot.EdgeType.DIRECT,
                            p1[0], p1[1], p1[2], x2, y2, z2, false)) {
                        directCount++;
                    }
                    TileEntity targetTe = world.getTileEntity(c.x, c.y, c.z);
                    if (targetTe instanceof TileEntitySignalConverter.TileEntitySC_Wireless) {
                        wirelessOrigins.add((TileEntitySignalConverter.TileEntitySC_Wireless) targetTe);
                        addNodeBox(nodeBoxes, seenBoxKeys, WiringOverlaySnapshot.NodeKind.WIRELESS_PEER, c.x, c.y, c.z);
                    } else {
                        addNodeBox(nodeBoxes, seenBoxKeys, WiringOverlaySnapshot.NodeKind.DEVICE, c.x, c.y, c.z);
                    }
                } else if (c.type == ConnectionType.WIRE || c.type == ConnectionType.TO_ENTITY) {
                    TileEntityElectricalWiring nextEw = resolveConnectedWiring(world, c);
                    double[] p2 = nextEw != null
                            ? getWireAnchor(nextEw)
                            : new double[] { c.x + 0.5D, c.y + 0.5D, c.z + 0.5D };
                    WiringOverlaySnapshot.EdgeType et = (c.type == ConnectionType.TO_ENTITY)
                            ? WiringOverlaySnapshot.EdgeType.TO_ENTITY
                            : WiringOverlaySnapshot.EdgeType.WIRE;
                    if (addEdgeUnique(edges, seenEdgeKeys, et, p1[0], p1[1], p1[2], p2[0], p2[1], p2[2], false)) {
                        if (et == WiringOverlaySnapshot.EdgeType.TO_ENTITY) {
                            entityCount++;
                        } else {
                            wireCount++;
                        }
                    }

                    if (nextEw != null) {
                        long nextKey = packPos(nextEw.xCoord, nextEw.yCoord, nextEw.zCoord);
                        if (!visitedWireNodes.contains(nextKey)) {
                            if (visitedWireNodes.size() >= maxNodes || current.depth >= maxHops) {
                                reachedLimit = true;
                            } else {
                                visitedWireNodes.add(nextKey);
                                queue.add(new BfsNode(nextEw, current.depth + 1));
                            }
                        }
                    }
                }
            }
        }

        // SC_Wireless 同一チャンネルリンクの収集（ローカル + サーバー補完）
        int wirelessPeerCount = 0;
        double minWirelessDist = Double.MAX_VALUE;
        double maxWirelessDist = 0.0D;
        Integer primaryChannel = null;

        if (!wirelessOrigins.isEmpty()) {
            Set<Long> handledOrigins = new HashSet<>();
            for (int i = 0; i < wirelessOrigins.size(); i++) {
                TileEntitySignalConverter.TileEntitySC_Wireless origin = wirelessOrigins.get(i);
                long oKey = packPos(origin.xCoord, origin.yCoord, origin.zCoord);
                if (!handledOrigins.add(oKey)) {
                    continue;
                }
                int ch = origin.getChannel();
                if (primaryChannel == null) {
                    primaryChannel = Integer.valueOf(ch);
                }
                requestServerWirelessIfNeeded(dimId, origin.xCoord, origin.yCoord, origin.zCoord, ch);

                List<int[]> peers = collectWirelessPeers(world, dimId, ch,
                        origin.xCoord, origin.yCoord, origin.zCoord);
                for (int p = 0; p < peers.size(); p++) {
                    int[] pos = peers.get(p);
                    double ox = origin.xCoord + 0.5D;
                    double oy = origin.yCoord + 0.5D;
                    double oz = origin.zCoord + 0.5D;
                    double tx = pos[0] + 0.5D;
                    double ty = pos[1] + 0.5D;
                    double tz = pos[2] + 0.5D;

                    double dx = tx - ox;
                    double dy = ty - oy;
                    double dz = tz - oz;
                    double dist = Math.sqrt(dx * dx + dy * dy + dz * dz);
                    if (dist < minWirelessDist) {
                        minWirelessDist = dist;
                    }
                    if (dist > maxWirelessDist) {
                        maxWirelessDist = dist;
                    }

                    double endX = tx;
                    double endY = ty;
                    double endZ = tz;
                    if (dist > MAX_WIRELESS_RAY_LEN && dist > 0.001D) {
                        double ratio = MAX_WIRELESS_RAY_LEN / dist;
                        endX = ox + dx * ratio;
                        endY = oy + dy * ratio;
                        endZ = oz + dz * ratio;
                    } else {
                        addNodeBox(nodeBoxes, seenBoxKeys, WiringOverlaySnapshot.NodeKind.WIRELESS_PEER,
                                pos[0], pos[1], pos[2]);
                    }

                    if (addEdgeUnique(edges, seenEdgeKeys, WiringOverlaySnapshot.EdgeType.WIRELESS,
                            ox, oy, oz, endX, endY, endZ, true)) {
                        wirelessPeerCount++;
                    }
                }
            }
        }

        String summary = buildHudSummary(originLabel, visitedWireNodes.size(), wireCount, directCount, entityCount,
                primaryChannel, wirelessPeerCount, minWirelessDist, maxWirelessDist, reachedLimit);

        return new WiringOverlaySnapshot(edges, nodeBoxes, summary);
    }

    private static String buildHudSummary(String originLabel, int nodeCount, int wireCount, int directCount,
            int entityCount, Integer wirelessChannel, int wirelessPeerCount,
            double minWirelessDist, double maxWirelessDist, boolean reachedLimit) {
        StringBuilder sb = new StringBuilder();
        sb.append(originLabel);

        if (wirelessChannel != null) {
            sb.append(" | ").append(I18n.format("crosstie.hud.wiring.channel", wirelessChannel.intValue()));
            if (wirelessPeerCount > 0) {
                sb.append(" | ").append(I18n.format("crosstie.hud.wiring.wirelessPeers",
                        wirelessPeerCount, Math.round(minWirelessDist), Math.round(maxWirelessDist)));
            } else {
                sb.append(" | ").append(I18n.format("crosstie.hud.wiring.wirelessNone"));
            }
        }

        if (nodeCount > 0 || wireCount > 0 || directCount > 0 || entityCount > 0) {
            sb.append(" | ").append(I18n.format("crosstie.hud.wiring.stats",
                    nodeCount, wireCount, directCount));
            if (entityCount > 0) {
                sb.append(" / ENT ").append(entityCount);
            }
        }

        if (reachedLimit) {
            sb.append(" ").append(I18n.format("crosstie.hud.wiring.limit"));
        }
        return sb.toString();
    }

    private static String formatWiringOriginLabel(TileEntityElectricalWiring ew) {
        if (ew instanceof TileEntityConnector) {
            boolean isOut = ew.getBlockMetadata() >= 6;
            return isOut ? "Connector (Output)" : "Connector (Input)";
        }
        return ew.getClass().getSimpleName().replace("TileEntity", "");
    }

    private static String formatDeviceOriginLabel(TileEntity te) {
        if (te instanceof TileEntitySignalConverter.TileEntitySC_Wireless) {
            return "SC_Wireless";
        }
        if (te instanceof TileEntitySignalConverter) {
            TileEntitySignalConverter sc = (TileEntitySignalConverter) te;
            String name = te.getClass().getSimpleName().replace("TileEntity", "");
            int[] lv = sc.getSignalLevel();
            if (sc instanceof TileEntitySignalConverter.TileEntitySC_RSOut) {
                return name + " [" + sc.getComparator().operator + " " + lv[0] + "]";
            }
            return name;
        }
        if (te instanceof TileEntitySignal) {
            int lv = ((TileEntitySignal) te).getElectricity();
            return "Signal [Lv." + lv + "]";
        }
        return te.getClass().getSimpleName().replace("TileEntity", "");
    }

    private static void addConnectorOrDeviceBox(List<WiringOverlaySnapshot.NodeBox> boxes,
            Set<Long> seen, TileEntityElectricalWiring ew) {
        if (ew instanceof TileEntityConnector) {
            WiringOverlaySnapshot.NodeKind kind = (ew.getBlockMetadata() >= 6)
                    ? WiringOverlaySnapshot.NodeKind.CONNECTOR_OUT
                    : WiringOverlaySnapshot.NodeKind.CONNECTOR_IN;
            addNodeBox(boxes, seen, kind, ew.xCoord, ew.yCoord, ew.zCoord);
        }
    }

    private static void addNodeBox(List<WiringOverlaySnapshot.NodeBox> boxes, Set<Long> seen,
            WiringOverlaySnapshot.NodeKind kind, int x, int y, int z) {
        long key = packPos(x, y, z);
        if (seen.add(key)) {
            boxes.add(new WiringOverlaySnapshot.NodeBox(kind, x, y, z));
        }
    }

    private static boolean addEdgeUnique(List<WiringOverlaySnapshot.Edge> edges, Set<String> seenKeys,
            WiringOverlaySnapshot.EdgeType type, double x1, double y1, double z1,
            double x2, double y2, double z2, boolean dashed) {
        int ax = (int) Math.round(x1 * 4.0D);
        int ay = (int) Math.round(y1 * 4.0D);
        int az = (int) Math.round(z1 * 4.0D);
        int bx = (int) Math.round(x2 * 4.0D);
        int by = (int) Math.round(y2 * 4.0D);
        int bz = (int) Math.round(z2 * 4.0D);

        String key;
        if (ax < bx || (ax == bx && (ay < by || (ay == by && az <= bz)))) {
            key = type.ordinal() + ":" + ax + "," + ay + "," + az + "->" + bx + "," + by + "," + bz;
        } else {
            key = type.ordinal() + ":" + bx + "," + by + "," + bz + "->" + ax + "," + ay + "," + az;
        }
        if (seenKeys.add(key)) {
            edges.add(new WiringOverlaySnapshot.Edge(type, x1, y1, z1, x2, y2, z2, dashed));
            return true;
        }
        return false;
    }

    private static double[] getWireAnchor(TileEntityElectricalWiring ew) {
        try {
            Vec3 pos = ew.getWirePos();
            if (pos != null) {
                return new double[] {
                        ew.xCoord + 0.5D + pos.getX(),
                        ew.yCoord + 0.5D + pos.getY(),
                        ew.zCoord + 0.5D + pos.getZ()
                };
            }
        } catch (Throwable ignored) {
        }
        return new double[] { ew.xCoord + 0.5D, ew.yCoord + 0.5D, ew.zCoord + 0.5D };
    }

    private static TileEntityElectricalWiring resolveConnectedWiring(World world, Connection c) {
        try {
            if (c.type == ConnectionType.TO_ENTITY) {
                return TileEntityElectricalWiring.getWireEntity(world, c.x, c.y, c.z);
            }
            TileEntity te = world.getTileEntity(c.x, c.y, c.z);
            if (te instanceof TileEntityElectricalWiring) {
                return (TileEntityElectricalWiring) te;
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    private static List<TileEntityElectricalWiring> findDirectConnectorsTo(World world, int tx, int ty, int tz) {
        List<TileEntityElectricalWiring> found = new ArrayList<>();
        try {
            List<?> loaded = world.loadedTileEntityList;
            for (int i = 0; i < loaded.size(); i++) {
                Object obj = loaded.get(i);
                if (!(obj instanceof TileEntityElectricalWiring)) {
                    continue;
                }
                TileEntityElectricalWiring ew = (TileEntityElectricalWiring) obj;
                if (ew.isInvalid()) {
                    continue;
                }
                List<Connection> conns = ew.getConnectionList();
                if (conns == null) {
                    continue;
                }
                for (int j = 0; j < conns.size(); j++) {
                    Connection c = conns.get(j);
                    if (c != null && c.type == ConnectionType.DIRECT && c.x == tx && c.y == ty && c.z == tz) {
                        found.add(ew);
                        break;
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        return found;
    }

    private static List<int[]> collectWirelessPeers(World world, int dimId, int channel,
            int originX, int originY, int originZ) {
        List<int[]> result = new ArrayList<>();
        Set<Long> seen = new HashSet<>();
        seen.add(packPos(originX, originY, originZ));

        // 1. クライアントにロード済みの TileEntitySC_Wireless
        try {
            List<?> loaded = world.loadedTileEntityList;
            for (int i = 0; i < loaded.size(); i++) {
                Object obj = loaded.get(i);
                if (!(obj instanceof TileEntitySignalConverter.TileEntitySC_Wireless)) {
                    continue;
                }
                TileEntitySignalConverter.TileEntitySC_Wireless te =
                        (TileEntitySignalConverter.TileEntitySC_Wireless) obj;
                if (te.isInvalid() || te.getChannel() != channel) {
                    continue;
                }
                long key = packPos(te.xCoord, te.yCoord, te.zCoord);
                if (seen.add(key)) {
                    result.add(new int[] { te.xCoord, te.yCoord, te.zCoord });
                }
            }
        } catch (Throwable ignored) {
        }

        // 2. CrossTie 導入サーバーからの補完キャッシュ（描画範囲外含む）
        synchronized (SERVER_CACHE_LOCK) {
            if (serverCacheDim == dimId) {
                List<int[]> serverList = SERVER_WIRELESS_CACHE.get(Integer.valueOf(channel));
                if (serverList != null) {
                    for (int i = 0; i < serverList.size(); i++) {
                        int[] pos = serverList.get(i);
                        long key = packPos(pos[0], pos[1], pos[2]);
                        if (seen.add(key)) {
                            result.add(pos);
                        }
                    }
                }
            }
        }

        return result;
    }

    private static void requestServerWirelessIfNeeded(int dimId, int ox, int oy, int oz, int channel) {
        long now = System.currentTimeMillis();
        synchronized (SERVER_CACHE_LOCK) {
            if (serverCacheDim != dimId) {
                SERVER_WIRELESS_CACHE.clear();
                LAST_WIRELESS_QUERY_MS.clear();
                serverCacheDim = dimId;
            }
            Long prev = LAST_WIRELESS_QUERY_MS.get(Integer.valueOf(channel));
            if (prev != null && (now - prev) < WIRELESS_QUERY_INTERVAL_MS) {
                return;
            }
            LAST_WIRELESS_QUERY_MS.put(Integer.valueOf(channel), now);
        }
        try {
            CrossTiePacketHandler.INSTANCE.sendToServer(
                    new MessageQueryWirelessLinks(dimId, ox, oy, oz, channel));
        } catch (Throwable ignored) {
        }
    }

    @SuppressWarnings("unchecked")
    private static TargetHit raycastTarget(World world, EntityLivingBase viewer, float partialTicks) {
        net.minecraft.util.Vec3 eye = viewer.getPosition(partialTicks);
        net.minecraft.util.Vec3 look = viewer.getLook(partialTicks);
        net.minecraft.util.Vec3 end = eye.addVector(
                look.xCoord * RAYCAST_RANGE,
                look.yCoord * RAYCAST_RANGE,
                look.zCoord * RAYCAST_RANGE);

        MovingObjectPosition blockHit = world.rayTraceBlocks(
                net.minecraft.util.Vec3.createVectorHelper(eye.xCoord, eye.yCoord, eye.zCoord),
                net.minecraft.util.Vec3.createVectorHelper(end.xCoord, end.yCoord, end.zCoord),
                false);
        double bestDistSq = RAYCAST_RANGE * RAYCAST_RANGE;
        if (blockHit != null && blockHit.hitVec != null) {
            bestDistSq = eye.squareDistanceTo(blockHit.hitVec);
        }

        // EntityElectricalWiring のレイキャスト（ATC地上子等）
        EntityElectricalWiring bestEntity = null;
        AxisAlignedBB searchBox = viewer.boundingBox
                .addCoord(look.xCoord * RAYCAST_RANGE, look.yCoord * RAYCAST_RANGE, look.zCoord * RAYCAST_RANGE)
                .expand(1.0D, 1.0D, 1.0D);
        List<Entity> entities = world.getEntitiesWithinAABBExcludingEntity(viewer, searchBox);
        for (int i = 0; i < entities.size(); i++) {
            Entity e = entities.get(i);
            if (!(e instanceof EntityElectricalWiring) || e.isDead) {
                continue;
            }
            AxisAlignedBB bb = e.boundingBox.expand(0.25D, 0.25D, 0.25D);
            MovingObjectPosition mop = bb.calculateIntercept(eye, end);
            if (mop != null && mop.hitVec != null) {
                double dSq = eye.squareDistanceTo(mop.hitVec);
                if (dSq < bestDistSq) {
                    bestDistSq = dSq;
                    bestEntity = (EntityElectricalWiring) e;
                }
            }
        }

        if (bestEntity != null) {
            return new TargetHit(bestEntity);
        }
        if (blockHit != null && blockHit.typeOfHit == MovingObjectPosition.MovingObjectType.BLOCK) {
            TileEntity te = world.getTileEntity(blockHit.blockX, blockHit.blockY, blockHit.blockZ);
            if (te instanceof TileEntityElectricalWiring || te instanceof IProvideElectricity) {
                return new TargetHit(blockHit.blockX, blockHit.blockY, blockHit.blockZ);
            }
        }
        return null;
    }

    private static long packPos(int x, int y, int z) {
        return (((long) x & 0x3FFFFFFL) << 38) | (((long) z & 0x3FFFFFFL) << 12) | ((long) y & 0xFFFL);
    }

    private static final class BfsNode {
        final TileEntityElectricalWiring tile;
        final int depth;

        BfsNode(TileEntityElectricalWiring tile, int depth) {
            this.tile = tile;
            this.depth = depth;
        }
    }

    private static final class TargetHit {
        final int x;
        final int y;
        final int z;
        final int entityId;
        final EntityElectricalWiring entity;

        TargetHit(int x, int y, int z) {
            this.x = x;
            this.y = y;
            this.z = z;
            this.entityId = -1;
            this.entity = null;
        }

        TargetHit(EntityElectricalWiring entity) {
            this.x = entity.tileEW != null ? entity.tileEW.xCoord : 0;
            this.y = entity.tileEW != null ? entity.tileEW.yCoord : 0;
            this.z = entity.tileEW != null ? entity.tileEW.zCoord : 0;
            this.entityId = entity.getEntityId();
            this.entity = entity;
        }
    }
}
