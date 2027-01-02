package net.suzumiya.crosstie.server;

import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.TickEvent;
import jp.ngt.ngtlib.block.TileEntityCustom;
import net.minecraft.block.Block;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.init.Blocks;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.server.MinecraftServer;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.ChatComponentText;
import net.minecraft.util.ChatComponentTranslation;
import net.minecraft.util.ChatStyle;
import net.minecraft.util.EnumChatFormatting;
import net.minecraft.world.World;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.chunk.storage.ExtendedBlockStorage;
import net.suzumiya.crosstie.CrossTie;
import net.suzumiya.crosstie.network.CrossTiePacketHandler;
import net.suzumiya.crosstie.network.MessageMcteLightSync;
import net.suzumiya.crosstie.server.dh.DistantHorizonsChunkSync;

import java.lang.ref.WeakReference;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

/**
 * MCTE のブロック編集・パケット処理に適用されるスレッドセーフ＋Tick分割ブロック適用キュー。
 *
 * <p>
 * WorldEdit-Remastered の {@code SafeWorldEditQueue} と同一の上限値・スロットリング機構を採用し、
 * 非サーバースレッドからのワールド操作の安全化と大規模編集時のサーバーフリーズ防止を実現する。
 * </p>
 */
public final class SafeMcteQueue {

    public static final SafeMcteQueue INSTANCE = new SafeMcteQueue();

    /** 1tick内で即時適用を許可するブロック数(小規模編集は0遅延)。 */
    public static final int IMMEDIATE_LIMIT_PER_TICK = 4096;
    /** 通常時の1tickあたり最大キュー消化ブロック数。 */
    public static final int MAX_DRAIN_PER_TICK = 12000;
    /** 高負荷(TPS低下)時の1tickあたり最大キュー消化ブロック数。 */
    public static final int THROTTLED_DRAIN_PER_TICK = 1024;
    /** 通常時の1tick内時間予算(10ms)。 */
    public static final long TICK_BUDGET_NS = 10_000_000L;
    /** 高負荷時の1tick内時間予算(2ms)。 */
    public static final long THROTTLED_BUDGET_NS = 2_000_000L;
    /** 前回tickからの間隔がこれ(75ms)を超えていればサーバー高負荷とみなし自動スロットリング。 */
    public static final long HIGH_LOAD_TICK_INTERVAL_NS = 75_000_000L;
    /** ヒープ使用率がこの割合を超えている間は即時適用を抑え、消化量も制限してOOMを防止。 */
    public static final double MEMORY_THROTTLE_THRESHOLD = 0.85;
    /** 進捗通知の間隔(5秒)。 */
    public static final long PROGRESS_INTERVAL_MS = 5000L;

    /** 通常時の1tick内ライト再計算予算(2.5ms)。 */
    private static final long LIGHT_BUDGET_NS = 2_500_000L;
    /** 高負荷時の1tick内ライト再計算予算(1ms)。 */
    private static final long THROTTLED_LIGHT_BUDGET_NS = 1_000_000L;
    /** 通常時の1tickあたり最大ライト再計算座標数。 */
    private static final int MAX_LIGHT_UPDATES_PER_TICK = 256;
    /** 高負荷時の1tickあたり最大ライト再計算座標数。 */
    private static final int THROTTLED_LIGHT_UPDATES_PER_TICK = 64;
    /** 1tickあたりクライアントへ軽量同期する最大チャンクセクション数。 */
    private static final int MAX_LIGHT_SYNC_SECTIONS_PER_TICK = 16;

    /** 1ページあたりのブロック数 (2048要素)。 */
    private static final int PAGE_SIZE = 2048;
    /** 再利用プールに保持する最大ページ数 (最大 ~13万ブロック分を再利用)。 */
    private static final int MAX_POOLED_PAGES = 64;

    /** 1操作分の進捗トラッカー。 */
    public static final class BatchProgress {
        final WeakReference<EntityPlayer> playerRef;
        final String operationLabel;
        final AtomicLong total = new AtomicLong(0);
        final AtomicLong done = new AtomicLong(0);
        final AtomicBoolean completed = new AtomicBoolean(false);
        final AtomicBoolean warnedBlacklist = new AtomicBoolean(false);
        final AtomicLong lastNotifyMs = new AtomicLong(System.currentTimeMillis());
        volatile boolean queued = false;

