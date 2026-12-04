package net.suzumiya.crosstie.client;

import jp.ngt.ngtlib.block.TileEntityPlaceable;
import jp.ngt.rtm.block.tileentity.TileEntityFlag;
import jp.ngt.rtm.block.tileentity.TileEntityMachineBase;
import jp.ngt.rtm.block.tileentity.TileEntityOrnament;
import jp.ngt.rtm.block.tileentity.TileEntityRailroadSign;
import jp.ngt.rtm.block.tileentity.TileEntitySignBoard;
import jp.ngt.rtm.electric.TileEntityElectricalWiring;
import jp.ngt.rtm.electric.TileEntitySignal;
import net.minecraft.block.Block;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.MathHelper;
import net.minecraft.world.IBlockAccess;
import net.minecraft.world.World;
import net.suzumiya.crosstie.CrossTieConfig;

/**
 * RTM（架線柱・腕金・碍子・信号・機械・ストラクチャー等）の描画向け光源解決ヘルパー。
 *
 * <p>対象座標の前後左右上下がブロックで塞がっていたり、原点自体が不透明ブロックに埋まっている場合に
 * 光源値が極端に暗くなる問題を改善するため、空気ブロックだけでなくガラス・葉・柵・ハーフブロック・
 * Mod 製透過ブロック等の光を通すブロックも考慮して上方向へ走査し、自然な基準光源値を決定する。
 *
 * <p>大量配置時の負荷を抑えるため、固定長配列による GC アロケーションゼロの軽量座標キャッシュ
 * （約 10 tick 保持・ワールド切替時自動クリア）を備える。
 */
public final class RtmLightingHelper {

    /** 上方向探索の上限ブロック数 (y + 1 .. y + MAX_SCAN_UP) */
    private static final int MAX_SCAN_UP = 16;

    /** 原点が埋まっている場合に貫通を許可する連続不透明ブロックの最大厚み（地下・屋根貫通防止） */
    private static final int MAX_OPAQUE_PENETRATION = 3;

    /** 透過ブロック自身の光源値が 0 だった場合にさらに上へ辿る最大段数 */
    private static final int MAX_ZERO_LIGHT_TRANSMITTING_STEPS = 4;

    /** 6 方向オフセット (-Y, +Y, -Z, +Z, -X, +X) */
    private static final int[] DIR_X = { 0, 0, 0, 0, -1, 1 };
    private static final int[] DIR_Y = { -1, 1, 0, 0, 0, 0 };
    private static final int[] DIR_Z = { 0, 0, -1, 1, 0, 0 };

    // --- クライアントスレッド専用 GC ゼロ固定長ダイレクトマップキャッシュ ---
    private static final int CACHE_SIZE = 4096;
    private static final int CACHE_MASK = CACHE_SIZE - 1;
    private static final int CACHE_TTL_TICKS = 10;

    private static final long[] CACHE_KEYS = new long[CACHE_SIZE];
    private static final int[] CACHE_VALUES = new int[CACHE_SIZE];
    private static final long[] CACHE_TIMESTAMPS = new long[CACHE_SIZE];
    private static int cachedWorldIdentity = 0;

    static {
        java.util.Arrays.fill(CACHE_KEYS, Long.MIN_VALUE);
    }

    private RtmLightingHelper() {
    }

    /**
     * 対象 TileEntity が KaizPatchX (RTM / NGTLib / MCTE) 由来の TileEntity か判定する。
     * バニラや他 Mod の TileEntity には一切干渉せず、RTM・NGTLib・MCTE のすべての
     * TileEntity に対して正しいライトマップ値をシェーダーへ供給する。
     */
    public static boolean isRtmLightingTarget(TileEntity tileEntity) {
        if (tileEntity == null || !CrossTieConfig.fixRtmOccludedLighting) {
            return false;
        }
        if (tileEntity instanceof TileEntityOrnament
                || tileEntity instanceof TileEntityElectricalWiring
                || tileEntity instanceof TileEntityMachineBase
                || tileEntity instanceof TileEntitySignal
                || tileEntity instanceof TileEntitySignBoard
                || tileEntity instanceof TileEntityRailroadSign
                || tileEntity instanceof TileEntityFlag
                || tileEntity instanceof TileEntityPlaceable) {
            return true;
        }
        String className = tileEntity.getClass().getName();
        return className.startsWith("jp.ngt.") || className.startsWith("jp.kaiz.");
    }

