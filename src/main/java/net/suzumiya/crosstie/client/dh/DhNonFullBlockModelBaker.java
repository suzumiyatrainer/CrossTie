package net.suzumiya.crosstie.client.dh;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import net.minecraft.block.Block;
import net.minecraft.block.BlockBush;
import net.minecraft.block.BlockLeavesBase;
import net.minecraft.block.BlockLilyPad;
import net.minecraft.block.BlockVine;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderBlocks;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.renderer.texture.TextureMap;
import net.minecraft.init.Blocks;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.IIcon;
import net.minecraft.world.IBlockAccess;
import net.minecraft.world.biome.BiomeGenBase;
import net.minecraftforge.common.util.ForgeDirection;
import net.suzumiya.crosstie.CrossTie;

import java.lang.reflect.Array;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Distant Horizons 3.4.1 (1.7.10) の
 * {@code ClientBlockStateTextureCache#bakeModel} を拡張し、 バニラおよび全 Mod
 * の非フルブロック（フェンス・塀・階段・ハーフブロック・鉄格子・ランタン・SSLM 等の
 * {@code ISimpleBlockRenderingHandler} ブロックを含む）の実際の 3D 形状を Minecraft 1.7.10 の
 * {@link RenderBlocks} から自動キャプチャして {@code DhBlockModelQuad[]} へ変換する。
 *
 * <p>
 * GTNHLib の {@code TessellatorManager}（スレッドローカル {@code CapturingTessellator}）を
 * リフレクション経由で使用するため、DH ワーカースレッドから直接呼び出してもメインスレッドと競合せず、 OpenGL 呼び出しゼロ・Mod
 * 固有のハードコードゼロで全 Mod の特殊形状ブロックを網羅する。
 * </p>
 */
@SideOnly(Side.CLIENT)
public final class DhNonFullBlockModelBaker {

    private static volatile boolean reflectInit = false;
    private static volatile boolean reflectOk = false;

    // DH 3.4.1 リフレクション
    private static Class<?> clsDhBlockModelQuad;
    private static Constructor<?> ctorDhBlockModelQuad;
    private static Method mGetWrappedMcObject;
    private static Method mIsAir;
    private static Method mIsLiquid;
    private static Method mIsFullBlock;
    private static Method mBakeSpriteTexture;
    private static Method mGetFaceTexture;
    private static Object dirUp;

    // GTNHLib TessellatorManager / ModelQuadView リフレクション
    private static Method mStartCapturingAndGet;
    private static Method mStopCapturingToPooledQuads;
    private static Method mClearQuads;
    private static Method mQuadGetX;
    private static Method mQuadGetY;
    private static Method mQuadGetZ;
    private static Method mQuadGetTexU;
    private static Method mQuadGetTexV;

    // TextureMap.mapUploadedSprites リフレクション
    private static Field fMapUploadedSprites;

    private static final float[] FULL_TILE_U = new float[] { 0.0F, 0.0F, 1.0F, 1.0F };
    private static final float[] FULL_TILE_V = new float[] { 0.0F, 1.0F, 1.0F, 0.0F };

    private DhNonFullBlockModelBaker() {
    }

    @SuppressWarnings({ "unchecked", "rawtypes" })
    private static void ensureReflect() {
        if (reflectInit) {
            return;
        }
        synchronized (DhNonFullBlockModelBaker.class) {
            if (reflectInit) {
                return;
            }
            try {
                Class<?> clsBsw = Class.forName("com.seibel.distanthorizons.common.wrappers.block.BlockStateWrapper");
                Class<?> clsTexCache = Class
                        .forName("com.seibel.distanthorizons.common.wrappers.block.ClientBlockStateTextureCache");
                Class<?> clsFaceTex = Class
                        .forName("com.seibel.distanthorizons.core.dataObjects.render.textures.BlockFaceTexture");
                Class<?> clsEDhDir = Class.forName("com.seibel.distanthorizons.core.enums.EDhDirection");
                clsDhBlockModelQuad = Class
                        .forName("com.seibel.distanthorizons.core.dataObjects.render.textures.DhBlockModelQuad");

                ctorDhBlockModelQuad = clsDhBlockModelQuad.getConstructor(float[].class, float[].class, float[].class,
                        float[].class, float[].class, clsFaceTex, clsEDhDir, boolean.class, clsEDhDir, boolean.class);

                mGetWrappedMcObject = clsBsw.getMethod("getWrappedMcObject");
                mIsAir = clsBsw.getMethod("isAir");
                mIsLiquid = clsBsw.getMethod("isLiquid");
                mIsFullBlock = clsBsw.getMethod("isFullBlock");

                mBakeSpriteTexture = clsTexCache.getDeclaredMethod("bakeSpriteTexture", TextureAtlasSprite.class);
                mBakeSpriteTexture.setAccessible(true);
                mGetFaceTexture = clsTexCache.getMethod("getFaceTexture", clsBsw, clsEDhDir);

                dirUp = Enum.valueOf((Class<Enum>) clsEDhDir, "UP");

                // GTNHLib TessellatorManager
                Class<?> clsTm = Class.forName("com.gtnewhorizon.gtnhlib.client.renderer.TessellatorManager");
                Class<?> clsCapTess = Class.forName("com.gtnewhorizon.gtnhlib.client.renderer.CapturingTessellator");
                Class<?> clsQuadView = Class
                        .forName("com.gtnewhorizon.gtnhlib.client.renderer.cel.model.quad.ModelQuadView");

                mStartCapturingAndGet = clsTm.getMethod("startCapturingAndGet");
                mStopCapturingToPooledQuads = clsTm.getMethod("stopCapturingToPooledQuads");
                mClearQuads = clsCapTess.getMethod("clearQuads");

                mQuadGetX = clsQuadView.getMethod("getX", int.class);
                mQuadGetY = clsQuadView.getMethod("getY", int.class);
                mQuadGetZ = clsQuadView.getMethod("getZ", int.class);
                mQuadGetTexU = clsQuadView.getMethod("getTexU", int.class);
                mQuadGetTexV = clsQuadView.getMethod("getTexV", int.class);

                // TextureMap.mapUploadedSprites (MCP / SRG)
                for (String fn : new String[] { "mapUploadedSprites", "field_94252_e" }) {
                    try {
                        Field f = TextureMap.class.getDeclaredField(fn);
                        f.setAccessible(true);
                        fMapUploadedSprites = f;
                        break;
                    } catch (NoSuchFieldException ignored) {
                    }
                }

                reflectOk = true;
                CrossTie.LOGGER.info("[CrossTie-DH-ModelBaker] Initialized non-full-block model baker successfully.");
            } catch (Throwable t) {
                reflectOk = false;
                CrossTie.LOGGER.warn("[CrossTie-DH-ModelBaker] Failed to initialize reflection: {}", t.toString());
            } finally {
                reflectInit = true;
            }
        }
    }

    /**
     * {@code ClientBlockStateTextureCache#bakeModel(BlockStateWrapper)}
     * から呼ばれるエントリポイント。
     *
     * @return 非フルブロックの 3D クワッド配列 ({@code DhBlockModelQuad[]})。 フルブロックや対象外、または失敗時は
     *         {@code null}（元の空配列処理へ委譲）。
     */
    public static Object tryBakeModel(Object blockStateWrapper) {
        if (blockStateWrapper == null) {
            return null;
        }
        ensureReflect();
        if (!reflectOk) {
            return null;
        }

        try {
            if (((Boolean) mIsAir.invoke(blockStateWrapper)).booleanValue()
                    || ((Boolean) mIsLiquid.invoke(blockStateWrapper)).booleanValue()) {
                return null;
            }

            Object raw = mGetWrappedMcObject.invoke(blockStateWrapper);
            if (!(raw instanceof Object[])) {
                return null;
            }
            Object[] pair = (Object[]) raw;
            if (pair.length < 2 || !(pair[0] instanceof Block) || !(pair[1] instanceof Integer)) {
                return null;
            }
            Block block = (Block) pair[0];
            int meta = ((Integer) pair[1]).intValue();

            // 通常フルブロック（石・土・木材・ガラス等）は DH 標準の高速フルブロック描画を維持
            boolean dhFull = ((Boolean) mIsFullBlock.invoke(blockStateWrapper)).booleanValue();
            if (dhFull && block.renderAsNormalBlock()) {
                return null;
            }

            // TESR 専用（renderType < 0）はプロキシ描画または無視対象のためスキップ
            if (block.getRenderType() < 0) {
                return null;
            }

            // DH 無視リストに含まれる RTM ブロック（signal / LRBase / LRCore 等）は TE 必須 ISBRH のため即スキップ
            if (DistantHorizonsCompat.isIgnoredRtmBlock(block)) {
                return null;
            }

            return captureBlockQuads(blockStateWrapper, block, meta);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static Object captureBlockQuads(Object blockStateWrapper, Block block, int meta) {
        SingleBlockAccess access = new SingleBlockAccess(block, meta);
        RenderBlocks rb = new RenderBlocks(access);

        Object capTess = null;
        List<?> captured = null;
        boolean started = false;
        try {
            capTess = mStartCapturingAndGet.invoke(null);
            started = true;
            ((Tessellator) capTess).startDrawingQuads();
            rb.renderBlockByRenderType(block, 0, 0, 0);
            captured = (List<?>) mStopCapturingToPooledQuads.invoke(null);
            started = false;
            if (captured == null || captured.isEmpty()) {
                return null;
            }

            // 6面の基本スプライトを事前収集（99% のクワッドはこれで O(1) ヒット）
            TextureAtlasSprite[] sideSprites = collectSideSprites(block, meta);
            Map<TextureAtlasSprite, Object> texCache = new HashMap<TextureAtlasSprite, Object>();
            Object fallbackTex = null;
            boolean tinted = isTintedBlock(block);

            List<Object> outQuads = new ArrayList<Object>(captured.size());
            for (int q = 0; q < captured.size(); q++) {
                Object mq = captured.get(q);
                float[] xs = new float[4];
                float[] ys = new float[4];
                float[] zs = new float[4];
                float[] us = new float[4];
                float[] vs = new float[4];

                float sumU = 0.0F;
                float sumV = 0.0F;
                boolean validCoords = true;
                for (int v = 0; v < 4; v++) {
                    float x = ((Float) mQuadGetX.invoke(mq, Integer.valueOf(v))).floatValue();
                    float y = ((Float) mQuadGetY.invoke(mq, Integer.valueOf(v))).floatValue();
                    float z = ((Float) mQuadGetZ.invoke(mq, Integer.valueOf(v))).floatValue();
                    if (Float.isNaN(x) || Float.isNaN(y) || Float.isNaN(z) || Float.isInfinite(x) || Float.isInfinite(y)
                            || Float.isInfinite(z)) {
                        validCoords = false;
                        break;
                    }
                    // DH の量子化範囲に安全に収める
                    xs[v] = clamp(x, -0.5F, 1.5F);
                    ys[v] = clamp(y, -0.5F, 1.5F);
                    zs[v] = clamp(z, -0.5F, 1.5F);
                    us[v] = ((Float) mQuadGetTexU.invoke(mq, Integer.valueOf(v))).floatValue();
                    vs[v] = ((Float) mQuadGetTexV.invoke(mq, Integer.valueOf(v))).floatValue();
                    sumU += us[v];
                    sumV += vs[v];
                }
                if (!validCoords || isDegenerateQuad(xs, ys, zs)) {
                    continue;
                }

                float avgU = sumU * 0.25F;
                float avgV = sumV * 0.25F;
                TextureAtlasSprite sprite = findSpriteForUv(sideSprites, avgU, avgV);

                float[] relU;
                float[] relV;
                Object faceTex;
                if (sprite != null) {
                    float minU = sprite.getMinU();
                    float spanU = sprite.getMaxU() - minU;
                    float minV = sprite.getMinV();
                    float spanV = sprite.getMaxV() - minV;
                    relU = new float[4];
                    relV = new float[4];
                    for (int v = 0; v < 4; v++) {
                        relU[v] = (spanU > 1.0E-6F) ? clamp((us[v] - minU) / spanU, 0.0F, 1.0F) : FULL_TILE_U[v];
                        relV[v] = (spanV > 1.0E-6F) ? clamp((vs[v] - minV) / spanV, 0.0F, 1.0F) : FULL_TILE_V[v];
                    }
                    faceTex = texCache.get(sprite);
                    if (faceTex == null) {
                        faceTex = mBakeSpriteTexture.invoke(null, sprite);
                        if (faceTex != null) {
                            texCache.put(sprite, faceTex);
                        }
                    }
                } else {
                    relU = FULL_TILE_U;
                    relV = FULL_TILE_V;
                    if (fallbackTex == null) {
                        fallbackTex = mGetFaceTexture.invoke(null, blockStateWrapper, dirUp);
                    }
                    faceTex = fallbackTex;
                }

                if (faceTex == null) {
                    continue;
                }

                Object dhQuad = ctorDhBlockModelQuad.newInstance(xs, ys, zs, relU, relV, faceTex, null,
                        Boolean.valueOf(tinted), null, Boolean.TRUE);
                outQuads.add(dhQuad);
            }

            if (outQuads.isEmpty()) {
                return null;
            }
            Object arr = Array.newInstance(clsDhBlockModelQuad, outQuads.size());
            for (int i = 0; i < outQuads.size(); i++) {
                Array.set(arr, i, outQuads.get(i));
            }
            return arr;
        } catch (Throwable ignored) {
            return null;
        } finally {
            if (started) {
                try {
                    mStopCapturingToPooledQuads.invoke(null);
                } catch (Throwable ignored) {
                }
            }
            if (capTess != null) {
                try {
                    mClearQuads.invoke(capTess);
                } catch (Throwable ignored) {
                }
            }
        }
    }

    private static TextureAtlasSprite[] collectSideSprites(Block block, int meta) {
        TextureAtlasSprite[] sprites = new TextureAtlasSprite[6];
        for (int side = 0; side < 6; side++) {
            try {
                IIcon icon = block.getIcon(side, meta);
                if (icon instanceof TextureAtlasSprite) {
                    sprites[side] = (TextureAtlasSprite) icon;
                }
            } catch (Throwable ignored) {
            }
        }
        return sprites;
    }

    private static TextureAtlasSprite findSpriteForUv(TextureAtlasSprite[] sideSprites, float u, float v) {
        final float eps = 1.0E-4F;
        for (int i = 0; i < sideSprites.length; i++) {
            TextureAtlasSprite s = sideSprites[i];
            if (s != null && u >= s.getMinU() - eps && u <= s.getMaxU() + eps && v >= s.getMinV() - eps
                    && v <= s.getMaxV() + eps) {
                return s;
            }
        }
        // 6面以外のサブスプライト（Mod の ISBRH が別テクスチャを使う場合）をアトラスから検索
        if (fMapUploadedSprites != null) {
            try {
                Minecraft mc = Minecraft.getMinecraft();
                TextureMap map = (mc != null) ? mc.getTextureMapBlocks() : null;
                if (map != null) {
                    @SuppressWarnings("unchecked")
                    Map<?, ?> uploaded = (Map<?, ?>) fMapUploadedSprites.get(map);
                    if (uploaded != null) {
                        for (Object val : uploaded.values()) {
                            if (val instanceof TextureAtlasSprite) {
                                TextureAtlasSprite s = (TextureAtlasSprite) val;
                                if (u >= s.getMinU() - eps && u <= s.getMaxU() + eps && v >= s.getMinV() - eps
                                        && v <= s.getMaxV() + eps) {
                                    return s;
                                }
                            }
                        }
                    }
                }
            } catch (Throwable ignored) {
            }
        }
        for (int i = 0; i < sideSprites.length; i++) {
            if (sideSprites[i] != null) {
                return sideSprites[i];
            }
        }
        return null;
    }

    private static boolean isTintedBlock(Block block) {
        return (block instanceof BlockBush) || (block instanceof BlockLeavesBase) || (block instanceof BlockVine)
                || (block instanceof BlockLilyPad);
    }

    private static boolean isDegenerateQuad(float[] xs, float[] ys, float[] zs) {
        float ax = xs[2] - xs[0];
        float ay = ys[2] - ys[0];
        float az = zs[2] - zs[0];
        float bx = xs[3] - xs[1];
        float by = ys[3] - ys[1];
        float bz = zs[3] - zs[1];
        float cx = ay * bz - az * by;
        float cy = az * bx - ax * bz;
        float cz = ax * by - ay * bx;
        return (cx * cx + cy * cy + cz * cz) < 1.0E-10F;
    }

    private static float clamp(float val, float min, float max) {
        return val < min ? min : (val > max ? max : val);
    }

    /**
     * (0, 0, 0) にのみ対象ブロックを配置した軽量な孤立 {@link IBlockAccess}。
     * 周囲は空気を返すため、フェンスは単独の柱、階段・ハーフ・ランタン等はそのままの形状でキャプチャされる。
     */
    private static final class SingleBlockAccess implements IBlockAccess {
        private final Block block;
        private final int meta;

        SingleBlockAccess(Block block, int meta) {
            this.block = block;
            this.meta = meta;
        }

        @Override
        public Block getBlock(int x, int y, int z) {
            return (x == 0 && y == 0 && z == 0) ? this.block : Blocks.air;
        }

        @Override
        public TileEntity getTileEntity(int x, int y, int z) {
            return null;
        }

        @Override
        public int getLightBrightnessForSkyBlocks(int x, int y, int z, int minBlockLight) {
            return 0x00F000F0;
        }

        @Override
        public int getBlockMetadata(int x, int y, int z) {
            return (x == 0 && y == 0 && z == 0) ? this.meta : 0;
        }

        @Override
        public int isBlockProvidingPowerTo(int x, int y, int z, int direction) {
            return 0;
        }

        @Override
        public boolean isAirBlock(int x, int y, int z) {
            return !(x == 0 && y == 0 && z == 0);
        }

        @Override
        public BiomeGenBase getBiomeGenForCoords(int x, int z) {
            return BiomeGenBase.plains;
        }

        @Override
        public int getHeight() {
            return 256;
        }

        @Override
        public boolean extendedLevelsInChunkCache() {
            return false;
        }

        @Override
        public boolean isSideSolid(int x, int y, int z, ForgeDirection side, boolean _default) {
            return false;
        }
    }
}
