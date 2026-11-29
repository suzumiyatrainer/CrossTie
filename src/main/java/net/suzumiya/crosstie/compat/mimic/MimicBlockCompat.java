package net.suzumiya.crosstie.compat.mimic;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.block.Block;
import net.minecraft.block.material.Material;
import net.minecraft.client.renderer.RenderBlocks;
import net.minecraft.init.Blocks;
import net.minecraft.util.Facing;
import net.minecraft.util.IIcon;
import net.minecraft.world.IBlockAccess;
import net.suzumiya.crosstie.compat.recipeplus.IRecipePlusGlassBlock;
import net.suzumiya.crosstie.compat.recipeplus.RecipePlusGlassCompat;
import net.suzumiya.crosstie.compat.recipeplus.RecipePlusGrassCompat;

/**
 * SSPC ({@code Suzumiya-KwsmMod})、竹Mod ({@code BambooMod})、
 * Ha10gen's BuildingMaterialMod ({@code h10bm}) の擬態ブロック共通互換ヘルパー。
 *
 * <p>マルチスレッドチャンクビルド (Angelica / Celeritas) からも安全に呼び出せるよう、
 * クラス種別判定は {@link ConcurrentHashMap} でキャッシュし、ワールド参照も副作用を持たない。
 */
public final class MimicBlockCompat {

    public static final int KIND_NONE = 0;
    public static final int KIND_SSPC = 1;
    public static final int KIND_BAMBOO_DELUDE = 2;
    public static final int KIND_H10BM_MIMICRY = 3;

    private static final int MAX_RESOLVE_DEPTH = 16;
    private static final double EPS = 1.0E-4D;

    private static final String SSPC_BASE_CLASS = "net.suzumiya.sspc.block.BlockSignPictureBase";
    private static final String BAMBOO_DELUDE_IFACE = "ruby.bamboo.block.IDelude";
    private static final String BAMBOO_DELUDE_STAIR = "ruby.bamboo.block.BlockDeludeStair";
    private static final String H10BM_MIMICRY_IFACE = "asta.h10bm.util.Interface.IMimicryBlock";

    private static final ConcurrentHashMap<Class<?>, Integer> MIMIC_KIND_CACHE = new ConcurrentHashMap<>();

    private static volatile boolean sspcReflectionInitialized = false;
    private static volatile Method sspcResolveMimicTargetMethod = null;
    private static volatile Field sspcMimicTargetBlockField = null;
    private static volatile Field sspcMimicTargetMetaField = null;
    private static volatile Field sspcMimicTargetHasCoordsField = null;
    private static volatile Field sspcMimicTargetXField = null;
    private static volatile Field sspcMimicTargetYField = null;
    private static volatile Field sspcMimicTargetZField = null;

    private static volatile boolean bambooHeightSlabFieldResolved = false;
    private static volatile Field bambooHeightSlabField = null;

    private MimicBlockCompat() {
    }

    public static final class MimicTargetInfo {
        public final Block block;
        public final int meta;

        public MimicTargetInfo(Block block, int meta) {
            this.block = block;
            this.meta = meta;
        }
    }

    /**
     * 対象ブロックの擬態ブロック種別をクラスキャッシュ付きで返す。
     */
    public static int getMimicKind(Block block) {
        if (block == null) {
            return KIND_NONE;
        }
        Class<?> clazz = block.getClass();
        Integer cached = MIMIC_KIND_CACHE.get(clazz);
        if (cached != null) {
            return cached.intValue();
        }
        int kind = classifyMimicClass(clazz);
        MIMIC_KIND_CACHE.putIfAbsent(clazz, Integer.valueOf(kind));
        return kind;
    }

    public static boolean isMimicBlock(Block block) {
        return getMimicKind(block) != KIND_NONE;
    }

    private static int classifyMimicClass(Class<?> clazz) {
        for (Class<?> cur = clazz; cur != null && cur != Object.class; cur = cur.getSuperclass()) {
            String name = cur.getName();
            if (SSPC_BASE_CLASS.equals(name)
                    || "net.suzumiya.sspc.block.BlockSignPictureFull".equals(name)
                    || "net.suzumiya.sspc.block.BlockSignPictureHalf".equals(name)
                    || "net.suzumiya.sspc.block.BlockSignPictureQuarter".equals(name)
                    || "net.suzumiya.sspc.block.BlockSignPictureStairs".equals(name)) {
                return KIND_SSPC;
            }
            for (Class<?> iface : cur.getInterfaces()) {
                String ifaceName = iface.getName();
                if (BAMBOO_DELUDE_IFACE.equals(ifaceName)) {
                    return KIND_BAMBOO_DELUDE;
                }
                if (H10BM_MIMICRY_IFACE.equals(ifaceName)) {
                    return KIND_H10BM_MIMICRY;
                }
            }
        }
        return KIND_NONE;
    }

