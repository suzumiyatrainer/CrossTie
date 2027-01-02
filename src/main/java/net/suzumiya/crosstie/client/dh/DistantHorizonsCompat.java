package net.suzumiya.crosstie.client.dh;

import cpw.mods.fml.common.Loader;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import net.minecraft.client.Minecraft;
import net.suzumiya.crosstie.CrossTieConfig;
import net.suzumiya.crosstie.CrossTie;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.HashSet;
import java.util.Set;

/**
 * Distant Horizons (DH) 3.4.x とのソフト互換ヘルパー。
 *
 * <p>DH が導入されかつ描画が有効な場合のみ、DH の LOD 描画距離半径
 * ({@code Config.Client.Advanced.Graphics.Quality.lodChunkRenderDistanceRadius}) を
 * リフレクション経由で安全に取得・キャッシュする。DH 未導入時または描画無効時は
 * 一切の挙動を変更しない。</p>
 *
 * <p>描画ホットパスからの呼び出し負荷をゼロに近づけるため、リフレクションによる設定値の
 * ポーリングは {@value #POLL_INTERVAL_NANOS} ns (250ms) ごとにのみ実行し、
 * それ以外は static キャッシュを直接返す。</p>
 */
@SideOnly(Side.CLIENT)
public final class DistantHorizonsCompat {

    private static final String DH_MOD_ID = "distanthorizons";

    /** 設定値の再取得間隔 (250ms)。ゲーム中の DH 設定変更にも即座に追従しつつホットパス負荷を排除。 */
    private static final long POLL_INTERVAL_NANOS = 250_000_000L;

    /**
     * NGTUtil.getChunkLoadDistanceSq() 内の int 乗算 (distBlocks * distBlocks) が
     * オーバーフローしない安全な最大チャンク数 (2048 chunks = 32768 blocks -> 32768^2 < Integer.MAX_VALUE)。
     */
    private static final int MAX_SAFE_CHUNKS = 2048;

    private static boolean initialized = false;
    private static boolean dhPresent = false;
    private static Object quickEnableRenderingEntry = null;
    private static Method quickEnableRenderingGet = null;
    private static Object lodRenderDistanceEntry = null;
    private static Method lodRenderDistanceGet = null;

    private static long lastPollNanos = 0L;
    private static boolean cachedDhActive = false;
    private static int cachedDhRenderChunks = 0;