        BatchProgress(EntityPlayer player, String operationLabel) {
            this.playerRef = new WeakReference<EntityPlayer>(player);
            this.operationLabel = operationLabel;
        }

        void notifyProgressIfNeeded(long now) {
            if (!queued || completed.get()) {
                return;
            }
            long prev = lastNotifyMs.get();
            if (now - prev < PROGRESS_INTERVAL_MS) {
                return;
            }
            long d = done.get();
            long t = total.get();
            if (t <= 0 || d >= t) {
                return;
            }
            if (lastNotifyMs.compareAndSet(prev, now)) {
                int pct = (int) (100L * d / t);
                sendTranslatedToPlayer(EnumChatFormatting.GRAY, "crosstie.mcte.progress", operationLabel, pct, d, t);
            }
        }

        void notifyCompleteIfNeeded() {
            if (!queued) {
                return;
            }
            long d = done.get();
            long t = total.get();
            if (d >= t && t > 0 && completed.compareAndSet(false, true)) {
                sendTranslatedToPlayer(EnumChatFormatting.GREEN, "crosstie.mcte.complete", operationLabel, d, t);
            }
        }

        void notifyBlacklistBlocked(Block block) {
            if (warnedBlacklist.compareAndSet(false, true)) {
                sendTranslatedToPlayer(EnumChatFormatting.RED, "crosstie.mcte.blacklist_blocked",
                        MctePlaceBlacklistManager.getDisplayName(block));
            }
        }

        private void sendTranslatedToPlayer(EnumChatFormatting color, String langKey, Object... args) {
            EntityPlayer p = playerRef.get();
            if (p != null) {
                try {
                    ChatComponentText root = new ChatComponentText("[CrossTie-MCTE] ");
                    root.setChatStyle(new ChatStyle().setColor(EnumChatFormatting.DARK_AQUA));
                    ChatComponentTranslation body = new ChatComponentTranslation(langKey, args);
                    body.setChatStyle(new ChatStyle().setColor(color));
                    root.appendSibling(body);
                    p.addChatMessage(root);
                } catch (RuntimeException ignored) {
                    // 無視
                }
            }
        }
    }

    /** プリミティブ配列ベースの軽量キューページ。 */
    private static final class EditPage {
        final long[] pos = new long[PAGE_SIZE];
        final long[] state = new long[PAGE_SIZE];
        final short[] worldSlots = new short[PAGE_SIZE];
        final BatchProgress[] batches = new BatchProgress[PAGE_SIZE];
        NBTTagCompound[] nbts;
        int writeIdx;
        int readIdx;
        EditPage next;

        void reset() {
            Arrays.fill(batches, 0, writeIdx, null);
            if (nbts != null) {
                Arrays.fill(nbts, 0, writeIdx, null);
            }
            writeIdx = 0;
            readIdx = 0;
            next = null;
        }
    }

    private static final ThreadLocal<BatchProgress> CURRENT_BATCH = new ThreadLocal<BatchProgress>();

    private final Object queueLock = new Object();
    private EditPage headPage;
    private EditPage tailPage;
    private final ArrayDeque<EditPage> pagePool = new ArrayDeque<EditPage>(MAX_POOLED_PAGES);
    private final List<WeakReference<World>> worldTable = new ArrayList<WeakReference<World>>();
    private final Map<World, Short> worldSlotMap = new IdentityHashMap<World, Short>();

    private final Object lightLock = new Object();
    private final Map<World, LinkedHashSet<Long>> pendingLightMap = new IdentityHashMap<World, LinkedHashSet<Long>>();
    private final Map<World, LinkedHashSet<Long>> dirtyLightSections = new IdentityHashMap<World, LinkedHashSet<Long>>();

    private final ConcurrentLinkedQueue<Runnable> taskQueue = new ConcurrentLinkedQueue<Runnable>();
    private final AtomicInteger pendingCount = new AtomicInteger(0);
    private volatile Thread serverThread;
    private int immediateCountThisTick = 0;
    private long lastTickNs = 0L;

    private SafeMcteQueue() {
    }

    /** サーバースレッドを起動時に明示バインドする。 */
    public void bindServerThread(Thread thread) {
        if (thread != null) {
            this.serverThread = thread;
        }
    }

    /** 現在のスレッドがサーバースレッドかどうか判定する。 */
    public boolean isOnServerThread() {
        Thread st = this.serverThread;
        return st != null && Thread.currentThread() == st;
    }