    /**
     * 指定座標の擬態ブロックが擬態している最終ターゲットブロックとメタデータを解決する。
     * 連鎖する擬態ブロック（クロス Mod 含む）および {@link IRecipePlusGlassBlock} も展開する。
     */
    public static MimicTargetInfo resolveTarget(IBlockAccess world, Block initialBlock, int x, int y, int z) {
        if (world == null || initialBlock == null) {
            return null;
        }
        int cx = x;
        int cy = y;
        int cz = z;
        Block curBlock = initialBlock;

        for (int step = 0; step < MAX_RESOLVE_DEPTH; step++) {
            int kind = getMimicKind(curBlock);
            if (kind == KIND_NONE) {
                if (curBlock instanceof IRecipePlusGlassBlock) {
                    IRecipePlusGlassBlock rp = (IRecipePlusGlassBlock) curBlock;
                    Block rpBase = rp.crosstie$getBaseBlock();
                    if (rpBase != null && rpBase != Blocks.air) {
                        return new MimicTargetInfo(rpBase, rp.crosstie$getBaseBlockMeta());
                    }
                    return null;
                }
                if (curBlock == Blocks.air || curBlock.getMaterial() == Material.air
                        || curBlock.getMaterial() == Material.water) {
                    return null;
                }
                return new MimicTargetInfo(curBlock, world.getBlockMetadata(cx, cy, cz));
            }

            if (kind == KIND_SSPC) {
                Object target = invokeSspcResolveMimicTarget(curBlock.getClass(), world, cx, cy, cz);
                if (target == null) {
                    return null;
                }
                try {
                    Object blkObj = sspcMimicTargetBlockField.get(target);
                    if (!(blkObj instanceof Block)) {
                        return null;
                    }
                    Block tBlock = (Block) blkObj;
                    int tMeta = sspcMimicTargetMetaField != null ? sspcMimicTargetMetaField.getInt(target) : 0;
                    boolean hasCoords = sspcMimicTargetHasCoordsField != null
                            && sspcMimicTargetHasCoordsField.getBoolean(target);
                    if (hasCoords && isMimicBlock(tBlock) && sspcMimicTargetXField != null) {
                        cx = sspcMimicTargetXField.getInt(target);
                        cy = sspcMimicTargetYField.getInt(target);
                        cz = sspcMimicTargetZField.getInt(target);
                        curBlock = tBlock;
                        continue;
                    }
                    if (tBlock instanceof IRecipePlusGlassBlock) {
                        IRecipePlusGlassBlock rp = (IRecipePlusGlassBlock) tBlock;
                        Block rpBase = rp.crosstie$getBaseBlock();
                        return rpBase != null ? new MimicTargetInfo(rpBase, rp.crosstie$getBaseBlockMeta()) : null;
                    }
                    if (tBlock == Blocks.air) {
                        return null;
                    }
                    return new MimicTargetInfo(tBlock, tMeta);
                } catch (Throwable ignored) {
                    return null;
                }
            }

            if (kind == KIND_BAMBOO_DELUDE) {
                int meta = world.getBlockMetadata(cx, cy, cz);
                int dir;
                if (BAMBOO_DELUDE_STAIR.equals(curBlock.getClass().getName())) {
                    if ((meta & 8) != 8) {
                        dir = meta & 3;
                    } else if ((meta & 12) == 8) {
                        dir = 5;
                    } else {
                        dir = 4;
                    }
                } else {
                    dir = meta & 7;
                }
                switch (dir) {
                    case 0:
                        cx += 1;
                        break;
                    case 1:
                        cx -= 1;
                        break;
                    case 2:
                        cz += 1;
                        break;
                    case 3:
                        cz -= 1;
                        break;
                    case 4:
                        cy += 1;
                        break;
                    case 5:
                        cy -= 1;
                        break;
                    default:
                        return null;
                }
                curBlock = world.getBlock(cx, cy, cz);
                if (curBlock == null) {
                    return null;
                }
                continue;
            }

            if (kind == KIND_H10BM_MIMICRY) {
                int meta = world.getBlockMetadata(cx, cy, cz);
                String clsName = curBlock.getClass().getName();
                if (clsName.endsWith(".MimicryBlockSlab")) {
                    if ((meta & 4) == 0) {
                        switch (meta & 3) {
                            case 0:
                                cx += 1;
                                break;
                            case 1:
                                cx -= 1;
                                break;
                            case 2:
                                cz += 1;
                                break;
                            case 3:
                                cz -= 1;
                                break;
                            default:
                                break;
                        }
                    } else if ((meta & 8) != 0) {
                        cy += 1;
                    } else {
                        cy -= 1;
                    }
                } else if (clsName.endsWith(".MimicryBlockStair")
                        || clsName.endsWith(".MimicryBlockStairOffcuts")
                        || clsName.endsWith(".MimicryBlockVerticalSlab")) {
                    if ((meta & 8) == 0) {
                        switch (meta & 3) {
                            case 0:
                                cx += 1;
                                break;
                            case 1:
                                cx -= 1;
                                break;
                            case 2:
                                cz += 1;
                                break;
                            case 3:
                                cz -= 1;
                                break;
                            default:
                                break;
                        }
                    } else if ((meta & 4) != 0) {
                        cy += 1;
                    } else {
                        cy -= 1;
                    }
                } else if (clsName.endsWith(".MimicryBlockStationCane")
                        || clsName.endsWith(".MimicryBlockLamination")) {
                    if ((meta & 8) != 0) {
                        cy += 1;
                    } else {
                        cy -= 1;
                    }
                } else if (clsName.endsWith(".BaseBlockTrapDoorLock_mi_home_texCopy")) {
                    cy -= 2;
                } else {
                    return null;
                }
                curBlock = world.getBlock(cx, cy, cz);
                if (curBlock == null) {
                    return null;
                }
            }
        }
        return null;
    }