    /**
     * TileEntity のオフセット ({@link TileEntityPlaceable#getOffsetX()} 等) を考慮して
     * 光源値を解決する。
     */
    public static int resolveBrightnessForTileEntity(World world, TileEntity tileEntity) {
        if (world == null || tileEntity == null) {
            return 0;
        }
        int bx = tileEntity.xCoord;
        int by = tileEntity.yCoord;
        int bz = tileEntity.zCoord;
        if (tileEntity instanceof TileEntityPlaceable) {
            TileEntityPlaceable placeable = (TileEntityPlaceable) tileEntity;
            float ox = placeable.getOffsetX();
            float oy = placeable.getOffsetY();
            float oz = placeable.getOffsetZ();
            if (ox != 0.0F || oy != 0.0F || oz != 0.0F) {
                bx = MathHelper.floor_double(bx + 0.5D + ox);
                by = MathHelper.floor_double(by + 0.5D + oy);
                bz = MathHelper.floor_double(bz + 0.5D + oz);
            }
        }
        return resolveBrightness(world, bx, by, bz);
    }

    /**
     * 指定座標 {@code (x, y, z)} の光源値を、周辺埋まり判定および透過ブロック考慮の上方向スキャンで解決する。
     *
     * @return Minecraft パック済みライトマップ値 {@code (skyLight << 20) | (blockLight << 4)}
     */
    public static int resolveBrightness(World world, int x, int y, int z) {
        if (world == null) {
            return 0;
        }
        if (y < 0) {
            y = 0;
        } else if (y > 255) {
            y = 255;
        }
        if (!CrossTieConfig.fixRtmOccludedLighting) {
            return world.blockExists(x, y, z) ? world.getLightBrightnessForSkyBlocks(x, y, z, 0) : 0;
        }
        if (!world.blockExists(x, y, z)) {
            return 0;
        }

        // キャッシュ参照
        int worldId = System.identityHashCode(world);
        long nowTick = world.getTotalWorldTime();
        if (worldId != cachedWorldIdentity) {
            clearCache(worldId);
        }
        long key = packPos(x, y, z);
        int slot = mixHash(key) & CACHE_MASK;
        if (CACHE_KEYS[slot] == key && (nowTick - CACHE_TIMESTAMPS[slot]) < CACHE_TTL_TICKS
                && nowTick >= CACHE_TIMESTAMPS[slot]) {
            return CACHE_VALUES[slot];
        }

        int resolved = computeResolvedBrightness(world, x, y, z);
        CACHE_KEYS[slot] = key;
        CACHE_VALUES[slot] = resolved;
        CACHE_TIMESTAMPS[slot] = nowTick;
        return resolved;
    }