    /** MCTE操作開始時に実行プレイヤーと操作名を紐づける。 */
    public static void beginBatch(EntityPlayer player, String operationName) {
        if (player == null) {
            CURRENT_BATCH.remove();
            return;
        }
        String label = (operationName == null || operationName.isEmpty()) ? "MCTE edit" : operationName;
        CURRENT_BATCH.set(new BatchProgress(player, label));
    }

    /** MCTE操作終了時にコンテキストを解除する。 */
    public static void endBatch() {
        CURRENT_BATCH.remove();
    }

    /**
     * ブロック以外のワールド操作をサーバースレッド上で安全に実行する。
     * サーバースレッドなら即座に実行し、別スレッドならキュー経由で次tickに実行する。
     */
    public void runOnServerThread(Runnable task) {
        if (task == null) {
            return;
        }
        if (isOnServerThread()) {
            task.run();
        } else {
            taskQueue.add(task);
        }
    }

    /**
     * ブロック変更をスレッドセーフに適用またはキュー投入する（ブラックリスト判定あり）。
     */
    public boolean submit(World world, int x, int y, int z, Block block, int meta, NBTTagCompound nbt, boolean updateLight) {
        return submitInternal(world, x, y, z, block, meta, nbt, updateLight, false);
    }

    /**
     * Undo 復元用にブラックリストをバイパスしてブロック変更を適用またはキュー投入する。
     */
    public boolean submitForUndo(World world, int x, int y, int z, Block block, int meta, NBTTagCompound nbt, boolean updateLight) {
        return submitInternal(world, x, y, z, block, meta, nbt, updateLight, true);
    }

    private boolean submitInternal(World world, int x, int y, int z, Block block, int meta, NBTTagCompound nbt,
            boolean updateLight, boolean bypassBlacklist) {
        if (world == null || world.isRemote || block == null) {
            return false;
        }
        BatchProgress batch = CURRENT_BATCH.get();
        if (!bypassBlacklist && MctePlaceBlacklistManager.isBlacklisted(block)) {
            if (batch != null) {
                batch.notifyBlacklistBlocked(block);
            }
            return false;
        }
        boolean onServerThread = isOnServerThread();

        // サーバースレッド上かつキュー空かつ1tick上限内かつメモリ余裕ありなら即時適用(0遅延)
        if (onServerThread
                && pendingCount.get() == 0
                && immediateCountThisTick < IMMEDIATE_LIMIT_PER_TICK
                && !isMemoryHigh()) {
            immediateCountThisTick++;
            if (batch != null) {
                batch.total.incrementAndGet();
                batch.done.incrementAndGet();
            }
            return applyBlockDirectly(world, null, x, y, z, block, meta, nbt, updateLight);
        }

        final int blockId = Block.getIdFromBlock(block);
        // 座標・ブロックIDが26bit/12bit/16bitの範囲外なら安全のためフォールバックタスクへ
        if (y < 0 || y >= 4096 || x < -33554432 || x > 33554431 || z < -33554432 || z > 33554431
                || blockId < 0 || blockId > 0xFFFF) {
            final WeakReference<World> wRef = new WeakReference<World>(world);
            final NBTTagCompound nbtCopy = (nbt != null) ? (NBTTagCompound) nbt.copy() : null;
            runOnServerThread(new Runnable() {
                @Override
                public void run() {
                    World w = wRef.get();
                    if (w != null) {
                        applyBlockDirectly(w, null, x, y, z, block, meta, nbtCopy, updateLight);
                    }
                }
            });
            return true;
        }

        long packedPos = packPos(x, y, z);
        long packedState = packState(blockId, meta, updateLight);
        NBTTagCompound nbtCopy = (nbt != null) ? (NBTTagCompound) nbt.copy() : null;

        if (batch != null) {
            batch.queued = true;
            batch.total.incrementAndGet();
        }

        enqueuePacked(world, packedPos, packedState, batch, nbtCopy);
        return true;
    }