    private DistantHorizonsCompat() {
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
            Class<?> clientConfigClass = Class.forName("com.seibel.distanthorizons.core.config.Config$Client");
            Field quickEnableField = clientConfigClass.getField("quickEnableRendering");
            Object quickEnableObj = quickEnableField.get(null);
            Method quickEnableGetMethod = quickEnableObj.getClass().getMethod("get");

            Class<?> qualityConfigClass = Class.forName(
                    "com.seibel.distanthorizons.core.config.Config$Client$Advanced$Graphics$Quality");
            Field lodDistField = qualityConfigClass.getField("lodChunkRenderDistanceRadius");
            Object lodDistObj = lodDistField.get(null);
            Method lodDistGetMethod = lodDistObj.getClass().getMethod("get");

            quickEnableRenderingEntry = quickEnableObj;
            quickEnableRenderingGet = quickEnableGetMethod;
            lodRenderDistanceEntry = lodDistObj;
            lodRenderDistanceGet = lodDistGetMethod;
            dhPresent = true;
        } catch (Throwable t) {
            dhPresent = false;
            CrossTie.LOGGER.warn("[CrossTie] Failed to initialize DistantHorizonsCompat reflection hooks: {}", t.toString());
        }
    }

    private static void pollIfNeeded() {
        ensureInitialized();
        if (!dhPresent) {
            return;
        }
        long now = System.nanoTime();
        if (now - lastPollNanos < POLL_INTERVAL_NANOS && lastPollNanos != 0L) {
            return;
        }
        lastPollNanos = now;
        try {
            Object enabledVal = quickEnableRenderingGet.invoke(quickEnableRenderingEntry);
            boolean enabled = Boolean.TRUE.equals(enabledVal);
            if (!enabled) {
                cachedDhActive = false;
                cachedDhRenderChunks = 0;
                return;
            }
            Object distVal = lodRenderDistanceGet.invoke(lodRenderDistanceEntry);
            int chunks = (distVal instanceof Number) ? ((Number) distVal).intValue() : 0;
            if (chunks > MAX_SAFE_CHUNKS) {
                chunks = MAX_SAFE_CHUNKS;
            }
            cachedDhActive = chunks > 0;
            cachedDhRenderChunks = Math.max(chunks, 0);
        } catch (Throwable ignored) {
            cachedDhActive = false;
            cachedDhRenderChunks = 0;
        }
    }

    /**
     * Distant Horizons が導入されており、かつ現在 LOD 描画が有効かどうかを返す。
     */
    private static java.lang.reflect.Method renderUtilNearClip = null;
    private static boolean renderUtilNearClipTried = false;

    /**
     * DH の {@code RenderUtil.getNearClipPlaneInBlocks()} を返す（取得不可時は -1）。
     */
    public static double getDhNearClipPlaneInBlocks() {
        if (!renderUtilNearClipTried) {
            renderUtilNearClipTried = true;
            try {
                Class<?> cls = Class.forName("com.seibel.distanthorizons.core.util.RenderUtil");
                renderUtilNearClip = cls.getMethod("getNearClipPlaneInBlocks");
            } catch (Throwable t) {
                renderUtilNearClip = null;
            }
        }
        if (renderUtilNearClip == null) {
            return -1.0D;
        }
        try {
            Object v = renderUtilNearClip.invoke(null);
            if (v instanceof Number) {
                double near = ((Number) v).doubleValue();
                if (near > 0.0D && near < 4096.0D) {
                    return near;
                }
            }
        } catch (Throwable t) {
            renderUtilNearClip = null;
        }
        return -1.0D;
    }

    /**
     * DH の VanillaFade 開始距離（ブロック）。{@code (nearClip + 16) * 1.5}。
     * 高速移動等で DH の near clip が変わるとフェード境界も動くため、毎フレーム実値を参照する。
     * 取得不可の場合は -1 を返す。
     */
    public static double getDhVanillaFadeStartBlocks() {
        double near = getDhNearClipPlaneInBlocks();
        return (near > 0.0D) ? (near + 16.0D) * 1.5D : -1.0D;
    }

    /**
     * DH の VanillaFade 終了距離（ブロック）。{@code (nearClip + 16) * 1.9}。
     * 取得不可の場合は -1 を返す。
     */
    public static double getDhVanillaFadeEndBlocks() {
        double near = getDhNearClipPlaneInBlocks();
        return (near > 0.0D) ? (near + 16.0D) * 1.9D : -1.0D;
    }

    private static volatile boolean frameHookActive = false;

    /**
     * フレーム開始時に 1 回だけ呼び出し、DH の有効状態・描画距離をポーリング更新する。
     */
    public static void onFrameStart() {
        frameHookActive = true;
        pollIfNeeded();
    }

    public static boolean isDhRenderingActive() {
        if (!frameHookActive) {
            pollIfNeeded();
        }
        return cachedDhActive;
    }

    /**
     * Distant Horizons の LOD 描画距離半径（チャンク単位）を返す。無効時は 0。
     */
    public static int getDhRenderDistanceChunks() {
        if (!frameHookActive) {
            pollIfNeeded();
        }
        return cachedDhActive ? cachedDhRenderChunks : 0;
    }

    /**
     * クライアントの通常描画距離（チャンク単位）を返す。
     */
    public static int getClientRenderDistanceChunks() {
        Minecraft mc = Minecraft.getMinecraft();
        if (mc == null || mc.gameSettings == null) {
            return 8;
        }
        return Math.max(mc.gameSettings.renderDistanceChunks, 2);
    }

    /**
     * クライアント描画距離（{@code extraVanillaMarginChunks} 加算）の二乗（ブロック単位）を返す。
     */
    public static double getClientRenderDistanceSq(int extraVanillaMarginChunks) {
        double dist = (double) (getClientRenderDistanceChunks() + extraVanillaMarginChunks) * 16.0D;
        return dist * dist;
    }

    /**
     * 有効な最大描画距離（チャンク単位）を返す。
     * <ul>
     *   <li>DH 非導入または描画無効時: {@code clientRenderDistanceChunks + extraVanillaMarginChunks}</li>
     *   <li>DH 有効時: {@code max(clientRenderDistanceChunks + extraVanillaMarginChunks, dhRenderDistanceChunks)}</li>
     * </ul>
     */
    public static int getEffectiveRenderDistanceChunks(int extraVanillaMarginChunks) {
        int vanillaChunks = getClientRenderDistanceChunks() + extraVanillaMarginChunks;
        int dhChunks = getDhRenderDistanceChunks();
        if (dhChunks > vanillaChunks) {
            return dhChunks;
        }
        return vanillaChunks;
    }

    /**
     * 有効な最大描画距離の二乗（ブロック単位）を返す。
     */
    public static double getEffectiveRenderDistanceSq(int extraVanillaMarginChunks) {
        double dist = (double) getEffectiveRenderDistanceChunks(extraVanillaMarginChunks) * 16.0D;
        return dist * dist;
    }

    /**
     * 遠景プロキシ描画の有効距離（チャンク単位）を返す。
     * <ul>
     *   <li>DH 側描画距離が 64c 以下: DH の最大描画距離そのまま ({@code dhChunks})</li>
     *   <li>DH 側描画距離が 64c 超: DH 描画距離の半分 ({@code max(dhChunks / 2, 64)}) と連動</li>
     * </ul>
     * 最終的に {@code CrossTieConfig.farProxyRangeChunks}（既定 128）を上限としてクランプする。
     * DH 無効時または {@code farProxyEnabled == false} 時は 0 を返す。
     */
    public static int getEffectiveFarProxyRangeChunks() {
        if (!CrossTieConfig.farProxyEnabled || !isDhRenderingActive()) {
            return 0;
        }
        int dhChunks = getDhRenderDistanceChunks();
        int dhTarget = (dhChunks <= 64) ? dhChunks : Math.max(dhChunks / 2, 64);
        int cfgChunks = Math.max(CrossTieConfig.farProxyRangeChunks, 1);
        return Math.min(cfgChunks, dhTarget);
    }

    /**
     * DH の LOD フォールバック描画（欠損アイコンのピンク/灰色立方体）から除外する
     * RTM TileEntity ブロック ID 一覧（RTMBlock.java の実登録名準拠）。
     *
     * <p>専用 TESR を持つ DH 遠景プロキシ対象 20 ブロックに加え、
     * レール系以外の DH 対象外品目（蛍光灯・鏡・エフェクト・マーカー）も
     * 欠損アイコンの立方体フォールバックのみ透明化（非表示）し、実物プロキシは描画しない。</p>
     *
     * <p>※ 大型レール系および TESR を持たない通常立方体ブロック
     * （signal_converter / trainWorkBench / moving_machine / station_core / slot / converterBase）
     * はここには含めない。</p>
     */
    private static final String[] RTM_IGNORED_LOD_BLOCKS = new String[] {
        // 機能系 TESR（DH プロキシ描画あり）
        "RTM:signal",
        "RTM:crossing",
        "RTM:speaker",
        "RTM:connector",
        "RTM:point",
        "RTM:converterCore",
        // 装飾系 TESR（DH プロキシ描画あり）
        "RTM:light_block",
        "RTM:linePole",
        "RTM:framework",
        "RTM:insulator",
        "RTM:signboard",
        "RTM:railroadSign",
        "RTM:turnstile",
        "RTM:ticketVendor",
        "RTM:flag",
        "RTM:scaffold",
        "RTM:scaffold_stairs",
        "RTM:pipe",
        "RTM:plant_ornament",
        "RTM:paint",
        // レール以外の DH 対象外品目（フォールバック立方体のみ透明化・実物は描画しない）
        "RTM:fluorescent",
        "RTM:mirror",
        "RTM:mirror_cube",
        "RTM:effect",
        "RTM:marker",
        "RTM:markerSwitch",
        "RTM:markerStraight",
        "RTM:markerVoid",
        // 大型レール系（DH 側の欠損・砂利立方体フォールバックを透明化し、DhRailProxyRenderer で描画）
        // 現役ブロック（サフィックスなし）
        "RTM:LRBase", "RTM:LRCore",
        "RTM:LRSBase", "RTM:LRSCore",
        "RTM:LRLBase", "RTM:LRLCore",
        "RTM:turntable_core",
        // 旧互換ブロック（_0..5）
        "RTM:LRBase_0", "RTM:LRBase_1", "RTM:LRBase_2", "RTM:LRBase_3", "RTM:LRBase_4", "RTM:LRBase_5",
        "RTM:LRCore_0", "RTM:LRCore_1", "RTM:LRCore_2", "RTM:LRCore_3", "RTM:LRCore_4", "RTM:LRCore_5",
        "RTM:LRSBase_0", "RTM:LRSBase_1", "RTM:LRSBase_2", "RTM:LRSBase_3", "RTM:LRSBase_4", "RTM:LRSBase_5",
        "RTM:LRSCore_0", "RTM:LRSCore_1", "RTM:LRSCore_2", "RTM:LRSCore_3", "RTM:LRSCore_4", "RTM:LRSCore_5",
        "RTM:LRLBase_0", "RTM:LRLBase_1", "RTM:LRLBase_2", "RTM:LRLBase_3", "RTM:LRLBase_4", "RTM:LRLBase_5",
        "RTM:LRLCore_0", "RTM:LRLCore_1", "RTM:LRLCore_2", "RTM:LRLCore_3", "RTM:LRLCore_4", "RTM:LRLCore_5"
    };

    /** 旧バージョンで誤って ignoredRenderBlockCsv に入っていた非TESR/誤記エントリ（自動掃除対象） */
    private static final String[] RTM_STALE_IGNORED_BLOCKS = new String[] {
        "RTM:light",
        "RTM:scaffoldStairs",
        "RTM:plantOrnament",
        "RTM:signal_converter",
        "RTM:trainWorkBench",
        "RTM:moving_machine",
        "RTM:station_core",
        "RTM:converterBase",
        "RTM:slot"
    };

    private static boolean ignoredBlocksRegistered = false;
    private static volatile Set<String> ignoredRtmBlockSet = null;

    public static String[] getIgnoredRtmBlockNames() {
        return RTM_IGNORED_LOD_BLOCKS;
    }

    /**
     * 指定ブロックが DH の無視対象 RTM ブロック一覧（{@link #RTM_IGNORED_LOD_BLOCKS}）に含まれるかを O(1) で判定する。
     */
    public static boolean isIgnoredRtmBlock(net.minecraft.block.Block block) {
        if (block == null) {
            return false;
        }
        Set<String> set = ignoredRtmBlockSet;
        if (set == null) {
            Set<String> built = new HashSet<String>(RTM_IGNORED_LOD_BLOCKS.length * 2);
            for (int i = 0; i < RTM_IGNORED_LOD_BLOCKS.length; i++) {
                built.add(RTM_IGNORED_LOD_BLOCKS[i]);
            }
            ignoredRtmBlockSet = built;
            set = built;
        }
        String name = net.minecraft.block.Block.blockRegistry.getNameForObject(block);
        return name != null && set.contains(name);
    }

    /**
     * DH の {@code ignoredRenderBlockCsv} に RTM の TE ブロック群（レール系・マーカー除く）を自動追記し、
     * 欠損アイコン（ピンク/灰色ブロック）のデフォルトフォールバックが実モデルと被るのを防ぐ。
     */
    public static void registerIgnoredRtmBlocks() {
        if (ignoredBlocksRegistered) {
            return;
        }
        ignoredBlocksRegistered = true;
        try {
            if (!Loader.isModLoaded(DH_MOD_ID)) {
                return;
            }
            Class<?> cullingClass = Class.forName(
                    "com.seibel.distanthorizons.core.config.Config$Client$Advanced$Graphics$Culling");
            Field csvField = cullingClass.getField("ignoredRenderBlockCsv");
            Object csvEntry = csvField.get(null);
            if (csvEntry == null) {
                return;
            }
            Method getMethod = csvEntry.getClass().getMethod("get");
            Object curVal = getMethod.invoke(csvEntry);
            String current = (curVal instanceof String) ? (String) curVal : "";

            Set<String> staleSet = new HashSet<String>();
            for (int i = 0; i < RTM_STALE_IGNORED_BLOCKS.length; i++) {
                staleSet.add(RTM_STALE_IGNORED_BLOCKS[i]);
            }

            java.util.List<String> keptTokens = new java.util.ArrayList<String>();
            Set<String> existingTokens = new HashSet<String>();
            boolean changed = false;
            if (!current.isEmpty()) {
                String[] parts = current.split(",");
                for (int i = 0; i < parts.length; i++) {
                    String trimmed = parts[i].trim();
                    if (trimmed.isEmpty()) {
                        continue;
                    }
                    if (staleSet.contains(trimmed)) {
                        changed = true;
                        continue;
                    }
                    if (existingTokens.add(trimmed)) {
                        keptTokens.add(trimmed);
                    }
                }
            }

            for (int i = 0; i < RTM_IGNORED_LOD_BLOCKS.length; i++) {
                String id = RTM_IGNORED_LOD_BLOCKS[i];
                if (existingTokens.add(id)) {
                    keptTokens.add(id);
                    changed = true;
                }
            }
            if (changed) {
                StringBuilder sb = new StringBuilder();
                for (int i = 0; i < keptTokens.size(); i++) {
                    if (i > 0) {
                        sb.append(',');
                    }
                    sb.append(keptTokens.get(i));
                }
                Method setMethod = csvEntry.getClass().getMethod("set", Object.class);
                setMethod.invoke(csvEntry, sb.toString());
            }

            // DH 3.4.1 (1.7.10) ではデフォルトで enableBlockModels が false のため、
            // CrossTie の非フルブロック自動ベイカーが機能するよう自動で true に有効化する
            Class<?> modelCfgClass = Class.forName(
                    "com.seibel.distanthorizons.core.config.Config$Client$Advanced$Graphics$Model");
            for (String fieldName : new String[] { "enableBlockModels", "enableNonCollidingBlockModels" }) {
                try {
                    Object entry = modelCfgClass.getField(fieldName).get(null);
                    if (entry != null) {
                        Object cur = entry.getClass().getMethod("get").invoke(entry);
                        if (!Boolean.TRUE.equals(cur)) {
                            entry.getClass().getMethod("set", Object.class).invoke(entry, Boolean.TRUE);
                        }
                    }
                } catch (Throwable ignored) {
                }
            }
        } catch (Throwable ignored) {
            // DH バージョン差異等で失敗しても安全に継続
        }
    }
}