    /**
     * 擬態ブロックが指定座標で草ブロック（バニラ草または RecipePlusMod Ex草ブロック）に
     * 擬態しているかを判定する。
     */
    public static boolean isGrassMimic(IBlockAccess world, Block block, int x, int y, int z) {
        if (world == null || !isMimicBlock(block)) {
            return false;
        }
        MimicTargetInfo target = resolveTarget(world, block, x, y, z);
        if (target != null) {
            return target.block == Blocks.grass || RecipePlusGrassCompat.isRecipePlusGrassBlock(target.block);
        }
        return isGrassTopIcon(world, block, x, y, z);
    }

    /**
     * 擬態ブロックが指定座標で描画されるべきレンダーパス (0=不透明/カットアウト, 1=半透明) を返す。
     */
    public static int getExpectedRenderPass(IBlockAccess world, Block block, int x, int y, int z) {
        if (world == null || block == null) {
            return 0;
        }
        MimicTargetInfo target = resolveTarget(world, block, x, y, z);
        if (target != null && target.block != null) {
            return target.block.getRenderBlockPass();
        }
        return block.getRenderBlockPass();
    }

    /**
     * 擬態ブロックがガラス・氷系ブロックに擬態している場合の隣接面カリング判定を行う。
     *
     * @return 描画すべきなら {@link Boolean#TRUE}、カリングするなら {@link Boolean#FALSE}、
     *         ガラス系以外で元ブロックの判定に委ねる場合は {@code null}
     */
    public static Boolean shouldSideBeRenderedForMimicGlass(
            RenderBlocks renderBlocks,
            Block selfBlock,
            IBlockAccess world,
            int nx, int ny, int nz,
            int side) {
        if (renderBlocks == null || world == null || side < 0 || side > 5 || !isMimicBlock(selfBlock)) {
            return null;
        }

        int cx = nx - Facing.offsetsXForSide[side];
        int cy = ny - Facing.offsetsYForSide[side];
        int cz = nz - Facing.offsetsZForSide[side];

        MimicTargetInfo selfTarget = resolveTarget(world, selfBlock, cx, cy, cz);
        if (selfTarget == null || !RecipePlusGlassCompat.isCullableGlassBase(selfTarget.block)) {
            return null;
        }

        double cMinX = renderBlocks.renderMinX;
        double cMinY = renderBlocks.renderMinY;
        double cMinZ = renderBlocks.renderMinZ;
        double cMaxX = renderBlocks.renderMaxX;
        double cMaxY = renderBlocks.renderMaxY;
        double cMaxZ = renderBlocks.renderMaxZ;

        // 1. 描画中の面が 1x1x1 セル境界上にない（内部の段差面など）場合は必ず描画
        if (!isOnCellBoundary(cMinX, cMinY, cMinZ, cMaxX, cMaxY, cMaxZ, side)) {
            return Boolean.TRUE;
        }

        // 2. 隣接ブロックが不透明フルブロックなら無条件カリング
        Block neighbor = world.getBlock(nx, ny, nz);
        if (neighbor == null) {
            return Boolean.TRUE;
        }
        if (neighbor.isOpaqueCube()) {
            return Boolean.FALSE;
        }

        // 3. 隣接ブロックの実体ブロック・メタデータを解決し、同種・同色のガラスか判定
        MimicTargetInfo nTarget = resolveGlassIdentity(world, neighbor, nx, ny, nz);
        if (nTarget == null || nTarget.block != selfTarget.block || nTarget.meta != selfTarget.meta) {
            return Boolean.TRUE;
        }

        // 4. 隣接がフルブロック（バニラガラス / SSPCフル / ダブルスラブ等）なら全面覆うためカリング
        if (isFullCubeMimicOrGlass(neighbor, nTarget.block)) {
            return Boolean.FALSE;
        }

        // 5. 隣接ブロックのジオメトリが共有境界の反対側から自身の面領域を覆っているか判定
        int oppositeSide = Facing.oppositeSide[side];
        int selfMeta = world.getBlockMetadata(cx, cy, cz);
        int neighborMeta = world.getBlockMetadata(nx, ny, nz);

        // 同一ブロック・同一メタデータ同士が共有境界で接するケース（同形状の階段・縦ハーフ・横ハーフ・クォーター等）
        if (neighbor == selfBlock && isSameShapeMatchingFace(selfBlock, selfMeta, neighborMeta, side)) {
            return Boolean.FALSE;
        }

        // 隣接ブロックのバウンディングボックスを取得して 2D 包含判定
        double[] nb = computeSimpleBounds(world, neighbor, nx, ny, nz, neighborMeta);
        if (nb != null) {
            if (isOnCellBoundary(nb[0], nb[1], nb[2], nb[3], nb[4], nb[5], oppositeSide)
                    && coversFace2D(cMinX, cMinY, cMinZ, cMaxX, cMaxY, cMaxZ,
                            nb[0], nb[1], nb[2], nb[3], nb[4], nb[5], side)) {
                return Boolean.FALSE;
            }
        }

        // 隣接が階段ブロックの場合、ベースハーフ部分や同向き横並びの断面を判定
        if (isStairBlock(neighbor)) {
            boolean nUpsideDown = (neighborMeta & 4) != 0;
            double sMinY = nUpsideDown ? 0.5D : 0.0D;
            double sMaxY = nUpsideDown ? 1.0D : 0.5D;
            if (isOnCellBoundary(0.0D, sMinY, 0.0D, 1.0D, sMaxY, 1.0D, oppositeSide)
                    && coversFace2D(cMinX, cMinY, cMinZ, cMaxX, cMaxY, cMaxZ,
                            0.0D, sMinY, 0.0D, 1.0D, sMaxY, 1.0D, side)) {
                return Boolean.FALSE;
            }
            if (isStairBlock(selfBlock) && ((selfMeta & 7) == (neighborMeta & 7))) {
                int dir = selfMeta & 3;
                if ((dir == 0 || dir == 1) && (side == 2 || side == 3)) {
                    return Boolean.FALSE;
                }
                if ((dir == 2 || dir == 3) && (side == 4 || side == 5)) {
                    return Boolean.FALSE;
                }
            }
        }

        return Boolean.TRUE;
    }