    private void enqueuePacked(World world, long packedPos, long packedState, BatchProgress batch, NBTTagCompound nbt) {
        synchronized (queueLock) {
            short slot = getOrRegisterWorldSlotLocked(world);
            EditPage page = tailPage;
            if (page == null || page.writeIdx >= PAGE_SIZE) {
                EditPage next = allocPageLocked();
                if (tailPage == null) {
                    headPage = next;
                    tailPage = next;
                } else {
                    tailPage.next = next;
                    tailPage = next;
                }
                page = next;
            }
            int idx = page.writeIdx++;
            page.pos[idx] = packedPos;
            page.state[idx] = packedState;
            page.worldSlots[idx] = slot;
            page.batches[idx] = batch;
            if (nbt != null) {
                if (page.nbts == null) {
                    page.nbts = new NBTTagCompound[PAGE_SIZE];
                }
                page.nbts[idx] = nbt;
            }
            pendingCount.incrementAndGet();
        }
    }

    private short getOrRegisterWorldSlotLocked(World world) {
        Short existing = worldSlotMap.get(world);
        if (existing != null) {
            return existing.shortValue();
        }
        // GCされた古いスロットがあれば再利用
        for (int i = 0; i < worldTable.size(); i++) {
            if (worldTable.get(i).get() == null) {
                worldTable.set(i, new WeakReference<World>(world));
                short slot = (short) i;
                worldSlotMap.put(world, slot);
                return slot;
            }
        }
        short slot = (short) worldTable.size();
        worldTable.add(new WeakReference<World>(world));
        worldSlotMap.put(world, slot);
        return slot;
    }

    private World getWorldBySlot(short slot) {
        synchronized (queueLock) {
            int idx = slot & 0xFFFF;
            if (idx >= worldTable.size()) {
                return null;
            }
            return worldTable.get(idx).get();
        }
    }

    private EditPage allocPageLocked() {
        EditPage p = pagePool.pollFirst();
        return (p != null) ? p : new EditPage();
    }

    private void recyclePageLocked(EditPage page) {
        page.reset();
        if (pagePool.size() < MAX_POOLED_PAGES) {
            pagePool.addFirst(page);
        }
    }

    private static long packPos(int x, int y, int z) {
        return (((long) (x & 0x3FFFFFF)) << 38)
                | (((long) (z & 0x3FFFFFF)) << 12)
                | (y & 0xFFFL);
    }

    private static long packState(int id, int data, boolean updateLight) {
        return (((long) (id & 0xFFFF)) << 17)
                | (((long) (data & 0xFFFF)) << 1)
                | (updateLight ? 1L : 0L);
    }

    private static boolean isMemoryHigh() {
        Runtime rt = Runtime.getRuntime();
        long max = rt.maxMemory();
        if (max <= 0 || max == Long.MAX_VALUE) {
            return false;
        }
        long used = rt.totalMemory() - rt.freeMemory();
        return ((double) used / (double) max) >= MEMORY_THROTTLE_THRESHOLD;
    }

    public int getPendingCount() {
        return pendingCount.get();
    }

    public void clear() {
        synchronized (queueLock) {
            EditPage p = headPage;
            while (p != null) {
                EditPage next = p.next;
                recyclePageLocked(p);
                p = next;
            }
            headPage = null;
            tailPage = null;
            worldSlotMap.clear();
            worldTable.clear();
            pendingCount.set(0);
        }
        taskQueue.clear();
        synchronized (lightLock) {
            pendingLightMap.clear();
            dirtyLightSections.clear();
        }
        immediateCountThisTick = 0;
    }

    private void enqueueLightUpdate(World world, int x, int y, int z) {
        if (world == null || world.isRemote || y < 0 || y >= 256
                || x < -33554432 || x > 33554431 || z < -33554432 || z > 33554431) {
            return;
        }
        long packed = packPos(x, y, z);
        synchronized (lightLock) {
            LinkedHashSet<Long> set = pendingLightMap.get(world);
            if (set == null) {
                set = new LinkedHashSet<Long>();
                pendingLightMap.put(world, set);
            }
            set.add(packed);
        }
    }

    private void markLightSectionDirtyLocked(World world, int x, int y, int z) {
        int cx = x >> 4;
        int cy = y >> 4;
        int cz = z >> 4;
        if (cy < 0 || cy >= 16) {
            return;
        }
        LinkedHashSet<Long> sections = dirtyLightSections.get(world);
        if (sections == null) {
            sections = new LinkedHashSet<Long>();
            dirtyLightSections.put(world, sections);
        }
        sections.add(packPos(cx, cy, cz));

        int lx = x & 15;
        int ly = y & 15;
        int lz = z & 15;
        if (lx <= 1) sections.add(packPos(cx - 1, cy, cz));
        if (lx >= 14) sections.add(packPos(cx + 1, cy, cz));
        if (ly <= 1 && cy > 0) sections.add(packPos(cx, cy - 1, cz));
        if (ly >= 14 && cy < 15) sections.add(packPos(cx, cy + 1, cz));
        if (lz <= 1) sections.add(packPos(cx, cy, cz - 1));
        if (lz >= 14) sections.add(packPos(cx, cy, cz + 1));
    }

