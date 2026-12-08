package net.suzumiya.crosstie.utils;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

import net.suzumiya.crosstie.CrossTie;
import net.suzumiya.crosstie.CrossTieConfig;

/**
 * P0 計測ユーティリティ (audit §9 P0)
 *
 * <p>
 * 各カウンタは全てアトミックであり、マルチスレッドから安全にインクリメントできる。 診断ログは {@link #logAndReset()}
 * を定期的に呼ぶことで出力される。 本クラス自体は外部 mod クラスへの依存を持たないため、任意の Mixin から利用できる。
 *
 * <p>
 * 有効化: config/crosstie.cfg の enableDiagnostics=true、または システムプロパティ
 * crosstie.diagnostics=true を設定する。
 */
public final class CrossTieDiagnostics {

    /** Set true to re-enable CrossTie diagnostic counters and periodic logs. */
    public static final boolean DIAGNOSTICS_ENABLED = false;

    /** 診断を有効化するシステムプロパティキー。 */
    public static final String PROP_ENABLED = "crosstie.diagnostics";

    /** レール静的再コンパイル・LOD診断のみを単独有効化するシステムプロパティキー。 */
    public static final String PROP_RAIL_DIAG = "crosstie.railCompileDiag";

    private static final boolean ENABLED_BY_PROPERTY = Boolean.getBoolean(PROP_ENABLED);
    private static final boolean RAIL_DIAG_BY_PROPERTY = Boolean.getBoolean(PROP_RAIL_DIAG);

    public static final int RAIL_COMPILE_REASON_NO_LIST = 0;
    public static final int RAIL_COMPILE_REASON_BRIGHTNESS_PENDING = 1;
    public static final int RAIL_COMPILE_REASON_DATA_PACKET = 2;
    public static final int RAIL_COMPILE_REASON_REBUILD_SYNC = 3;
    public static final int RAIL_COMPILE_REASON_OTHER = 4;

    // ---- カウンタ群 ---- //

    /** ScriptUtil.doScriptFunction("render") 呼び出し数 */
    public static final AtomicLong nashornRenderCalls = new AtomicLong();

    /** GLHelper.startCompile() 発生数 */
    public static final AtomicLong displayListCompiles = new AtomicLong();

    /** NGTTessellator.draw() Angelica fallback 呼び出し数 */
    public static final AtomicLong ngtTessellatorDraws = new AtomicLong();

    /** world.setBlock() 呼び出し数 (CrossTie 管理下のもの) */
    public static final AtomicLong blockUpdates = new AtomicLong();

    /** world.markBlockForUpdate() 呼び出し数 */
    public static final AtomicLong markBlockForUpdateCalls = new AtomicLong();

    /** world.notifyBlockChange() 呼び出し数 */
    public static final AtomicLong notifyBlockChangeCalls = new AtomicLong();

    /** 差分チェックでスキップされた setBlock 数 */
    public static final AtomicLong skippedSetBlockCalls = new AtomicLong();

    /** reflection field lookup キャッシュヒット数 */
    public static final AtomicLong reflectionCacheHits = new AtomicLong();

    /** reflection field lookup キャッシュミス数 */
    public static final AtomicLong reflectionCacheMisses = new AtomicLong();

    /** RTM 大型レール描画の呼び出し数 */
    public static final AtomicLong largeRailRenderCalls = new AtomicLong();

    /** RTM 電気配線描画の呼び出し数 */
    public static final AtomicLong electricalWiringRenderCalls = new AtomicLong();

    /** RTM 車両描画の呼び出し数 */
    public static final AtomicLong vehicleRenderCalls = new AtomicLong();

    // ---- レール静的再コンパイル・LOD 診断カウンタ (案C / 案A / タスク7) ---- //

    public static final AtomicLong railCompileReasonNoList = new AtomicLong();
    public static final AtomicLong railCompileReasonBrightnessPending = new AtomicLong();
    public static final AtomicLong railCompileReasonRerenderDataPacket = new AtomicLong();
    public static final AtomicLong railCompileReasonRerenderRebuildSync = new AtomicLong();
    public static final AtomicLong railCompileReasonRerenderOther = new AtomicLong();
    public static final ConcurrentHashMap<String, AtomicLong> railStaticCompileByModel =
            new ConcurrentHashMap<String, AtomicLong>();

    public static final AtomicLong railLodReplayHits = new AtomicLong();
    public static final AtomicLong railLodReplayCompiles = new AtomicLong();
    public static final AtomicLong railLodNestedAborts = new AtomicLong();
    public static final AtomicLong railScriptLeakCleaned = new AtomicLong();

    private CrossTieDiagnostics() {
    }

