package net.suzumiya.crosstie.compat.mimic;

import net.minecraft.block.Block;
import net.minecraft.block.BlockStairs;
import net.minecraft.client.renderer.RenderBlocks;
import net.minecraft.world.IBlockAccess;
import net.suzumiya.crosstie.compat.recipeplus.IRecipePlusGlassBlock;
import net.suzumiya.crosstie.compat.recipeplus.RecipePlusGlassCompat;

/**
 * RecipePlusMod の Exガラス階段および各種擬態ガラス階段 (SSPC / BambooMod / H10BM) の
 * ブロック内つなぎ目（ベースハーフ上面と上段ステップ下面の重複・内壁）を完全に除去して
 * 描画するヘルパー。
 *
 * <p>バニラ階段の「下半分 + 上段」構成ではガラス等の透過ブロックで {@code Y = 0.5} に
 * 内部水平面が二重描画されてしまうため、フル高さ部分とハーフ高さ部分に分割し、
 * 内部で接する共有面を {@link #getSkipFaceMask()} でカリングすることで、
 * 直線・外角・内角・上下反転すべてにおいて内壁・重複面ゼロで描画する。
 */
public final class GlassStairsRenderCompat {

    private static final String SSPC_STAIRS_CLASS = "net.suzumiya.sspc.block.BlockSignPictureStairs";

    private static final int ALL_FACES = 0x3F; // bits 0..5

    /** 現在のスレッドで描画中のサブボックスにおいて強制スキップする面ビットマスク (bit side = 1 で非描画) */
    private static final ThreadLocal<Integer> SKIP_FACE_MASK = new ThreadLocal<Integer>() {
        @Override
        protected Integer initialValue() {
            return Integer.valueOf(0);
        }
    };

    private GlassStairsRenderCompat() {
    }

    /**
     * 現在描画中のサブボックスで指定面 {@code side} (0..5) をブロック内共有面として
     * 強制スキップすべきか返す。
     */
    public static boolean shouldSkipInternalFace(int side) {
        if (side < 0 || side > 5) {
            return false;
        }
        int mask = SKIP_FACE_MASK.get().intValue();
        return mask != 0 && (mask & (1 << side)) != 0;
    }

    /**
     * 対象ブロックがガラス・氷系の階段（RecipePlus Exガラス階段、またはガラス擬態階段）か判定する。
     */
    public static boolean isGlassStairs(IBlockAccess world, Block block, int x, int y, int z) {
        if (world == null || block == null) {
            return false;
        }
        if (block instanceof IRecipePlusGlassBlock) {
            IRecipePlusGlassBlock rp = (IRecipePlusGlassBlock) block;
            return rp.crosstie$getShapeKind() == IRecipePlusGlassBlock.SHAPE_STAIRS
                    && RecipePlusGlassCompat.isCullableGlassBase(rp.crosstie$getBaseBlock());
        }
        if (MimicBlockCompat.isMimicBlock(block) && isStairLike(block)) {
            MimicBlockCompat.MimicTargetInfo target = MimicBlockCompat.resolveTarget(world, block, x, y, z);
            return target != null && RecipePlusGlassCompat.isCullableGlassBase(target.block);
        }
        return false;
    }