    private static boolean applyBlockDirectly(World world, Chunk preloadedChunk,
            int x, int y, int z, Block newBlock, int data, NBTTagCompound nbt, boolean updateLight) {
        if (newBlock == null) {
            newBlock = Blocks.air;
        }
        Chunk chunk = (preloadedChunk != null) ? preloadedChunk : world.getChunkFromChunkCoords(x >> 4, z >> 4);
        int lx = x & 15;
        int lz = z & 15;
        Block previousBlock = chunk.getBlock(lx, y, lz);

        // 同一ブロック・同一メタデータかつNBT/TileEntityなしなら書き換え・通知をスキップ
        if (nbt == null && !newBlock.hasTileEntity(data)
                && previousBlock == newBlock && chunk.getBlockMetadata(lx, y, lz) == data) {
            return true;
        }

        int prevLightVal = previousBlock.getLightValue(world, x, y, z);
        int prevOpacity = previousBlock.getLightOpacity(world, x, y, z);

        boolean successful = chunk.func_150807_a(lx, y, lz, newBlock, data);
        if (successful) {
            world.markBlockForUpdate(x, y, z);

            if (updateLight) {
                int newLightVal = newBlock.getLightValue(world, x, y, z);
                int newOpacity = newBlock.getLightOpacity(world, x, y, z);
                if (prevLightVal != newLightVal || prevOpacity != newOpacity
                        || (previousBlock == Blocks.air) != (newBlock == Blocks.air)) {
                    INSTANCE.enqueueLightUpdate(world, x, y, z);
                }
            }

            if (newBlock.hasTileEntity(data)) {
                TileEntity tile = world.getTileEntity(x, y, z);
                if (tile != null) {
                    applyTileEntityData(tile, nbt, x, y, z);
                }
            }
        }
        return successful;
    }

    private static void applyTileEntityData(TileEntity tile, NBTTagCompound nbt, int x, int y, int z) {
        int prevX = 0;
        int prevY = 0;
        int prevZ = 0;

        if (nbt != null) {
            NBTTagCompound nbt0 = (NBTTagCompound) nbt.copy();
            prevX = nbt0.getInteger("x");
            prevY = nbt0.getInteger("y");
            prevZ = nbt0.getInteger("z");
            nbt0.setInteger("x", x);
            nbt0.setInteger("y", y);
            nbt0.setInteger("z", z);
            tile.readFromNBT(nbt0);
        }

        if (tile instanceof TileEntityCustom) {
            ((TileEntityCustom) tile).setPos(x, y, z, prevX, prevY, prevZ);
        } else {
            tile.xCoord = x;
            tile.yCoord = y;
            tile.zCoord = z;
        }
    }

    @SubscribeEvent
    public void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        serverThread = Thread.currentThread();
        immediateCountThisTick = 0;

        // P1-12: 平常時（タスク・ブロックキュー・ライト同期すべて空）は nanoTime / isMemoryHigh を呼ばず即リターン
        if (taskQueue.isEmpty() && pendingCount.get() <= 0 && pendingLightMap.isEmpty() && dirtyLightSections.isEmpty()) {
            return;
        }

        long startNs = System.nanoTime();
        boolean highLoad = (lastTickNs != 0L && (startNs - lastTickNs) > HIGH_LOAD_TICK_INTERVAL_NS) || isMemoryHigh();
        lastTickNs = startNs;

        // 汎用サーバースレッドタスクを先に消化
        Runnable task;
        while ((task = taskQueue.poll()) != null) {
            try {
                task.run();
            } catch (Throwable t) {
                CrossTie.LOGGER.warn("SafeMcteQueue task failed: {}", t.getMessage(), t);
            }
            if (System.nanoTime() - startNs >= TICK_BUDGET_NS) {
                break;
            }
        }

        if (pendingCount.get() <= 0) {
            drainLightUpdatesAndSync(highLoad);
            return;
        }