    private static int computeResolvedBrightness(World world, int x, int y, int z) {
        int baseBrightness = world.getLightBrightnessForSkyBlocks(x, y, z, 0);
        int baseSky = (baseBrightness >> 20) & 15;
        int baseBlock = (baseBrightness >> 4) & 15;

        // 十分明るい通常の屋外/照明下かつ原点自身が遮蔽ブロックでなければ即リターン
        boolean originOccluded = isOpaqueOccluder(world, x, y, z);
        if (!originOccluded && (baseSky >= 14 || baseBlock >= 14)) {
            return baseBrightness;
        }

        // 前後左右上下 1 ブロックの埋まり状況を確認
        int occludedSides = 0;
        int bestSideSky = baseSky;
        int bestSideBlock = baseBlock;
        for (int d = 0; d < 6; d++) {
            int nx = x + DIR_X[d];
            int ny = y + DIR_Y[d];
            int nz = z + DIR_Z[d];
            if (ny < 0 || ny > 255 || !world.blockExists(nx, ny, nz)) {
                continue;
            }
            if (isOpaqueOccluder(world, nx, ny, nz)) {
                occludedSides++;
            } else if (originOccluded) {
                // 原点が埋まっている場合は隣接する非遮蔽ブロック（壁際の手前等）も候補として拾う
                int nb = world.getLightBrightnessForSkyBlocks(nx, ny, nz, 0);
                int ns = (nb >> 20) & 15;
                int nl = (nb >> 4) & 15;
                if (ns > bestSideSky) {
                    bestSideSky = ns;
                }
                if (nl > bestSideBlock) {
                    bestSideBlock = nl;
                }
            }
        }

        // 埋まり・塞がれによる不当な暗化が発生していない場合は元の光源値を維持
        boolean needsUpwardScan = originOccluded
                || (occludedSides >= 2 && Math.max(baseSky, baseBlock) < 12)
                || (occludedSides >= 1 && baseSky == 0 && baseBlock == 0);

        if (!needsUpwardScan) {
            return baseBrightness;
        }

        int bestSky = bestSideSky;
        int bestBlock = bestSideBlock;

        // y + 1 から上方向へ走査（透過ブロック・光を通すブロックも考慮）
        boolean foundOpenSpace = !originOccluded;
        int consecutiveOpaque = originOccluded ? 1 : 0;
        int zeroLightTransmittingSteps = 0;
        int maxY = Math.min(255, y + MAX_SCAN_UP);

        for (int cy = y + 1; cy <= maxY; cy++) {
            if (!world.blockExists(x, cy, z)) {
                break;
            }
            Block block = world.getBlock(x, cy, z);
            if (isOpaqueOccluder(world, x, cy, z, block)) {
                // 既に空間（室内・トンネル内等）へ出た後に再び不透明ブロック（天井・屋根）に当たった場合、
                // 屋根を突き抜けて屋外光を誤取得しないよう即座に走査を打ち切る。
                if (foundOpenSpace) {
                    break;
                }
                consecutiveOpaque++;
                // 地下や厚い壁（4ブロック以上連続）を突き抜けない安全上限
                if (consecutiveOpaque > MAX_OPAQUE_PENETRATION) {
                    break;
                }
                continue;
            }

            // 空気または透過／光を通すブロックに到達
            foundOpenSpace = true;
            consecutiveOpaque = 0;

            int sample = world.getLightBrightnessForSkyBlocks(x, cy, z, 0);
            int sampleSky = (sample >> 20) & 15;
            int sampleBlock = (sample >> 4) & 15;

            if (sampleSky > 0 || sampleBlock > 0) {
                if (sampleSky > bestSky) {
                    bestSky = sampleSky;
                }
                if (sampleBlock > bestBlock) {
                    bestBlock = sampleBlock;
                }
                // 最初の有効な非ゼロ光源を持つ透過/空気ブロックで確定（遠方の上層空間まで過剰に拾わない）
                break;
            }

            // ハーフブロックや葉など一部透過ブロック自身の座標が 0 を返すケースでは、
            // 上側の透過/空気ブロックを少数段だけ追加参照する
            zeroLightTransmittingSteps++;
            if (zeroLightTransmittingSteps >= MAX_ZERO_LIGHT_TRANSMITTING_STEPS) {
                break;
            }
        }

        return (bestSky << 20) | (bestBlock << 4);
    }

    /**
     * 指定座標のブロックが「光を完全に遮蔽する不透明フルブロック」かどうかを判定する。
     *
     * <p>空気ブロックに加え、ガラス・葉・柵・ハーフブロック・階段・RTM 装飾ブロック・
     * Mod 製透過ブロック（{@code !isOpaqueCube()} または {@code lightOpacity < 255}）は
     * 光を通す候補として {@code false} を返す。
     */
    public static boolean isOpaqueOccluder(IBlockAccess world, int x, int y, int z) {
        if (world == null || y < 0 || y > 255) {
            return false;
        }
        return isOpaqueOccluder(world, x, y, z, world.getBlock(x, y, z));
    }

    public static boolean isOpaqueOccluder(IBlockAccess world, int x, int y, int z, Block block) {
        if (block == null || block.isAir(world, x, y, z)) {
            return false;
        }
        if (!block.isOpaqueCube()) {
            return false;
        }
        try {
            return block.getLightOpacity(world, x, y, z) >= 255;
        } catch (Throwable ignored) {
            return block.getLightOpacity() >= 255;
        }
    }

    /**
     * 空気・透過・光を通すブロックかどうかを返す（{@link #isOpaqueOccluder} の反転）。
     */
    public static boolean isLightTransmitting(IBlockAccess world, int x, int y, int z) {
        return !isOpaqueOccluder(world, x, y, z);
    }

    private static void clearCache(int newWorldId) {
        java.util.Arrays.fill(CACHE_KEYS, Long.MIN_VALUE);
        cachedWorldIdentity = newWorldId;
    }

    private static long packPos(int x, int y, int z) {
        return (((long) x & 0x3FFFFFFL) << 38) | (((long) z & 0x3FFFFFFL) << 12) | ((long) y & 0xFFFL);
    }

    private static int mixHash(long k) {
        k ^= (k >>> 33);
        k *= 0xff51afd7ed558ccdL;
        k ^= (k >>> 33);
        return (int) k;
    }
}