    /**
     * バニラ {@code BlockBreakable} (フルガラス・色ガラス・氷) の隣に擬態ガラスブロックが
     * 全面接触している場合、バニラガラス側の接合面をカリングすべきか判定する。
     */
    public static boolean shouldCullVanillaBreakableSideAgainstMimic(
            Block selfBreakable,
            IBlockAccess world,
            int nx, int ny, int nz,
            int side) {
        if (world == null || side < 0 || side > 5) {
            return false;
        }
        Block neighbor = world.getBlock(nx, ny, nz);
        if (!isMimicBlock(neighbor)) {
            return false;
        }

        MimicTargetInfo nTarget = resolveTarget(world, neighbor, nx, ny, nz);
        if (nTarget == null || nTarget.block != selfBreakable) {
            return false;
        }

        int cx = nx - Facing.offsetsXForSide[side];
        int cy = ny - Facing.offsetsYForSide[side];
        int cz = nz - Facing.offsetsZForSide[side];
        int selfMeta = world.getBlockMetadata(cx, cy, cz);
        if (nTarget.meta != selfMeta) {
            return false;
        }

        if (isFullCubeMimicOrGlass(neighbor, nTarget.block)) {
            return true;
        }

        int oppositeSide = Facing.oppositeSide[side];
        int neighborMeta = world.getBlockMetadata(nx, ny, nz);
        double[] nb = computeSimpleBounds(world, neighbor, nx, ny, nz, neighborMeta);
        if (nb != null) {
            return isOnCellBoundary(nb[0], nb[1], nb[2], nb[3], nb[4], nb[5], oppositeSide)
                    && coversFace2D(0.0D, 0.0D, 0.0D, 1.0D, 1.0D, 1.0D,
                            nb[0], nb[1], nb[2], nb[3], nb[4], nb[5], side);
        }

        if (isStairBlock(neighbor)) {
            boolean upsideDown = (neighborMeta & 4) != 0;
            return (oppositeSide == 0 && !upsideDown) || (oppositeSide == 1 && upsideDown);
        }
        return false;
    }

