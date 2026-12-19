package net.suzumiya.crosstie.client.dh;

import jp.ngt.rtm.electric.TileEntityElectricalWiring;
import jp.ngt.rtm.electric.TileEntityInsulator;
import net.minecraft.block.Block;
import net.minecraft.init.Blocks;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.tileentity.TileEntityCommandBlock;

import java.lang.reflect.Field;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

/**
 * {@code World#getBlock} / {@code getBlockMetadata} / {@code getTileEntity} への超軽量 ThreadLocal フック。
 *
 * <ul>
 *   <li><b>録画モード (Read-Set Recording)</b>: クライアントにロード済みチャンクで JS モデルを初回焼き込みする際、
 *       JS が実際にアクセスした座標群 (最大 64 座標) を自動記録する。</li>
 *   <li><b>再生モード (Virtual Override)</b>: DH アンロード領域で JS モデルを再焼き込みする際、
 *       同期済み／キャッシュ済みのブロック・コマンドブロック・碍子状態を返すことで
 *       {@code air}/{@code null} 誤判定（柱消滅・エラーチャット誤爆）を完全に防ぐ。</li>
 * </ul>
 *
 * <p>通常フレームでは {@link #ACTIVE_CONTEXT} が {@code null} のため 1 回の null チェックのみで通過し、
 * オーバーヘッドは実質ゼロ。</p>
 */
public final class DhWorldReadSetHook {

    public static final int MAX_READ_SET_COORDS = 64;

    public static final byte TE_KIND_NONE = 0;
    public static final byte TE_KIND_COMMAND_BLOCK = 1;
    public static final byte TE_KIND_INSULATOR = 2;

    /** 1 座標分の同期・永続スナップショット */
    public static final class BlockSnapshot {
        public final int x;
        public final int y;
        public final int z;
        public final String blockName;
        public final int meta;
        public final byte teKind;
        public final String commandText;
        public final boolean activated;
        public final int wiringSignal;

        public BlockSnapshot(int x, int y, int z, String blockName, int meta,
                             byte teKind, String commandText, boolean activated, int wiringSignal) {
            this.x = x;
            this.y = y;
            this.z = z;
            this.blockName = blockName != null ? blockName : "minecraft:air";
            this.meta = meta;
            this.teKind = teKind;
            this.commandText = commandText != null ? commandText : "";
            this.activated = activated;
            this.wiringSignal = wiringSignal;
        }
    }

    public static final class Context {
        final boolean recording;
        final Set<Long> recordedCoords;
        final Map<Long, BlockSnapshot> overrides;
        final Map<Long, TileEntity> virtualTiles;

        Context(boolean recording, Map<Long, BlockSnapshot> overrides) {
            this.recording = recording;
            this.recordedCoords = recording ? new LinkedHashSet<Long>() : null;
            this.overrides = overrides;
            this.virtualTiles = (overrides != null) ? new HashMap<Long, TileEntity>() : null;
        }
    }

    private static final ThreadLocal<Context> ACTIVE_CONTEXT = new ThreadLocal<Context>();

    private static volatile boolean wiringSignalFieldChecked = false;
    private static volatile Field wiringSignalField = null;

    private DhWorldReadSetHook() {
    }

    public static long packBlockPos(int x, int y, int z) {
        return (((long) x & 0x3FFFFFFL) << 38) | (((long) z & 0x3FFFFFFL) << 12) | ((long) y & 0xFFFL);
    }

    public static int unpackX(long packed) {
        return (int) (packed >> 38);
    }

    public static int unpackY(long packed) {
        return (int) (packed << 52 >> 52);
    }

    public static int unpackZ(long packed) {
        return (int) (packed << 26 >> 38);
    }

    public static Context getActiveContext() {
        return ACTIVE_CONTEXT.get();
    }

    public static void beginRecording() {
        ACTIVE_CONTEXT.set(new Context(true, null));
    }

    public static long[] endRecording() {
        Context ctx = ACTIVE_CONTEXT.get();
        ACTIVE_CONTEXT.remove();
        if (ctx == null || ctx.recordedCoords == null || ctx.recordedCoords.isEmpty()) {
            return null;
        }
        int size = ctx.recordedCoords.size();
        long[] arr = new long[size];
        int idx = 0;
        for (Long pos : ctx.recordedCoords) {
            arr[idx++] = pos.longValue();
        }
        return arr;
    }

    public static void beginOverride(Map<Long, BlockSnapshot> snapshotMap) {
        ACTIVE_CONTEXT.set(new Context(false, snapshotMap));
    }

    public static void endOverride() {
        ACTIVE_CONTEXT.remove();
    }

    private static final java.util.Set<String> loggedOverrideChecks = new java.util.HashSet<String>();

