package net.suzumiya.crosstie.server.dh;

import cpw.mods.fml.common.Loader;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.TickEvent;
import net.minecraft.world.World;
import net.minecraft.world.WorldServer;
import net.minecraft.world.chunk.Chunk;
import net.minecraftforge.event.world.WorldEvent;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Distant Horizons (DH) 導入時のみ、WorldEdit-Remastered や MCTE などの大量ブロック編集で
 * 変更されたチャンクをデバウンスして DH の {@code SharedApi.INSTANCE.applyChunkUpdate(...)} に通知する同期マネージャ。
 *
 * <p>DH 3.4.x はサーバー側で {@code PlayerInteractEvent} / {@code ChunkEvent.Load} /
 * {@code ChunkDataEvent.Save} のみを監視しているため、コマンドや GUI 経由の大規模ブロック書き換え
 * (WorldEdit / MCTE Fill・Paste・Undo 等) では LOD が更新されず、古い LOD 地形とバニラ地形が
 * 重なって表示が崩れる問題が発生する。本クラスはダーティチャンクを軽量に集約し、
 * 10 tick ごとに最大 8 チャンクずつ DH へ更新通知することで TPS を保ちつつ地形バグを解消する。</p>
 */
public final class DistantHorizonsChunkSync {

    public static final DistantHorizonsChunkSync INSTANCE = new DistantHorizonsChunkSync();

    private static final String DH_MOD_ID = "distanthorizons";
    private static final int FLUSH_INTERVAL_TICKS = 10;
    private static final int MAX_CHUNKS_PER_FLUSH = 8;

    private static boolean initialized = false;
    private static boolean dhAvailable = false;

    private static Method proxyUtilGetLevelWrapper;
    private static Constructor<?> chunkWrapperCtor;
    private static Method chunkWrapperCanSaveChunk;
    private static Object sharedApiInstance;
    private static Method sharedApiApplyChunkUpdate;

    private final Map<WorldServer, Set<Long>> dirtyChunksByWorld = new HashMap<WorldServer, Set<Long>>();
    private int tickCounter = 0;

    private DistantHorizonsChunkSync() {
    }

    private static void ensureInitialized() {
        if (initialized) {
            return;
        }
        initialized = true;
        try {
            if (!Loader.isModLoaded(DH_MOD_ID)) {
                return;
            }
            Class<?> proxyUtilClass = Class.forName("com.seibel.distanthorizons.common.util.ProxyUtil");
            Class<?> levelWrapperIface = Class.forName(
                    "com.seibel.distanthorizons.core.wrapperInterfaces.world.ILevelWrapper");
            Class<?> chunkWrapperClass = Class.forName(
                    "com.seibel.distanthorizons.common.wrappers.chunk.ChunkWrapper");
            Class<?> chunkWrapperIface = Class.forName(
                    "com.seibel.distanthorizons.core.wrapperInterfaces.chunk.IChunkWrapper");
            Class<?> sharedApiClass = Class.forName(
                    "com.seibel.distanthorizons.core.api.internal.SharedApi");

            proxyUtilGetLevelWrapper = proxyUtilClass.getMethod("getLevelWrapper", World.class);
            chunkWrapperCtor = chunkWrapperClass.getConstructor(Chunk.class, levelWrapperIface);
            chunkWrapperCanSaveChunk = chunkWrapperClass.getMethod("canSaveChunk", Chunk.class);

            Field instField = sharedApiClass.getField("INSTANCE");
            sharedApiInstance = instField.get(null);
            sharedApiApplyChunkUpdate = sharedApiClass.getMethod(
                    "applyChunkUpdate", chunkWrapperIface, levelWrapperIface, boolean.class);

            dhAvailable = (sharedApiInstance != null);
        } catch (Throwable ignored) {
            dhAvailable = false;
        }
    }

    public static boolean isAvailable() {
        ensureInitialized();
        return dhAvailable;
    }

    private static long packChunkPos(int cx, int cz) {
        return (((long) cx) << 32) | (cz & 0xFFFFFFFFL);
    }

    /**
     * サーバー側でブロックが変更されたチャンクを DH 更新待ちキューに登録する。
     * DH 未導入時は即座にリターンするためオーバーヘッドはほぼゼロ。
     */
    public void markChunkDirty(World world, int chunkX, int chunkZ) {
        if (!(world instanceof WorldServer) || !isAvailable()) {
            return;
        }
        WorldServer ws = (WorldServer) world;
        long key = packChunkPos(chunkX, chunkZ);
        synchronized (dirtyChunksByWorld) {
            Set<Long> set = dirtyChunksByWorld.get(ws);
            if (set == null) {
                set = new LinkedHashSet<Long>();
                dirtyChunksByWorld.put(ws, set);
            }
            set.add(key);
        }
    }

    @SubscribeEvent
    public void onWorldUnload(WorldEvent.Unload event) {
        if (event.world instanceof WorldServer) {
            synchronized (dirtyChunksByWorld) {
                dirtyChunksByWorld.remove(event.world);
            }
        }
    }

    public void clear() {
        synchronized (dirtyChunksByWorld) {
            dirtyChunksByWorld.clear();
        }
    }

    @SubscribeEvent
    public void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !isAvailable()) {
            return;
        }
        if (++tickCounter < FLUSH_INTERVAL_TICKS) {
            return;
        }
        tickCounter = 0;

        List<WorldServer> worlds;
        synchronized (dirtyChunksByWorld) {
            if (dirtyChunksByWorld.isEmpty()) {
                return;
            }
            worlds = new ArrayList<WorldServer>(dirtyChunksByWorld.keySet());
        }

        int budget = MAX_CHUNKS_PER_FLUSH;
        for (int w = 0; w < worlds.size() && budget > 0; w++) {
            WorldServer ws = worlds.get(w);
            List<Long> batch = new ArrayList<Long>();
            synchronized (dirtyChunksByWorld) {
                Set<Long> set = dirtyChunksByWorld.get(ws);
                if (set == null || set.isEmpty()) {
                    dirtyChunksByWorld.remove(ws);
                    continue;
                }
                Iterator<Long> it = set.iterator();
                while (it.hasNext() && budget > 0) {
                    batch.add(it.next());
                    it.remove();
                    budget--;
                }
                if (set.isEmpty()) {
                    dirtyChunksByWorld.remove(ws);
                }
            }

            if (batch.isEmpty()) {
                continue;
            }

            try {
                Object levelWrapper = proxyUtilGetLevelWrapper.invoke(null, ws);
                if (levelWrapper == null) {
                    continue;
                }
                for (int i = 0; i < batch.size(); i++) {
                    long key = batch.get(i);
                    int cx = (int) (key >> 32);
                    int cz = (int) key;
                    if (!ws.getChunkProvider().chunkExists(cx, cz)) {
                        continue;
                    }
                    Chunk chunk = ws.getChunkFromChunkCoords(cx, cz);
                    if (chunk == null) {
                        continue;
                    }
                    Object canSave = chunkWrapperCanSaveChunk.invoke(null, chunk);
                    if (!Boolean.TRUE.equals(canSave)) {
                        continue;
                    }
                    Object chunkWrapper = chunkWrapperCtor.newInstance(chunk, levelWrapper);
                    sharedApiApplyChunkUpdate.invoke(sharedApiInstance, chunkWrapper, levelWrapper, Boolean.TRUE);
                }
            } catch (Throwable ignored) {
                // DH 側の一時エラーやバージョン差異ではサーバーを落とさない
            }
        }
    }
}