    /**
     * ガラス階段を内部重複面・内壁ゼロの分割ジオメトリで描画する。
     */
    public static boolean renderSeamlessGlassStairs(RenderBlocks rb, Block block, int x, int y, int z) {
        IBlockAccess world = rb.blockAccess;
        if (world == null) {
            return false;
        }

        int meta = world.getBlockMetadata(x, y, z) & 7;
        boolean upsideDown = (meta & 4) != 0;
        int facing = meta & 3; // 0=+X(東), 1=-X(西), 2=+Z(南), 3=-Z(北)

        // 4 象限 (bit0=NW(-X,-Z), bit1=NE(+X,-Z), bit2=SW(-X,+Z), bit3=SE(+X,+Z)) のうち
        // フル高さ (上段ステップが存在する側) となる象限マスクを計算
        int fullMask = computeFullQuadrantMask(world, x, y, z, facing, upsideDown);

        double halfMinY = upsideDown ? 0.5D : 0.0D;
        double halfMaxY = upsideDown ? 1.0D : 0.5D;
        double stepMinY = upsideDown ? 0.0D : 0.5D;
        double stepMaxY = upsideDown ? 0.5D : 1.0D;

        boolean prevUvFix = rb.field_152631_f;
        int prevSkipMask = SKIP_FACE_MASK.get().intValue();
        rb.field_152631_f = true;
        boolean rendered = false;

        try {
            int fullCount = Integer.bitCount(fullMask);
            if (fullCount == 2) {
                // --- 直線階段 (フル 1/2 + ハーフ 1/2) ---
                rendered = renderStraightStairs(rb, block, x, y, z, fullMask, halfMinY, halfMaxY, stepMinY, stepMaxY);
            } else if (fullCount == 1) {
                // --- 外角コーナー階段 (フル 1/4 + ハーフ 3/4) ---
                rendered = renderOuterCornerStairs(rb, block, x, y, z, fullMask, halfMinY, halfMaxY, stepMinY,
                        stepMaxY);
            } else if (fullCount == 3) {
                // --- 内角コーナー階段 (フル 3/4 + ハーフ 1/4) ---
                rendered = renderInnerCornerStairs(rb, block, x, y, z, fullMask, halfMinY, halfMaxY, stepMinY,
                        stepMaxY);
            } else {
                // フォールバック (全象限フル)
                rendered = renderSubBox(rb, block, x, y, z, 0.0D, 0.0D, 0.0D, 1.0D, 1.0D, 1.0D, 0);
            }
        } finally {
            SKIP_FACE_MASK.set(Integer.valueOf(prevSkipMask));
            rb.field_152631_f = prevUvFix;
            block.setBlockBounds(0.0F, 0.0F, 0.0F, 1.0F, 1.0F, 1.0F);
            rb.setRenderBounds(0.0D, 0.0D, 0.0D, 1.0D, 1.0D, 1.0D);
        }
        return rendered;
    }

    /**
     * 直線階段の描画: フル高さ 1/2 ボックス + ハーフ高さ 1/2 ボックス + 露出蹴上げ面 1 枚。
     */
    private static boolean renderStraightStairs(
            RenderBlocks rb, Block block, int x, int y, int z,
            int fullMask, double halfMinY, double halfMaxY, double stepMinY, double stepMaxY) {
        // bit0=NW(-X,-Z), bit1=NE(+X,-Z), bit2=SW(-X,+Z), bit3=SE(+X,+Z)
        if (fullMask == 0b1010) {
            // 東側 (+X) がフル: X=[0.5,1], 西側 (-X) がハーフ: X=[0,0.5]
            boolean r = renderSubBox(rb, block, x, y, z, 0.5D, 0.0D, 0.0D, 1.0D, 1.0D, 1.0D, 1 << 4);
            r |= renderSubBox(rb, block, x, y, z, 0.0D, halfMinY, 0.0D, 0.5D, halfMaxY, 1.0D, 1 << 5);
            r |= renderSubBox(rb, block, x, y, z, 0.5D, stepMinY, 0.0D, 1.0D, stepMaxY, 1.0D, ALL_FACES & ~(1 << 4));
            return r;
        }
        if (fullMask == 0b0101) {
            // 西側 (-X) がフル: X=[0,0.5], 東側 (+X) がハーフ: X=[0.5,1]
            boolean r = renderSubBox(rb, block, x, y, z, 0.0D, 0.0D, 0.0D, 0.5D, 1.0D, 1.0D, 1 << 5);
            r |= renderSubBox(rb, block, x, y, z, 0.5D, halfMinY, 0.0D, 1.0D, halfMaxY, 1.0D, 1 << 4);
            r |= renderSubBox(rb, block, x, y, z, 0.0D, stepMinY, 0.0D, 0.5D, stepMaxY, 1.0D, ALL_FACES & ~(1 << 5));
            return r;
        }
        if (fullMask == 0b1100) {
            // 南側 (+Z) がフル: Z=[0.5,1], 北側 (-Z) がハーフ: Z=[0,0.5]
            boolean r = renderSubBox(rb, block, x, y, z, 0.0D, 0.0D, 0.5D, 1.0D, 1.0D, 1.0D, 1 << 2);
            r |= renderSubBox(rb, block, x, y, z, 0.0D, halfMinY, 0.0D, 1.0D, halfMaxY, 0.5D, 1 << 3);
            r |= renderSubBox(rb, block, x, y, z, 0.0D, stepMinY, 0.5D, 1.0D, stepMaxY, 1.0D, ALL_FACES & ~(1 << 2));
            return r;
        }
        // 0b0011: 北側 (-Z) がフル: Z=[0,0.5], 南側 (+Z) がハーフ: Z=[0.5,1]
        boolean r = renderSubBox(rb, block, x, y, z, 0.0D, 0.0D, 0.0D, 1.0D, 1.0D, 0.5D, 1 << 3);
        r |= renderSubBox(rb, block, x, y, z, 0.0D, halfMinY, 0.5D, 1.0D, halfMaxY, 1.0D, 1 << 2);
        r |= renderSubBox(rb, block, x, y, z, 0.0D, stepMinY, 0.0D, 1.0D, stepMaxY, 0.5D, ALL_FACES & ~(1 << 3));
        return r;
    }