    /**
     * Angelica CTM 用: 擬態ガラスブロック同士が「同形状・同色ガラス」として CTM 接続すべきか判定する。
     */
    public static boolean canConnectMimicGlassCtm(
            IBlockAccess world,
            Block origBlock,
            int origMeta,
            Block baseBlock,
            int baseMeta,
            Block neighbor,
            int nx, int ny, int nz) {
        if (world == null || origBlock == null || neighbor == null) {
            return false;
        }
        // 同形状のみ接続: 同一ブロッククラスであることを必須とする
        if (origBlock != neighbor) {
            return false;
        }
        MimicTargetInfo nTarget = resolveTarget(world, neighbor, nx, ny, nz);
        if (nTarget == null || nTarget.block != baseBlock || nTarget.meta != baseMeta) {
            return false;
        }
        int neighborMeta = world.getBlockMetadata(nx, ny, nz);
        return isSameCtmShapeGroup(origBlock, origMeta, neighborMeta);
    }

    /**
     * 同一ブロッククラス内で、CTM 接続を許可する同形状グループ（向き・上下配置が一致）かを判定する。
     */
    private static boolean isSameCtmShapeGroup(Block block, int metaA, int metaB) {
        if (metaA == metaB) {
            return true;
        }
        String name = block.getClass().getName();
        // SSPC Full はメタデータによらず常にフルブロック
        if ("net.suzumiya.sspc.block.BlockSignPictureFull".equals(name)) {
            return true;
        }
        // SSPC Half / Quarter: 下位 3 bit が配置方向 (0..5)
        if ("net.suzumiya.sspc.block.BlockSignPictureHalf".equals(name)
                || "net.suzumiya.sspc.block.BlockSignPictureQuarter".equals(name)) {
            return (metaA & 7) == (metaB & 7);
        }
        // SSPC Stairs / Bamboo DeludeStair / H10BM MimicryBlockStair: 下位 3 bit が向き+上下反転
        if (isStairBlock(block)) {
            return (metaA & 7) == (metaB & 7);
        }
        // Bamboo BlockDelude (縦ハーフ isHeightSlab=true は meta & 7 が向き、横ハーフは bit 3 が上下反転)
        if ("ruby.bamboo.block.BlockDelude".equals(name)) {
            if (isBambooVerticalSlab(block)) {
                return (metaA & 7) == (metaB & 7);
            }
            return (metaA & 8) == (metaB & 8);
        }
        // H10BM MimicryBlockSlab: bit 3 (8) が上下ハーフ
        if (name.endsWith(".MimicryBlockSlab")) {
            return (metaA & 8) == (metaB & 8);
        }
        // H10BM MimicryBlockVerticalSlab: 下位 2 bit (0..3) が向き (bit 2, 3 は擬態参照方向/接続属性)
        if (name.endsWith(".MimicryBlockVerticalSlab")) {
            return (metaA & 3) == (metaB & 3);
        }
        // H10BM MimicryBlockStairOffcuts: 下位 3 bit が形状/向き
        if (name.endsWith(".MimicryBlockStairOffcuts")) {
            return (metaA & 7) == (metaB & 7);
        }
        // H10BM MimicryBlockLamination: 厚み・向き (meta & 15) が一致
        if (name.endsWith(".MimicryBlockLamination")) {
            return metaA == metaB;
        }
        return true;
    }

    private static MimicTargetInfo resolveGlassIdentity(IBlockAccess world, Block block, int x, int y, int z) {
        if (block == null) {
            return null;
        }
        if (isMimicBlock(block)) {
            return resolveTarget(world, block, x, y, z);
        }
        if (block instanceof IRecipePlusGlassBlock) {
            IRecipePlusGlassBlock rp = (IRecipePlusGlassBlock) block;
            Block base = rp.crosstie$getBaseBlock();
            return base != null ? new MimicTargetInfo(base, rp.crosstie$getBaseBlockMeta()) : null;
        }
        return new MimicTargetInfo(block, world.getBlockMetadata(x, y, z));
    }

    private static boolean isFullCubeMimicOrGlass(Block block, Block resolvedBase) {
        if (block == resolvedBase) {
            return true;
        }
        String name = block.getClass().getName();
        return "net.suzumiya.sspc.block.BlockSignPictureFull".equals(name);
    }

