package net.suzumiya.crosstie.utils;

import jp.ngt.rtm.electric.BlockSignal;
import jp.ngt.rtm.electric.TileEntitySignal;
import jp.ngt.rtm.rail.TileEntityLargeRailCore;
import net.minecraft.block.Block;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.world.World;
import net.suzumiya.crosstie.CrossTieConfig;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * E-2: WebCTC 1.2.1+（Kotlin 刷新版）向け差分スナップショット & O(|positions|) 在線判定ヘルパー。
 *
 * <p>WebCTC JAR へ compileOnly 依存を持たず、初回 1 回のみリフレクション解決してキャッシュする。
 * 解決失敗時や Config 無効時は {@code null} を返し、WebCTC 本体の通常処理へ安全にフォールバックする。</p>
 */
public final class WebCtcV121Helper {

    private static volatile boolean initialized = false;
    private static volatile boolean available = false;

    private static Constructor<?> posIntCtor;
    private static Method posGetX;
    private static Method posGetY;
    private static Method posGetZ;
    private static Method readRailSnapshotMethod;
    private static Method largeRailIsTrainOnRailMethod;
    private static Method signalToDataClassMethod;

    private WebCtcV121Helper() {
    }

    private static boolean ensureInitialized() {
        if (initialized) {
            return available;
        }
        synchronized (WebCtcV121Helper.class) {
            if (initialized) {
                return available;
            }
            initialized = true;
            try {
                Class<?> posIntClass = Class.forName("org.webctc.common.types.PosInt");
                posIntCtor = posIntClass.getConstructor(int.class, int.class, int.class);
                posGetX = posIntClass.getMethod("getX");
                posGetY = posIntClass.getMethod("getY");
                posGetZ = posIntClass.getMethod("getZ");

                Class<?> railCollectorClass = Class.forName("org.webctc.adapter.rtm.RailSnapshotCollectorKt");
                readRailSnapshotMethod = railCollectorClass.getMethod("readRailSnapshot", TileEntity.class);

                Class<?> largeRailDataClass = Class.forName("org.webctc.common.types.rail.LargeRailData");
                largeRailIsTrainOnRailMethod = largeRailDataClass.getMethod("isTrainOnRail");

                Class<?> signalReaderClass = Class.forName("org.webctc.adapter.rtm.SignalStateReaderKt");
                signalToDataClassMethod = signalReaderClass.getDeclaredMethod("toDataClass", TileEntitySignal.class);
                signalToDataClassMethod.setAccessible(true);

                available = true;
            } catch (Throwable t) {
                available = false;
            }
            return available;
        }
    }

    /**
     * WebCTC 1.2.1 {@code RtmWorldSnapshotsKt.collectCurrentRails} の差分更新版。
     * フォールバックすべき場合は {@code null} を返す。
     */
    @SuppressWarnings({ "rawtypes", "unchecked" })
    public static Map collectCurrentRailsFast(World world, Map previous) {
        if (!CrossTieConfig.enableWebCtc121Optimization || world == null || previous == null) {
            return null;
        }
        if (!ensureInitialized()) {
            return null;
        }
        if (WebCtcDirtyTracker.shouldRunFullRailScan()) {
            return null; // 初回および定期セーフティ周期は本体へ委譲
        }

        try {
            Map current = new HashMap(previous);

            // 1. 破壊されたレール座標を削除
            List<Long> removed = WebCtcDirtyTracker.pollRemovedRails();
            for (int i = 0; i < removed.size(); i++) {
                long packed = removed.get(i).longValue();
                Object pos = posIntCtor.newInstance(
                        WebCtcDirtyTracker.unpackX(packed),
                        WebCtcDirtyTracker.unpackY(packed),
                        WebCtcDirtyTracker.unpackZ(packed));
                current.remove(pos);
            }

            // 2. 既存の在線レールがアンロードされていたら 1.2.1 仕様どおりチャンク維持
            for (Iterator it = current.entrySet().iterator(); it.hasNext();) {
                Map.Entry entry = (Map.Entry) it.next();
                Object pos = entry.getKey();
                Object data = entry.getValue();
                if (pos == null || data == null) {
                    continue;
                }
                int x = ((Integer) posGetX.invoke(pos)).intValue();
                int z = ((Integer) posGetZ.invoke(pos)).intValue();
                if (!world.blockExists(x, 64, z)) {
                    Object onRail = largeRailIsTrainOnRailMethod.invoke(data);
                    if (Boolean.TRUE.equals(onRail)) {
                        world.getChunkProvider().loadChunk(x >> 4, z >> 4);
                    }
                }
            }

            // 3. 変化があった TileEntityLargeRailCore のみ再スナップショット
            List<TileEntityLargeRailCore> dirty = WebCtcDirtyTracker.pollDirtyRailsOnly();
            for (int i = 0; i < dirty.size(); i++) {
                TileEntityLargeRailCore core = dirty.get(i);
                if (core == null || core.isInvalid() || core.getWorldObj() != world) {
                    continue;
                }
                Object snap = readRailSnapshotMethod.invoke(null, core);
                if (snap != null) {
                    Object pos = posIntCtor.newInstance(core.xCoord, core.yCoord, core.zCoord);
                    current.put(pos, snap);
                }
            }
            return current;
        } catch (Throwable t) {
            return null;
        }
    }