    /**
     * 外角コーナー階段の描画: フル高さ 1 象限 + ハーフ L 字 (2 ボックス) + 露出蹴上げ 2 面。
     */
    private static boolean renderOuterCornerStairs(
            RenderBlocks rb, Block block, int x, int y, int z,
            int fullMask, double halfMinY, double halfMaxY, double stepMinY, double stepMaxY) {
        // フル象限の座標 (fx=0:-X, 1:+X; fz=0:-Z, 1:+Z)
        boolean fxPos = (fullMask == 0b0010 || fullMask == 0b1000); // NE or SE
        boolean fzPos = (fullMask == 0b0100 || fullMask == 0b1000); // SW or SE

        double fMinX = fxPos ? 0.5D : 0.0D;
        double fMaxX = fxPos ? 1.0D : 0.5D;
        double fMinZ = fzPos ? 0.5D : 0.0D;
        double fMaxZ = fzPos ? 1.0D : 0.5D;

        double oMinX = fxPos ? 0.0D : 0.5D;
        double oMaxX = fxPos ? 0.5D : 1.0D;
        double oMinZ = fzPos ? 0.0D : 0.5D;
        double oMaxZ = fzPos ? 0.5D : 1.0D;

        // フル象限の内側へ向く 2 面
        int innerXFace = fxPos ? 4 : 5; // -X or +X
        int innerZFace = fzPos ? 2 : 3; // -Z or +Z
        int oppXFace = fxPos ? 5 : 4;
        int oppZFace = fzPos ? 3 : 2;

        // 1. フル高さ 1 象限 (内側 2 面スキップ)
        boolean r = renderSubBox(rb, block, x, y, z, fMinX, 0.0D, fMinZ, fMaxX, 1.0D, fMaxZ,
                (1 << innerXFace) | (1 << innerZFace));
        // 2. フル象限の露出蹴上げ 2 面 (stepMinY..stepMaxY の内側 2 面のみ描画)
        r |= renderSubBox(rb, block, x, y, z, fMinX, stepMinY, fMinZ, fMaxX, stepMaxY, fMaxZ,
                ALL_FACES & ~((1 << innerXFace) | (1 << innerZFace)));
        // 3. ハーフ L 字の X 側 1/2 ストリップ (Z=[0,1], 内側の oppXFace をスキップ)
        r |= renderSubBox(rb, block, x, y, z, oMinX, halfMinY, 0.0D, oMaxX, halfMaxY, 1.0D, 1 << oppXFace);
        // 4. ハーフ L 字の残り 1 象限 (fMinX..fMaxX, oMinZ..oMaxZ; innerXFace と oppZFace をスキップ)
        r |= renderSubBox(rb, block, x, y, z, fMinX, halfMinY, oMinZ, fMaxX, halfMaxY, oMaxZ,
                (1 << innerXFace) | (1 << oppZFace));
        return r;
    }