    private static boolean isStairBlock(Block block) {
        if (block == null) {
            return false;
        }
        if (block instanceof net.minecraft.block.BlockStairs) {
            return true;
        }
        return "net.suzumiya.sspc.block.BlockSignPictureStairs".equals(block.getClass().getName());
    }

    private static boolean isSameShapeMatchingFace(Block block, int metaA, int metaB, int side) {
        String name = block.getClass().getName();
        // SSPC Half / Quarter: 同一配置で横並び/縦並びに接する面
        if ("net.suzumiya.sspc.block.BlockSignPictureHalf".equals(name)
                || "net.suzumiya.sspc.block.BlockSignPictureQuarter".equals(name)) {
            int a = metaA & 7;
            int b = metaB & 7;
            if (a == b) {
                if ((a == 0 || a == 1) && side >= 2) {
                    return true;
                }
                if ((a == 2 || a == 3) && (side == 0 || side == 1 || side == 4 || side == 5)) {
                    return true;
                }
                if ((a == 4 || a == 5) && (side == 0 || side == 1 || side == 2 || side == 3)) {
                    return true;
                }
            }
        }
        // H10BM MimicryBlockSlab (横ハーフ): 上下一致で水平方向隣接
        if (name.endsWith(".MimicryBlockSlab")) {
            if ((metaA & 8) == (metaB & 8) && side >= 2) {
                return true;
            }
        }
        // H10BM MimicryBlockVerticalSlab (縦ハーフ): 向き (meta & 3) 一致で側面/上下方向隣接
        if (name.endsWith(".MimicryBlockVerticalSlab")) {
            int da = metaA & 3;
            int db = metaB & 3;
            if (da == db) {
                if ((da == 0 || da == 1) && (side == 0 || side == 1 || side == 2 || side == 3)) {
                    return true;
                }
                if ((da == 2 || da == 3) && (side == 0 || side == 1 || side == 4 || side == 5)) {
                    return true;
                }
            }
        }
        // Bamboo BlockDelude (縦ハーフ / 横ハーフ)
        if ("ruby.bamboo.block.BlockDelude".equals(name)) {
            if (isBambooVerticalSlab(block)) {
                int da = metaA & 7;
                int db = metaB & 7;
                if (da == db) {
                    if ((da == 0 || da == 1) && (side == 0 || side == 1 || side == 2 || side == 3)) {
                        return true;
                    }
                    if ((da == 2 || da == 3) && (side == 0 || side == 1 || side == 4 || side == 5)) {
                        return true;
                    }
                    if ((da == 4 || da == 5) && (side == 0 || side == 1)) {
                        return true;
                    }
                }
            } else if ((metaA & 8) == (metaB & 8) && side >= 2) {
                return true;
            }
        }
        return false;
    }

    /**
     * 単一ボックス形状のブロック（SSPC Half/Quarter, H10BM Slab/VerticalSlab, Bamboo Delude 等）の
     * バウンディングボックスを返す。複数ボックス（階段等）や不明形状は {@code null} を返す。
     */
    private static double[] computeSimpleBounds(IBlockAccess world, Block block, int x, int y, int z, int meta) {
        String name = block.getClass().getName();
        if ("net.suzumiya.sspc.block.BlockSignPictureHalf".equals(name)) {
            return computeSspcSlabBounds(meta & 7, 0.5D);
        }
        if ("net.suzumiya.sspc.block.BlockSignPictureQuarter".equals(name)) {
            return computeSspcSlabBounds(meta & 7, 0.25D);
        }
        if (name.endsWith(".MimicryBlockSlab")) {
            boolean top = (meta & 8) != 0;
            return top
                    ? new double[] { 0.0D, 0.5D, 0.0D, 1.0D, 1.0D, 1.0D }
                    : new double[] { 0.0D, 0.0D, 0.0D, 1.0D, 0.5D, 1.0D };
        }
        if (name.endsWith(".MimicryBlockVerticalSlab")) {
            return computeVerticalSlabBounds(meta & 3);
        }
        if ("ruby.bamboo.block.BlockDelude".equals(name)) {
            if (isBambooVerticalSlab(block)) {
                return computeBambooVerticalSlabBounds(meta & 7);
            }
            boolean top = (meta & 8) != 0;
            return top
                    ? new double[] { 0.0D, 0.5D, 0.0D, 1.0D, 1.0D, 1.0D }
                    : new double[] { 0.0D, 0.0D, 0.0D, 1.0D, 0.5D, 1.0D };
        }
        if (block instanceof IRecipePlusGlassBlock) {
            IRecipePlusGlassBlock rp = (IRecipePlusGlassBlock) block;
            int kind = rp.crosstie$getShapeKind();
            if (kind == IRecipePlusGlassBlock.SHAPE_SLAB || kind == IRecipePlusGlassBlock.SHAPE_QUARTER_SLAB) {
                double t = (kind == IRecipePlusGlassBlock.SHAPE_SLAB) ? 0.5D : 0.25D;
                return computeRecipePlusSlabBounds(meta, t);
            }
        }
        return null;
    }