        int maxDrain = highLoad ? THROTTLED_DRAIN_PER_TICK : MAX_DRAIN_PER_TICK;
        long budgetNs = highLoad ? THROTTLED_BUDGET_NS : TICK_BUDGET_NS;
        long nowMs = System.currentTimeMillis();
        int processed = 0;
        BatchProgress lastBatch = null;

        // チャンクキャッシュ (連続する同一チャンクへのハッシュ検索を排除)
        World cachedWorld = null;
        short cachedWorldSlot = -1;
        int cachedCx = Integer.MIN_VALUE;
        int cachedCz = Integer.MIN_VALUE;
        Chunk cachedChunk = null;

        while (processed < maxDrain) {
            // 時間チェックは64ブロックごとに1回に間引いてオーバーヘッドを極小化
            if ((processed & 63) == 0 && processed > 0 && System.nanoTime() - startNs >= budgetNs) {
                break;
            }

            EditPage page;
            int idx;
            synchronized (queueLock) {
                page = headPage;
                if (page == null) {
                    break;
                }
                if (page.readIdx >= page.writeIdx) {
                    headPage = page.next;
                    if (headPage == null) {
                        tailPage = null;
                    }
                    recyclePageLocked(page);
                    continue;
                }
                idx = page.readIdx++;
                pendingCount.decrementAndGet();
            }

            long pPos = page.pos[idx];
            long pState = page.state[idx];
            short wSlot = page.worldSlots[idx];
            BatchProgress batch = page.batches[idx];
            NBTTagCompound nbt = (page.nbts != null) ? page.nbts[idx] : null;
            page.batches[idx] = null;
            if (page.nbts != null) {
                page.nbts[idx] = null;
            }

            if (wSlot != cachedWorldSlot) {
                cachedWorldSlot = wSlot;
                cachedWorld = getWorldBySlot(wSlot);
                cachedChunk = null;
                cachedCx = Integer.MIN_VALUE;
                cachedCz = Integer.MIN_VALUE;
            }

            if (cachedWorld != null) {
                int x = (int) (pPos >> 38);
                int z = (int) ((pPos << 26) >> 38);
                int y = (int) (pPos & 0xFFFL);
                int blockId = (int) ((pState >>> 17) & 0xFFFFL);
                int data = (int) ((pState >>> 1) & 0xFFFFL);
                boolean updateLight = (pState & 1L) != 0L;

                int cx = x >> 4;
                int cz = z >> 4;
                if (cachedChunk == null || cx != cachedCx || cz != cachedCz) {
                    cachedCx = cx;
                    cachedCz = cz;
                    cachedChunk = cachedWorld.getChunkFromChunkCoords(cx, cz);
                }

                try {
                    Block block = Block.getBlockById(blockId);
                    applyBlockDirectly(cachedWorld, cachedChunk, x, y, z, block, data, nbt, updateLight);
                    DistantHorizonsChunkSync.INSTANCE.markChunkDirty(cachedWorld, cx, cz);
                } catch (Throwable t) {
                    CrossTie.LOGGER.warn("SafeMcteQueue failed at ({},{},{}): {}", x, y, z, t.getMessage());
                }
            }

            if (batch != null) {
                batch.done.incrementAndGet();
                if (batch.done.get() >= batch.total.get()) {
                    batch.notifyCompleteIfNeeded();
                } else {
                    lastBatch = batch;
                }
            }
            processed++;

            // ページを使い切ったら即座にリサイクル
            synchronized (queueLock) {
                if (headPage == page && page.readIdx >= page.writeIdx && (page != tailPage || pendingCount.get() == 0)) {
                    headPage = page.next;
                    if (headPage == null) {
                        tailPage = null;
                    }
                    recyclePageLocked(page);
                }
            }
        }

        if (lastBatch != null) {
            lastBatch.notifyProgressIfNeeded(nowMs);
        }