    /**
     * WebCTC 1.2.1 {@code RtmWorldSnapshotsKt.collectCurrentSignals} の差分更新版。
     * フォールバックすべき場合は {@code null} を返す。
     */
    @SuppressWarnings({ "rawtypes", "unchecked" })
    public static Map collectCurrentSignalsFast(World world, Map previous) {
        if (!CrossTieConfig.enableWebCtc121Optimization || world == null || previous == null) {
            return null;
        }
        if (!ensureInitialized()) {
            return null;
        }
        if (WebCtcDirtyTracker.shouldRunFullSignalScan()) {
            return null;
        }

        try {
            Map current = new HashMap(previous);

            // 1. 破壊された信号機座標を削除
            List<Long> removed = WebCtcDirtyTracker.pollRemovedSignals();
            for (int i = 0; i < removed.size(); i++) {
                long packed = removed.get(i).longValue();
                Object pos = posIntCtor.newInstance(
                        WebCtcDirtyTracker.unpackX(packed),
                        WebCtcDirtyTracker.unpackY(packed),
                        WebCtcDirtyTracker.unpackZ(packed));
                current.remove(pos);
            }

            // 2. 変化した TileEntitySignal のみ更新
            List<TileEntitySignal> dirty = WebCtcDirtyTracker.pollDirtySignalsOnly();
            for (int i = 0; i < dirty.size(); i++) {
                TileEntitySignal sig = dirty.get(i);
                if (sig == null || sig.isInvalid() || sig.getWorldObj() != world) {
                    continue;
                }
                Block b = world.getBlock(sig.xCoord, sig.yCoord, sig.zCoord);
                if (!(b instanceof BlockSignal)) {
                    continue;
                }
                Object snap = signalToDataClassMethod.invoke(null, sig);
                if (snap != null) {
                    Object pos = posIntCtor.newInstance(sig.xCoord, sig.yCoord, sig.zCoord);
                    current.put(pos, snap);
                }
            }
            return current;
        } catch (Throwable t) {
            return null;
        }
    }

    /**
     * WebCTC 1.2.1 {@code RtmRailGroupWorld.isOccupiedInWorld} の O(|positions|) 直接参照版。
     * フォールバックすべき場合は {@code null} を返す。
     */
    @SuppressWarnings("rawtypes")
    public static Boolean isOccupiedInWorldFast(World world, Set positions) {
        if (!CrossTieConfig.enableWebCtc121Optimization || world == null || positions == null) {
            return null;
        }
        if (positions.isEmpty()) {
            return Boolean.FALSE;
        }
        if (!ensureInitialized()) {
            return null;
        }

        try {
            for (Object pos : positions) {
                if (pos == null) {
                    continue;
                }
                int x = ((Integer) posGetX.invoke(pos)).intValue();
                int y = ((Integer) posGetY.invoke(pos)).intValue();
                int z = ((Integer) posGetZ.invoke(pos)).intValue();
                if (!world.blockExists(x, y, z)) {
                    continue;
                }
                TileEntity te = world.getTileEntity(x, y, z);
                if (te instanceof TileEntityLargeRailCore && ((TileEntityLargeRailCore) te).isTrainOnRail()) {
                    return Boolean.TRUE;
                }
            }
            return Boolean.FALSE;
        } catch (Throwable t) {
            return null;
        }
    }
}