    private static double[] computeSspcSlabBounds(int m, double t) {
        switch (m) {
            case 1: // 上
                return new double[] { 0.0D, 1.0D - t, 0.0D, 1.0D, 1.0D, 1.0D };
            case 2: // 北 (-Z)
                return new double[] { 0.0D, 0.0D, 0.0D, 1.0D, 1.0D, t };
            case 3: // 南 (+Z)
                return new double[] { 0.0D, 0.0D, 1.0D - t, 1.0D, 1.0D, 1.0D };
            case 4: // 西 (-X)
                return new double[] { 0.0D, 0.0D, 0.0D, t, 1.0D, 1.0D };
            case 5: // 東 (+X)
                return new double[] { 1.0D - t, 0.0D, 0.0D, 1.0D, 1.0D, 1.0D };
            case 0: // 下
            default:
                return new double[] { 0.0D, 0.0D, 0.0D, 1.0D, t, 1.0D };
        }
    }

    private static double[] computeVerticalSlabBounds(int dir) {
        switch (dir) {
            case 0: // 東 (+X)
                return new double[] { 0.5D, 0.0D, 0.0D, 1.0D, 1.0D, 1.0D };
            case 1: // 西 (-X)
                return new double[] { 0.0D, 0.0D, 0.0D, 0.5D, 1.0D, 1.0D };
            case 2: // 南 (+Z)
                return new double[] { 0.0D, 0.0D, 0.5D, 1.0D, 1.0D, 1.0D };
            case 3: // 北 (-Z)
            default:
                return new double[] { 0.0D, 0.0D, 0.0D, 1.0D, 1.0D, 0.5D };
        }
    }

    private static double[] computeBambooVerticalSlabBounds(int m) {
        switch (m) {
            case 0: // 東 (+X)
                return new double[] { 0.5D, 0.0D, 0.0D, 1.0D, 1.0D, 1.0D };
            case 1: // 西 (-X)
                return new double[] { 0.0D, 0.0D, 0.0D, 0.5D, 1.0D, 1.0D };
            case 2: // 南 (+Z)
                return new double[] { 0.0D, 0.0D, 0.5D, 1.0D, 1.0D, 1.0D };
            case 3: // 北 (-Z)
                return new double[] { 0.0D, 0.0D, 0.0D, 1.0D, 1.0D, 0.5D };
            case 5: // 中央柱
                return new double[] { 0.25D, 0.0D, 0.25D, 0.75D, 1.0D, 0.75D };
            case 4: // 中央壁
            default:
                return new double[] { 0.25D, 0.0D, 0.0D, 0.75D, 1.0D, 1.0D };
        }
    }

    private static boolean isBambooVerticalSlab(Block block) {
        if (block == null) {
            return false;
        }
        if (!bambooHeightSlabFieldResolved) {
            synchronized (MimicBlockCompat.class) {
                if (!bambooHeightSlabFieldResolved) {
                    try {
                        Field f = block.getClass().getDeclaredField("isHeightSlab");
                        f.setAccessible(true);
                        bambooHeightSlabField = f;
                    } catch (Throwable ignored) {
                        bambooHeightSlabField = null;
                    } finally {
                        bambooHeightSlabFieldResolved = true;
                    }
                }
            }
        }
        Field f = bambooHeightSlabField;
        if (f != null) {
            try {
                return f.getBoolean(block);
            } catch (Throwable ignored) {
            }
        }
        return false;
    }

    private static double[] computeRecipePlusSlabBounds(int meta, double t) {
        switch (meta) {
            case 0:
                return new double[] { 0.0D, 1.0D - t, 0.0D, 1.0D, 1.0D, 1.0D };
            case 1:
                return new double[] { 0.0D, 0.0D, 0.0D, 1.0D, t, 1.0D };
            case 2:
                return new double[] { 0.0D, 0.0D, 1.0D - t, 1.0D, 1.0D, 1.0D };
            case 3:
                return new double[] { 0.0D, 0.0D, 0.0D, 1.0D, 1.0D, t };
            case 4:
                return new double[] { 1.0D - t, 0.0D, 0.0D, 1.0D, 1.0D, 1.0D };
            case 5:
                return new double[] { 0.0D, 0.0D, 0.0D, t, 1.0D, 1.0D };
            default:
                return new double[] { 0.0D, 0.0D, 0.0D, 1.0D, t, 1.0D };
        }
    }

