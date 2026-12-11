package net.suzumiya.crosstie.client.dh;

import cpw.mods.fml.common.Loader;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import net.minecraft.client.Minecraft;
import net.suzumiya.crosstie.CrossTieConfig;
import net.suzumiya.crosstie.CrossTie;

import java.lang.reflect.Field;
import java.lang.reflect.Method;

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
    public static boolean isDhRenderingActive() {
        pollIfNeeded();
        return cachedDhActive;
    }

    /**
     * Distant Horizons の LOD 描画距離半径（チャンク単位）を返す。無効時は 0。
     */
    public static int getDhRenderDistanceChunks() {
        pollIfNeeded();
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
     * {@code min(CrossTieConfig.farProxyRangeChunks, dhRenderDistanceChunks)}。
     * DH 無効時または {@code farProxyEnabled == false} 時は 0 を返す。
     */
    public static int getEffectiveFarProxyRangeChunks() {
        if (!CrossTieConfig.farProxyEnabled || !isDhRenderingActive()) {
            return 0;
        }
        int dhChunks = getDhRenderDistanceChunks();
        int cfgChunks = Math.max(CrossTieConfig.farProxyRangeChunks, 1);
        return Math.min(cfgChunks, dhChunks);
    }

    /** DH の LOD フォールバック描画から除外する RTM TileEntity ブロック ID 一覧 */
    private static final String[] RTM_IGNORED_LOD_BLOCKS = new String[] {
        "RTM:crossing",
        "RTM:turnstile",
        "RTM:point",
        "RTM:light",
        "RTM:ticketVendor",
        "RTM:speaker",
        "RTM:signal",
        "RTM:connector",
        "RTM:insulator",
        "RTM:scaffold",
        "RTM:scaffoldStairs",
        "RTM:pipe",
        "RTM:plantOrnament",
        "RTM:linePole"
    };

    private static boolean ignoredBlocksRegistered = false;

    /**
     * DH の {@code ignoredRenderBlockCsv} に RTM の TE ブロック群を自動追記し、
     * 欠損アイコン（ピンク/灰色ブロック）のフォールバックが実モデルと被るのを防ぐ。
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

            StringBuilder sb = new StringBuilder(current);
            boolean changed = false;
            for (int i = 0; i < RTM_IGNORED_LOD_BLOCKS.length; i++) {
                String id = RTM_IGNORED_LOD_BLOCKS[i];
                if (!current.contains(id)) {
                    if (sb.length() > 0 && sb.charAt(sb.length() - 1) != ',') {
                        sb.append(',');
                    }
                    sb.append(id);
                    changed = true;
                }
            }
            if (changed) {
                Method setMethod = csvEntry.getClass().getMethod("set", Object.class);
                setMethod.invoke(csvEntry, sb.toString());
            }
        } catch (Throwable ignored) {
            // DH バージョン差異等で失敗しても安全に継続
        }
    }
}