    /**
     * 内角コーナー階段の描画: ハーフ 1 象限 + フル高さ L 字 (2 ボックス) + 露出蹴上げ 2 面。
     */
    private static boolean renderInnerCornerStairs(
            RenderBlocks rb, Block block, int x, int y, int z,
            int fullMask, double halfMinY, double halfMaxY, double stepMinY, double stepMaxY) {
        // ハーフ (欠けている) 1 象限を特定
        int halfMask = (~fullMask) & 0xF;
        boolean hxPos = (halfMask == 0b0010 || halfMask == 0b1000); // NE or SE
        boolean hzPos = (halfMask == 0b0100 || halfMask == 0b1000); // SW or SE

        double hMinX = hxPos ? 0.5D : 0.0D;
        double hMaxX = hxPos ? 1.0D : 0.5D;
        double hMinZ = hzPos ? 0.5D : 0.0D;
        double hMaxZ = hzPos ? 1.0D : 0.5D;

        double fMinX = hxPos ? 0.0D : 0.5D;
        double fMaxX = hxPos ? 0.5D : 1.0D;
        double fMinZ = hzPos ? 0.0D : 0.5D;
        double fMaxZ = hzPos ? 0.5D : 1.0D;

        // ハーフ象限からフル側へ向く 2 面
        int hInnerXFace = hxPos ? 4 : 5; // -X or +X
        int hInnerZFace = hzPos ? 2 : 3; // -Z or +Z
        // フル側からハーフ象限へ向く 2 面
        int fToHalfXFace = hxPos ? 5 : 4;
        int fToHalfZFace = hzPos ? 3 : 2;

        // 1. ハーフ 1 象限 (フル側と接する 2 面をスキップ)
        boolean r = renderSubBox(rb, block, x, y, z, hMinX, halfMinY, hMinZ, hMaxX, halfMaxY, hMaxZ,
                (1 << hInnerXFace) | (1 << hInnerZFace));
        // 2. フル L 字の X 側 1/2 ストリップ (fMinX..fMaxX, Z=[0,1]; ハーフ/隣フルと接する fToHalfXFace をスキップ)
        r |= renderSubBox(rb, block, x, y, z, fMinX, 0.0D, 0.0D, fMaxX, 1.0D, 1.0D, 1 << fToHalfXFace);
        // 3. フル L 字の残り 1 象限 (hMinX..hMaxX, fMinZ..fMaxZ; 隣フルと接する hInnerXFace とハーフと接する fToHalfZFace をスキップ)
        r |= renderSubBox(rb, block, x, y, z, hMinX, 0.0D, fMinZ, hMaxX, 1.0D, fMaxZ,
                (1 << hInnerXFace) | (1 << fToHalfZFace));
        // 4. 露出蹴上げ面 A (X ストリップからハーフ象限へ向く面: fMinX..fMaxX, stepMinY..stepMaxY, hMinZ..hMaxZ)
        r |= renderSubBox(rb, block, x, y, z, fMinX, stepMinY, hMinZ, fMaxX, stepMaxY, hMaxZ,
                ALL_FACES & ~(1 << fToHalfXFace));
        // 5. 露出蹴上げ面 B (Z 象限からハーフ象限へ向く面: hMinX..hMaxX, stepMinY..stepMaxY, fMinZ..fMaxZ)
        r |= renderSubBox(rb, block, x, y, z, hMinX, stepMinY, fMinZ, hMaxX, stepMaxY, fMaxZ,
                ALL_FACES & ~(1 << fToHalfZFace));
        return r;
    }

    private static boolean renderSubBox(
            RenderBlocks rb, Block block, int x, int y, int z,
            double minX, double minY, double minZ,
            double maxX, double maxY, double maxZ,
            int skipMask) {
        SKIP_FACE_MASK.set(Integer.valueOf(skipMask));
        block.setBlockBounds((float) minX, (float) minY, (float) minZ, (float) maxX, (float) maxY, (float) maxZ);
        rb.setRenderBounds(minX, minY, minZ, maxX, maxY, maxZ);
        return rb.renderStandardBlock(block, x, y, z);
    }