    /** WorldDhReadSetMixin から呼ばれる: getBlock */
    public static Block interceptGetBlock(int x, int y, int z) {
        Context ctx = ACTIVE_CONTEXT.get();
        if (ctx == null) {
            return null;
        }
        long key = packBlockPos(x, y, z);
        if (ctx.recording) {
            if (ctx.recordedCoords.size() < MAX_READ_SET_COORDS) {
                ctx.recordedCoords.add(Long.valueOf(key));
            }
            return null;
        }
        if (ctx.overrides != null) {
            BlockSnapshot snap = ctx.overrides.get(Long.valueOf(key));
            if (snap != null) {
                Block b = Block.getBlockFromName(snap.blockName);
                Block res = b != null ? b : Blocks.air;
                if (net.suzumiya.crosstie.CrossTieConfig.farProxyDebugLogging && loggedOverrideChecks.size() < 16) {
                    String msg = "HIT (" + x + "," + y + "," + z + ") name=" + snap.blockName + " -> "
                            + (res != null ? res.getClass().getSimpleName() + "@" + res.getUnlocalizedName() : "null");
                    if (loggedOverrideChecks.add(msg)) {
                        net.suzumiya.crosstie.CrossTie.LOGGER.info("[CrossTie-DH-ReadSet] {}", msg);
                    }
                }
                return res;
            } else if (net.suzumiya.crosstie.CrossTieConfig.farProxyDebugLogging && loggedOverrideChecks.size() < 16
                    && !ctx.overrides.isEmpty()) {
                String msg = "MISS (" + x + "," + y + "," + z + ") ovrSize=" + ctx.overrides.size();
                if (loggedOverrideChecks.add(msg)) {
                    net.suzumiya.crosstie.CrossTie.LOGGER.info("[CrossTie-DH-ReadSet] {}", msg);
                }
            }
        }
        return null;
    }

    /** WorldDhReadSetMixin から呼ばれる: getBlockMetadata (-1 は非介入) */
    public static int interceptGetBlockMetadata(int x, int y, int z) {
        Context ctx = ACTIVE_CONTEXT.get();
        if (ctx == null) {
            return -1;
        }
        long key = packBlockPos(x, y, z);
        if (ctx.recording) {
            if (ctx.recordedCoords.size() < MAX_READ_SET_COORDS) {
                ctx.recordedCoords.add(Long.valueOf(key));
            }
            return -1;
        }
        if (ctx.overrides != null) {
            BlockSnapshot snap = ctx.overrides.get(Long.valueOf(key));
            if (snap != null) {
                return snap.meta;
            }
        }
        return -1;
    }

    /** WorldDhReadSetMixin から呼ばれる: getTileEntity (null は非介入。オーバーライド時はダミーTEまたは実TE) */
    public static TileEntity interceptGetTileEntity(int x, int y, int z) {
        Context ctx = ACTIVE_CONTEXT.get();
        if (ctx == null) {
            return null;
        }
        long key = packBlockPos(x, y, z);
        if (ctx.recording) {
            if (ctx.recordedCoords.size() < MAX_READ_SET_COORDS) {
                ctx.recordedCoords.add(Long.valueOf(key));
            }
            return null;
        }
        if (ctx.overrides != null) {
            Long boxed = Long.valueOf(key);
            BlockSnapshot snap = ctx.overrides.get(boxed);
            if (snap != null && snap.teKind != TE_KIND_NONE) {
                TileEntity cached = ctx.virtualTiles.get(boxed);
                if (cached != null) {
                    return cached;
                }
                TileEntity created = createVirtualTileEntity(snap);
                if (created != null) {
                    ctx.virtualTiles.put(boxed, created);
                }
                return created;
            }
        }
        return null;
    }

    private static TileEntity createVirtualTileEntity(BlockSnapshot snap) {
        try {
            if (snap.teKind == TE_KIND_COMMAND_BLOCK) {
                TileEntityCommandBlock cb = new TileEntityCommandBlock();
                cb.xCoord = snap.x;
                cb.yCoord = snap.y;
                cb.zCoord = snap.z;
                cb.func_145993_a().func_145752_a(snap.commandText);
                return cb;
            }
            if (snap.teKind == TE_KIND_INSULATOR) {
                TileEntityInsulator ins = new TileEntityInsulator();
                ins.xCoord = snap.x;
                ins.yCoord = snap.y;
                ins.zCoord = snap.z;
                ins.isActivated = snap.activated;
                setWiringSignalIfPresent(ins, snap.wiringSignal);
                return ins;
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    public static int readWiringSignalIfPresent(TileEntityElectricalWiring te) {
        Field f = resolveWiringSignalField();
        if (f == null || te == null) {
            return 0;
        }
        try {
            return f.getInt(te);
        } catch (Throwable ignored) {
            return 0;
        }
    }

    public static void setWiringSignalIfPresent(TileEntityElectricalWiring te, int val) {
        Field f = resolveWiringSignalField();
        if (f == null || te == null) {
            return;
        }
        try {
            f.setInt(te, val);
        } catch (Throwable ignored) {
        }
    }

    private static Field resolveWiringSignalField() {
        if (!wiringSignalFieldChecked) {
            wiringSignalFieldChecked = true;
            try {
                Field f = TileEntityElectricalWiring.class.getDeclaredField("signal");
                f.setAccessible(true);
                wiringSignalField = f;
            } catch (Throwable ignored) {
                wiringSignalField = null;
            }
        }
        return wiringSignalField;
    }
}