        drainLightUpdatesAndSync(highLoad);
    }

    private void drainLightUpdatesAndSync(boolean highLoad) {
        long lightBudgetNs = highLoad ? THROTTLED_LIGHT_BUDGET_NS : LIGHT_BUDGET_NS;
        int maxLightUpdates = highLoad ? THROTTLED_LIGHT_UPDATES_PER_TICK : MAX_LIGHT_UPDATES_PER_TICK;
        long lightStartNs = System.nanoTime();
        int lightProcessed = 0;

        while (lightProcessed < maxLightUpdates) {
            if ((lightProcessed & 15) == 0 && lightProcessed > 0
                    && System.nanoTime() - lightStartNs >= lightBudgetNs) {
                break;
            }

            World targetWorld = null;
            long packed = 0L;
            synchronized (lightLock) {
                Iterator<Map.Entry<World, LinkedHashSet<Long>>> it = pendingLightMap.entrySet().iterator();
                while (it.hasNext()) {
                    Map.Entry<World, LinkedHashSet<Long>> entry = it.next();
                    targetWorld = entry.getKey();
                    LinkedHashSet<Long> set = entry.getValue();
                    if (set == null || set.isEmpty()) {
                        it.remove();
                        targetWorld = null;
                        continue;
                    }
                    Iterator<Long> coordIt = set.iterator();
                    packed = coordIt.next().longValue();
                    coordIt.remove();
                    if (set.isEmpty()) {
                        it.remove();
                    }
                    break;
                }
            }

            if (targetWorld == null) {
                break;
            }

            int x = (int) (packed >> 38);
            int z = (int) ((packed << 26) >> 38);
            int y = (int) (packed & 0xFFFL);

            try {
                if (targetWorld.blockExists(x, y, z)) {
                    targetWorld.func_147451_t(x, y, z);
                    synchronized (lightLock) {
                        markLightSectionDirtyLocked(targetWorld, x, y, z);
                    }
                }
            } catch (Throwable t) {
                CrossTie.LOGGER.warn("SafeMcteQueue light update failed at ({},{},{}): {}", x, y, z, t.getMessage());
            }
            lightProcessed++;
        }

        flushDirtyLightSections();
    }

    private void flushDirtyLightSections() {
        int synced = 0;
        int viewDistance = 10;
        MinecraftServer server = MinecraftServer.getServer();
        if (server != null && server.getConfigurationManager() != null) {
            viewDistance = server.getConfigurationManager().getViewDistance();
        }
        int syncRadiusChunks = viewDistance + 2;

        while (synced < MAX_LIGHT_SYNC_SECTIONS_PER_TICK) {
            World targetWorld = null;
            long sectionKey = 0L;
            synchronized (lightLock) {
                Iterator<Map.Entry<World, LinkedHashSet<Long>>> it = dirtyLightSections.entrySet().iterator();
                while (it.hasNext()) {
                    Map.Entry<World, LinkedHashSet<Long>> entry = it.next();
                    targetWorld = entry.getKey();
                    LinkedHashSet<Long> set = entry.getValue();
                    if (set == null || set.isEmpty()) {
                        it.remove();
                        targetWorld = null;
                        continue;
                    }
                    Iterator<Long> secIt = set.iterator();
                    sectionKey = secIt.next().longValue();
                    secIt.remove();
                    if (set.isEmpty()) {
                        it.remove();
                    }
                    break;
                }
            }

            if (targetWorld == null) {
                break;
            }

            int cx = (int) (sectionKey >> 38);
            int cz = (int) ((sectionKey << 26) >> 38);
            int cy = (int) (sectionKey & 0xFFFL);

            if (cy < 0 || cy >= 16 || targetWorld.isRemote || targetWorld.playerEntities.isEmpty()) {
                synced++;
                continue;
            }

            Chunk chunk = targetWorld.getChunkFromChunkCoords(cx, cz);
            if (chunk != null && chunk.isChunkLoaded) {
                ExtendedBlockStorage[] storages = chunk.getBlockStorageArray();
                ExtendedBlockStorage storage = storages[cy];
                MessageMcteLightSync pkt = MessageMcteLightSync.create(
                        targetWorld.provider.dimensionId, cx, cz, cy, storage, !targetWorld.provider.hasNoSky);

                @SuppressWarnings("unchecked")
                List<EntityPlayer> players = targetWorld.playerEntities;
                for (int i = 0, len = players.size(); i < len; i++) {
                    EntityPlayer p = players.get(i);
                    if (p instanceof EntityPlayerMP) {
                        int px = ((int) Math.floor(p.posX)) >> 4;
                        int pz = ((int) Math.floor(p.posZ)) >> 4;
                        if (Math.abs(px - cx) <= syncRadiusChunks && Math.abs(pz - cz) <= syncRadiusChunks) {
                            CrossTiePacketHandler.INSTANCE.sendTo(pkt, (EntityPlayerMP) p);
                        }
                    }
                }
            }
            synced++;
        }
    }
}