    /**
     * 診断ログが有効かどうかを返す。
     *
     * <p>
     * システムプロパティ {@code crosstie.diagnostics=true} が設定されていればそれを優先。 設定されていない場合は
     * {@link CrossTieConfig#enableDiagnostics} の値を参照する。 config は preInit
     * 後に読み込まれるため、preInit より前にこのメソッドが呼ばれた場合は デフォルトの false を返すことに注意。
     *
     * @return 診断が有効なら true
     */
    @SuppressWarnings("unused")
    public static boolean isEnabled() {
        return DIAGNOSTICS_ENABLED && (ENABLED_BY_PROPERTY || CrossTieConfig.enableDiagnostics);
    }

    public static boolean isRailCompileDiagEnabled() {
        return isEnabled() || RAIL_DIAG_BY_PROPERTY;
    }

    public static void recordRailStaticCompile(String modelName, int reason) {
        if (!isRailCompileDiagEnabled()) {
            return;
        }
        switch (reason) {
            case RAIL_COMPILE_REASON_NO_LIST:
                railCompileReasonNoList.incrementAndGet();
                break;
            case RAIL_COMPILE_REASON_BRIGHTNESS_PENDING:
                railCompileReasonBrightnessPending.incrementAndGet();
                break;
            case RAIL_COMPILE_REASON_DATA_PACKET:
                railCompileReasonRerenderDataPacket.incrementAndGet();
                break;
            case RAIL_COMPILE_REASON_REBUILD_SYNC:
                railCompileReasonRerenderRebuildSync.incrementAndGet();
                break;
            default:
                railCompileReasonRerenderOther.incrementAndGet();
                break;
        }
        String key = (modelName != null && !modelName.isEmpty()) ? modelName : "(unknown)";
        AtomicLong counter = railStaticCompileByModel.get(key);
        if (counter == null) {
            AtomicLong created = new AtomicLong();
            AtomicLong existing = railStaticCompileByModel.putIfAbsent(key, created);
            counter = (existing != null) ? existing : created;
        }
        counter.incrementAndGet();
    }

    /**
     * 現在の全カウンタ値をログ出力し、カウンタをリセットする。 サーバー/クライアント tick の末尾から定期的に呼ぶことを想定する。
     */
    public static void logAndReset() {
        boolean general = isEnabled();
        boolean railDiag = isRailCompileDiagEnabled();
        if (!general && !railDiag) {
            return;
        }

        if (general) {
            long skipped = skippedSetBlockCalls.getAndSet(0);

            long largeRail = largeRailRenderCalls.getAndSet(0);
            long wiring = electricalWiringRenderCalls.getAndSet(0);
            long vehicle = vehicleRenderCalls.getAndSet(0);
            Runtime runtime = Runtime.getRuntime();
            long usedMemory = runtime.totalMemory() - runtime.freeMemory();
            long maxMemory = runtime.maxMemory();

            CrossTie.LOGGER.debug(
                    "[CrossTie] (診断ログ) interval=60s largeRail_render={} wiring_render={}"
                            + " vehicle_render={} skipped_setBlock={} heap_used_mb={} heap_max_mb={}",
                    largeRail, wiring, vehicle, skipped, usedMemory / (1024L * 1024L), maxMemory / (1024L * 1024L));
        }

        if (railDiag) {
            long noList = railCompileReasonNoList.getAndSet(0);
            long pending = railCompileReasonBrightnessPending.getAndSet(0);
            long pkt = railCompileReasonRerenderDataPacket.getAndSet(0);
            long rebuild = railCompileReasonRerenderRebuildSync.getAndSet(0);
            long other = railCompileReasonRerenderOther.getAndSet(0);
            long lodHits = railLodReplayHits.getAndSet(0);
            long lodCompiles = railLodReplayCompiles.getAndSet(0);
            long nestedAborts = railLodNestedAborts.getAndSet(0);
            long leakCleaned = railScriptLeakCleaned.getAndSet(0);

            StringBuilder modelSummary = new StringBuilder();
            for (Map.Entry<String, AtomicLong> e : railStaticCompileByModel.entrySet()) {
                long c = e.getValue().getAndSet(0);
                if (c > 0) {
                    if (modelSummary.length() > 0) {
                        modelSummary.append(", ");
                    }
                    modelSummary.append(e.getKey()).append('=').append(c);
                }
            }

            CrossTie.LOGGER.info(
                    "[CrossTie] (RailDiag 60s) staticCompile[noList={}, brightnessPending={}, dataPacket={}, rebuildSync={}, other={}]"
                            + " models=[{}] lod[hits={}, compiles={}, nestedAborts={}, leakCleaned={}]",
                    noList, pending, pkt, rebuild, other, modelSummary.toString(),
                    lodHits, lodCompiles, nestedAborts, leakCleaned);
        }
    }
}