    /**
     * バニラ {@link BlockStairs} / {@code BlockSignPictureStairs} と同一のコーナー接続規則で、
     * 上段ステップが存在する象限ビットマスク (bit0=NW, bit1=NE, bit2=SW, bit3=SE) を返す。
     */
    private static int computeFullQuadrantMask(IBlockAccess world, int x, int y, int z, int facing,
            boolean upsideDown) {
        // デフォルト直線階段のフル象限
        int baseMask;
        int backDx = 0;
        int backDz = 0;
        switch (facing) {
            case 0: // 東 (+X): NE + SE
                baseMask = 0b1010;
                backDx = 1;
                break;
            case 1: // 西 (-X): NW + SW
                baseMask = 0b0101;
                backDx = -1;
                break;
            case 2: // 南 (+Z): SW + SE
                baseMask = 0b1100;
                backDz = 1;
                break;
            case 3: // 北 (-Z): NW + NE
            default:
                baseMask = 0b0011;
                backDz = -1;
                break;
        }

        // 1. 外角コーナー判定（背面側に同じ上下向きの直交階段がある場合）
        int backMeta = getStairMeta(world, x + backDx, y, z + backDz);
        if (backMeta >= 0 && ((backMeta & 4) != 0) == upsideDown) {
            int bf = backMeta & 3;
            if (facing <= 1 && bf >= 2) {
                int orthoMask = (bf == 2) ? 0b1100 : 0b0011;
                // 反対側の横隣に同じ向き・上下の階段があれば外角化しない（バニラ規則）
                int sideCheckDz = (bf == 2) ? -1 : 1;
                if (!isSameStair(world, x, y, z + sideCheckDz, facing, upsideDown)) {
                    return baseMask & orthoMask;
                }
            } else if (facing >= 2 && bf <= 1) {
                int orthoMask = (bf == 0) ? 0b1010 : 0b0101;
                int sideCheckDx = (bf == 0) ? -1 : 1;
                if (!isSameStair(world, x + sideCheckDx, y, z, facing, upsideDown)) {
                    return baseMask & orthoMask;
                }
            }
        }

        // 2. 内角コーナー判定（前面側に同じ上下向きの直交階段がある場合）
        int frontMeta = getStairMeta(world, x - backDx, y, z - backDz);
        if (frontMeta >= 0 && ((frontMeta & 4) != 0) == upsideDown) {
            int ff = frontMeta & 3;
            if (facing <= 1 && ff >= 2) {
                int orthoMask = (ff == 2) ? 0b1100 : 0b0011;
                int sideCheckDz = (ff == 2) ? 1 : -1;
                if (!isSameStair(world, x, y, z + sideCheckDz, facing, upsideDown)) {
                    return baseMask | orthoMask;
                }
            } else if (facing >= 2 && ff <= 1) {
                int orthoMask = (ff == 0) ? 0b1010 : 0b0101;
                int sideCheckDx = (ff == 0) ? 1 : -1;
                if (!isSameStair(world, x + sideCheckDx, y, z, facing, upsideDown)) {
                    return baseMask | orthoMask;
                }
            }
        }

        return baseMask;
    }

    private static boolean isStairLike(Block b) {
        return b instanceof BlockStairs || (b != null && SSPC_STAIRS_CLASS.equals(b.getClass().getName()));
    }

    private static int getStairMeta(IBlockAccess world, int x, int y, int z) {
        Block b = world.getBlock(x, y, z);
        if (isStairLike(b)) {
            return world.getBlockMetadata(x, y, z) & 7;
        }
        return -1;
    }

    private static boolean isSameStair(IBlockAccess world, int x, int y, int z, int facing, boolean upsideDown) {
        int m = getStairMeta(world, x, y, z);
        return m >= 0 && (m & 3) == facing && ((m & 4) != 0) == upsideDown;
    }
}
