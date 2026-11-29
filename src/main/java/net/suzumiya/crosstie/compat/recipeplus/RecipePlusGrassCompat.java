package net.suzumiya.crosstie.compat.recipeplus;

import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.block.Block;
import net.minecraft.world.IBlockAccess;
import net.suzumiya.crosstie.compat.mimic.MimicBlockCompat;

/**
 * RecipePlusMod (1.3.0 / 1.6.0 共通) の Ex草ブロックおよび
 * 擬態ブロック（Suzumiya-KwsmMod SSPC / BambooMod / Ha10gen's BuildingMaterialMod）の
 * 草ブロック判定ヘルパー。
 *
 * <p>マルチスレッドチャンクビルド (Angelica / Celeritas) からも安全に呼び出せるよう
 * {@link ConcurrentHashMap} でクラス単位にキャッシュする。
 */
public final class RecipePlusGrassCompat {

    private static final ConcurrentHashMap<Class<?>, Boolean> GRASS_BLOCK_CLASS_CACHE = new ConcurrentHashMap<>();

    private RecipePlusGrassCompat() {
    }

    public static boolean isRecipePlusGrassBlock(Block block) {
        if (block == null) {
            return false;
        }
        Class<?> clazz = block.getClass();
        Boolean cached = GRASS_BLOCK_CLASS_CACHE.get(clazz);
        if (cached != null) {
            return cached.booleanValue();
        }
        boolean match = isRecipePlusGrassClassName(clazz.getName());
        GRASS_BLOCK_CLASS_CACHE.putIfAbsent(clazz, Boolean.valueOf(match));
        return match;
    }

    /**
     * ワールド座標上のブロックが草ブロック互換（側面・下面の土部分にバイオーム草色を
     * 誤適用しない対象）かどうかを判定する。
     *
     * <p>RecipePlusMod の Ex草ブロック、または SSPC / Bamboo / H10BM の擬態ブロックが
     * 草ブロックに擬態している場合に {@code true} を返す。
     */
    public static boolean isGrassCompatBlock(IBlockAccess world, Block block, int x, int y, int z) {
        if (block == null) {
            return false;
        }
        if (isRecipePlusGrassBlock(block)) {
            return true;
        }
        return MimicBlockCompat.isGrassMimic(world, block, x, y, z);
    }

    /**
     * 座標依存で草ブロックへ擬態している動的擬態ブロック（SSPC / Bamboo / H10BM）かどうかを判定する。
     */
    public static boolean isDynamicGrassMimic(IBlockAccess world, Block block, int x, int y, int z) {
        return MimicBlockCompat.isGrassMimic(world, block, x, y, z);
    }

    /**
     * 後方互換エイリアス。
     */
    public static boolean isSspcGrassMimic(IBlockAccess world, Block block, int x, int y, int z) {
        return MimicBlockCompat.isGrassMimic(world, block, x, y, z);
    }

    private static boolean isRecipePlusGrassClassName(String name) {
        return "com.RecipePlus.block.BlockExStairsGrass".equals(name)
                || "com.RecipePlus.block.BlockExSlabGrass".equals(name)
                || "com.RecipePlus.block.BlockExQuarterSlabGrass".equals(name)
                || "com.RecipePlus.block.BlockExFenceGrass".equals(name)
                || "com.RecipePlus.block.BlockExFenceGateGrass".equals(name)
                || "com.RecipePlus.block.BlockExWallGrass".equals(name);
    }
}