    private static boolean isOnCellBoundary(
            double minX, double minY, double minZ,
            double maxX, double maxY, double maxZ,
            int side) {
        switch (side) {
            case 0:
                return minY <= EPS;
            case 1:
                return maxY >= 1.0D - EPS;
            case 2:
                return minZ <= EPS;
            case 3:
                return maxZ >= 1.0D - EPS;
            case 4:
                return minX <= EPS;
            case 5:
                return maxX >= 1.0D - EPS;
            default:
                return false;
        }
    }

    private static boolean coversFace2D(
            double cMinX, double cMinY, double cMinZ,
            double cMaxX, double cMaxY, double cMaxZ,
            double nMinX, double nMinY, double nMinZ,
            double nMaxX, double nMaxY, double nMaxZ,
            int side) {
        switch (side) {
            case 0:
            case 1:
                return nMinX <= cMinX + EPS && nMaxX >= cMaxX - EPS
                        && nMinZ <= cMinZ + EPS && nMaxZ >= cMaxZ - EPS;
            case 2:
            case 3:
                return nMinX <= cMinX + EPS && nMaxX >= cMaxX - EPS
                        && nMinY <= cMinY + EPS && nMaxY >= cMaxY - EPS;
            case 4:
            case 5:
                return nMinY <= cMinY + EPS && nMaxY >= cMaxY - EPS
                        && nMinZ <= cMinZ + EPS && nMaxZ >= cMaxZ - EPS;
            default:
                return false;
        }
    }

    private static boolean isGrassTopIcon(IBlockAccess world, Block block, int x, int y, int z) {
        try {
            IIcon topIcon = block.getIcon(world, x, y, z, 1);
            if (topIcon == null) {
                return false;
            }
            if (topIcon == Blocks.grass.getIcon(1, 0)) {
                return true;
            }
            String iconName = topIcon.getIconName();
            return "grass_top".equals(iconName) || "minecraft:grass_top".equals(iconName);
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static Object invokeSspcResolveMimicTarget(Class<?> blockClass, IBlockAccess world, int x, int y, int z) {
        ensureSspcReflection(blockClass);
        Method resolveMethod = sspcResolveMimicTargetMethod;
        if (resolveMethod == null || sspcMimicTargetBlockField == null) {
            return null;
        }
        try {
            return resolveMethod.invoke(null, world, Integer.valueOf(x), Integer.valueOf(y), Integer.valueOf(z));
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static void ensureSspcReflection(Class<?> blockClass) {
        if (sspcReflectionInitialized) {
            return;
        }
        synchronized (MimicBlockCompat.class) {
            if (sspcReflectionInitialized) {
                return;
            }
            try {
                Class<?> baseClass = null;
                for (Class<?> cur = blockClass; cur != null && cur != Object.class; cur = cur.getSuperclass()) {
                    if (SSPC_BASE_CLASS.equals(cur.getName())) {
                        baseClass = cur;
                        break;
                    }
                }
                if (baseClass != null) {
                    Method resolveMethod = baseClass.getMethod("resolveMimicTarget", IBlockAccess.class, int.class,
                            int.class, int.class);
                    Class<?> targetClass = resolveMethod.getReturnType();
                    Field blockField = targetClass.getField("block");
                    Field metaField = targetClass.getField("meta");
                    Field hasCoordsField = targetClass.getField("hasCoords");
                    Field xField = targetClass.getField("x");
                    Field yField = targetClass.getField("y");
                    Field zField = targetClass.getField("z");
                    resolveMethod.setAccessible(true);
                    blockField.setAccessible(true);
                    metaField.setAccessible(true);
                    hasCoordsField.setAccessible(true);
                    xField.setAccessible(true);
                    yField.setAccessible(true);
                    zField.setAccessible(true);
                    sspcResolveMimicTargetMethod = resolveMethod;
                    sspcMimicTargetBlockField = blockField;
                    sspcMimicTargetMetaField = metaField;
                    sspcMimicTargetHasCoordsField = hasCoordsField;
                    sspcMimicTargetXField = xField;
                    sspcMimicTargetYField = yField;
                    sspcMimicTargetZField = zField;
                }
            } catch (Throwable ignored) {
                sspcResolveMimicTargetMethod = null;
                sspcMimicTargetBlockField = null;
            } finally {
                sspcReflectionInitialized = true;
            }
        }
    }
}
