package net.suzumiya.crosstie.client.dh;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import jp.ngt.rtm.RTMBlock;
import jp.ngt.rtm.block.tileentity.TileEntityPole;
import jp.ngt.rtm.electric.TileEntitySignal;
import net.minecraft.block.Block;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderBlocks;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.renderer.texture.TextureMap;
import net.minecraft.client.renderer.tileentity.TileEntityRendererDispatcher;
import net.minecraft.client.renderer.tileentity.TileEntitySpecialRenderer;
import net.minecraft.init.Blocks;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.world.IBlockAccess;
import net.minecraft.world.World;
import net.minecraft.world.biome.BiomeGenBase;
import net.minecraftforge.client.ForgeHooksClient;
import net.minecraftforge.client.MinecraftForgeClient;
import net.minecraftforge.common.util.ForgeDirection;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;

import java.lang.reflect.Field;

/**
 * {@code RTM:signal}（{@link TileEntitySignal}）にくっついた元ブロック
 * （{@code renderBlock} / {@code origTileEntity}）を DH 遠景パスで描画するための専用ヘルパー。
 *
 * <ul>
 *   <li>{@code origTileEntity}（例: {@link TileEntityPole} 等）がある場合は独立復元 TE の TESR を描画する。</li>
 *   <li>通常ブロック・非フルブロック（{@code renderType != -1}）の場合は {@link RenderBlocks} で
 *       1 ブロック分の DisplayList をブロックID+メタ+パス単位で共有キャッシュして描画する。</li>
 * </ul>
 */
@SideOnly(Side.CLIENT)
public final class DhSignalBaseRenderer {

    public static final String TAG_BLOCK_NAME = "blockName";
    public static final String TAG_BLOCK_META = "blockMeta";
    public static final String TAG_BASE_BLOCK_DATA = "BaseBlockData";
    public static final String TAG_SIGNAL_STATE = "State";
    public static final String TAG_SAME_BASE_UD = "sameBaseUD";

    private static final SingleBlockAccess DUMMY_ACCESS = new SingleBlockAccess();
    private static final RenderBlocks DUMMY_RENDER_BLOCKS = new RenderBlocks(DUMMY_ACCESS);
    private static final NBTTagCompound EMPTY_NBT = new NBTTagCompound();

    private static boolean reflectInit = false;
    private static Field fRenderBlock;
    private static Field fOrigTileEntity;

    private DhSignalBaseRenderer() {
    }

    private static void initReflection() {
        if (reflectInit) {
            return;
        }
        reflectInit = true;
        try {
            fRenderBlock = TileEntitySignal.class.getDeclaredField("renderBlock");
            fRenderBlock.setAccessible(true);
        } catch (Throwable ignored) {
            fRenderBlock = null;
        }
        try {
            fOrigTileEntity = TileEntitySignal.class.getDeclaredField("origTileEntity");
            fOrigTileEntity.setAccessible(true);
        } catch (Throwable ignored) {
            fOrigTileEntity = null;
        }
    }

    public static final class SignalBaseHandle {
        final Block baseBlock;
        final int baseMeta;
        final TileEntity origTe;
        final NBTTagCompound signalStateNbt;
        /** bit 0: y+1 が同じ非フル通常ブロック, bit 1: y-1 が同じ非フル通常ブロック */
        final byte sameBaseUD;

        SignalBaseHandle(Block baseBlock, int baseMeta, TileEntity origTe, NBTTagCompound signalStateNbt,
                byte sameBaseUD) {
            this.baseBlock = baseBlock;
            this.baseMeta = baseMeta & 0xF;
            this.origTe = origTe;
            this.signalStateNbt = signalStateNbt;
            this.sameBaseUD = sameBaseUD;
        }

        /** 元ブロック種別・メタ・上下連結（接着）状態が同一か。 */
        public boolean sameLookAs(SignalBaseHandle other) {
            return other != null && this.baseBlock == other.baseBlock && this.baseMeta == other.baseMeta
                    && this.sameBaseUD == other.sameBaseUD;
        }

        public boolean needsPass1() {
            if (origTe != null && origTe.shouldRenderInPass(1)) {
                return true;
            }
            return baseBlock != null && baseBlock != Blocks.air && baseBlock != RTMBlock.signal
                    && baseBlock.getRenderType() != -1 && baseBlock.canRenderInPass(1);
        }
    }

    /**
     * 未ロードチャンク描画用の {@code dummySignalTe} に元ブロック・元 TE・{@code ResourceState} を反映する。
     * これにより信号機スクリプトの {@code renderer.getBlock(entity)} / {@code isOpaqueCube(entity)} /
     * {@code DataMap} による突起・取付金具の切替が通常チャンクと完全一致する。
     */
    public static void applyToDummySignal(TileEntitySignal dummySig, SignalBaseHandle handle) {
        if (dummySig == null) {
            return;
        }
        initReflection();
        Block block = (handle != null) ? handle.baseBlock : null;
        TileEntity orig = (handle != null) ? handle.origTe : null;
        int meta = (handle != null) ? handle.baseMeta : 0;
        dummySig.blockMetadata = meta;
        if (fRenderBlock != null) {
            try {
                fRenderBlock.set(dummySig, block);
            } catch (Throwable ignored) {
            }
        }
        if (fOrigTileEntity != null) {
            try {
                fOrigTileEntity.set(dummySig, orig);
            } catch (Throwable ignored) {
            }
        }
        boolean isLiveInWorld = (dummySig.getWorldObj() != null
                && dummySig.getWorldObj().getTileEntity(dummySig.xCoord, dummySig.yCoord, dummySig.zCoord) == dummySig);
        dummySig.getResourceState().getDataMap().setEntity(null);
        try {
            NBTTagCompound stateTag = (handle != null && handle.signalStateNbt != null)
                    ? handle.signalStateNbt
                    : EMPTY_NBT;
            dummySig.getResourceState().readFromNBT(stateTag);
        } catch (Throwable ignored) {
        } finally {
            if (isLiveInWorld) {
                dummySig.getResourceState().getDataMap().setEntity(dummySig);
            }
        }
    }

    /**
     * サーバー同期パケット ({@code FarTeDescriptor.railNbt}) から元ブロック情報を復元する。
     */
    public static SignalBaseHandle createFromNbt(World world, NBTTagCompound baseNbt, int x, int y, int z) {
        if (baseNbt == null) {
            return null;
        }
        String blockName = baseNbt.getString(TAG_BLOCK_NAME);
        int blockMeta = baseNbt.getInteger(TAG_BLOCK_META) & 0xF;
        Block baseBlock = (blockName != null && !blockName.isEmpty()) ? Block.getBlockFromName(blockName) : null;

        TileEntity origTe = null;
        if (baseNbt.hasKey(TAG_BASE_BLOCK_DATA)) {
            try {
                NBTTagCompound teTag = baseNbt.getCompoundTag(TAG_BASE_BLOCK_DATA);
                if (teTag != null && !teTag.hasNoTags()) {
                    origTe = TileEntity.createAndLoadEntity((NBTTagCompound) teTag.copy());
                }
            } catch (Throwable ignored) {
                origTe = null;
            }
        }

        if (origTe == null && baseBlock == RTMBlock.linePole) {
            TileEntityPole pole = new TileEntityPole();
            pole.setModelNameNoSync(TileEntityPole.getFixedModelName(blockMeta));
            origTe = pole;
        }

        if (origTe != null) {
            origTe.xCoord = x;
            origTe.yCoord = y;
            origTe.zCoord = z;
            origTe.blockMetadata = blockMeta;
            origTe.setWorldObj(world);
            if (origTe instanceof jp.ngt.rtm.modelpack.IModelSelector) {
                try {
                    ((jp.ngt.rtm.modelpack.IModelSelector) origTe).getResourceState().getDataMap().setEntity(null);
                } catch (Throwable ignored) {
                }
            }
        }

        NBTTagCompound stateNbt = baseNbt.hasKey(TAG_SIGNAL_STATE)
                ? (NBTTagCompound) baseNbt.getCompoundTag(TAG_SIGNAL_STATE).copy()
                : null;
        byte sameBaseUD = baseNbt.getByte(TAG_SAME_BASE_UD);

        if (origTe == null && stateNbt == null && (baseBlock == null || baseBlock == Blocks.air
                || baseBlock == RTMBlock.signal || baseBlock.getRenderType() == -1)) {
            return null;
        }
        return new SignalBaseHandle(baseBlock, blockMeta, origTe, stateNbt, sameBaseUD);
    }

    /**
     * ロード済みチャンク上の {@link TileEntitySignal} から独立した元ブロック情報を構築する。
     */
    public static SignalBaseHandle createFromLive(World world, TileEntitySignal sig) {
        if (sig == null) {
            return null;
        }
        Block baseBlock = sig.getRenderBlock();
        int blockMeta = (world != null) ? (sig.getBlockMetadata() & 0xF) : (sig.blockMetadata & 0xF);
        if (blockMeta < 0) {
            blockMeta = 0;
        }

        TileEntity origTe = null;
        TileEntity liveOrig = sig.getOrigTileEntity();
        if (liveOrig != null) {
            try {
                NBTTagCompound teTag = new NBTTagCompound();
                liveOrig.writeToNBT(teTag);
                origTe = TileEntity.createAndLoadEntity(teTag);
            } catch (Throwable ignored) {
                origTe = null;
            }
        }

        if (origTe == null && baseBlock == RTMBlock.linePole) {
            TileEntityPole pole = new TileEntityPole();
            pole.setModelNameNoSync(TileEntityPole.getFixedModelName(blockMeta));
            origTe = pole;
        }

        if (origTe != null) {
            origTe.xCoord = sig.xCoord;
            origTe.yCoord = sig.yCoord;
            origTe.zCoord = sig.zCoord;
            origTe.blockMetadata = blockMeta;
            origTe.setWorldObj(world);
            if (origTe instanceof jp.ngt.rtm.modelpack.IModelSelector) {
                try {
                    ((jp.ngt.rtm.modelpack.IModelSelector) origTe).getResourceState().getDataMap().setEntity(null);
                } catch (Throwable ignored) {
                }
            }
        }

        NBTTagCompound stateNbt = null;
        try {
            stateNbt = sig.getResourceState().writeToNBT();
        } catch (Throwable ignored) {
        }

        byte sameBaseUD = 0;
        if (world != null && baseBlock != null && baseBlock != Blocks.air && baseBlock != RTMBlock.signal
                && baseBlock.getRenderType() != -1 && !baseBlock.isOpaqueCube()) {
            if (sig.yCoord + 1 < 256
                    && world.getBlock(sig.xCoord, sig.yCoord + 1, sig.zCoord) == baseBlock
                    && (world.getBlockMetadata(sig.xCoord, sig.yCoord + 1, sig.zCoord) & 0xF) == blockMeta) {
                sameBaseUD |= 1;
            }
            if (sig.yCoord - 1 >= 0
                    && world.getBlock(sig.xCoord, sig.yCoord - 1, sig.zCoord) == baseBlock
                    && (world.getBlockMetadata(sig.xCoord, sig.yCoord - 1, sig.zCoord) & 0xF) == blockMeta) {
                sameBaseUD |= 2;
            }
        }

        if (origTe == null && stateNbt == null && (baseBlock == null || baseBlock == Blocks.air
                || baseBlock == RTMBlock.signal || baseBlock.getRenderType() == -1)) {
            return null;
        }
        return new SignalBaseHandle(baseBlock, blockMeta, origTe, stateNbt, sameBaseUD);
    }

    /**
     * 信号機本体と同じ座標 ({@code rx, ry, rz}) に元ブロックを描画する。
     * 通常チャンクの {@code RenderSignal#renderBaseTileEntity} および
     * {@code RenderSignalBaseBlock#renderWorldBlock} と同一の座標系・見た目を再現する。
     */
    public static void renderBase(SignalBaseHandle handle, World world, double rx, double ry, double rz,
            int pass, boolean reverseZ) {
        if (handle == null) {
            return;
        }
        int depthFunc = reverseZ ? GL11.GL_GEQUAL : GL11.GL_LEQUAL;

        // 1. 元ブロックの TileEntity (例: RTM:linePole -> TileEntityPole 等)
        if (handle.origTe != null) {
            int prevRenderPass = MinecraftForgeClient.getRenderPass();
            try {
                TileEntity orig = handle.origTe;
                orig.setWorldObj(world);
                orig.blockMetadata = handle.baseMeta;
                TileEntitySpecialRenderer renderer = TileEntityRendererDispatcher.instance.getSpecialRenderer(orig);
                if (renderer != null && orig.shouldRenderInPass(pass)) {
                    ForgeHooksClient.setRenderPass(pass);
                    GL11.glPushMatrix();
                    GL11.glEnable(GL12.GL_RESCALE_NORMAL);
                    GL11.glTranslatef((float) rx, (float) ry, (float) rz);
                    try {
                        renderer.renderTileEntityAt(orig, 0.0D, 0.0D, 0.0D, 0.0F);
                    } finally {
                        GL11.glPopMatrix();
                        ForgeHooksClient.setRenderPass(prevRenderPass);
                        restoreGlState(pass, depthFunc);
                    }
                }
            } catch (Throwable ignored) {
                ForgeHooksClient.setRenderPass(prevRenderPass);
                restoreGlState(pass, depthFunc);
            }
        }

        // 2. 元ブロックの通常ブロック / ISBRH ジオメトリ (例: 石・壁・柵・フェンス・コンクリ柱等)
        // Angelica 2.2.5x の Tessellator は VBO 描画のため glNewList 内に記録されない。
        // そのため Tessellator.instance で直接 1 ブロックを描画する。
        Block block = handle.baseBlock;
        if (block != null && block != Blocks.air && block != RTMBlock.signal
                && block.getRenderType() != -1 && block.canRenderInPass(pass)) {
            GL11.glPushMatrix();
            try {
                Minecraft.getMinecraft().getTextureManager().bindTexture(TextureMap.locationBlocksTexture);
                GL11.glDisable(GL11.GL_LIGHTING);
                GL11.glEnable(GL11.GL_TEXTURE_2D);
                GL11.glEnable(GL11.GL_CULL_FACE);
                GL11.glEnable(GL11.GL_DEPTH_TEST);
                GL11.glDepthFunc(depthFunc);
                GL11.glDepthMask(pass == 0);
                GL11.glEnable(GL11.GL_ALPHA_TEST);
                GL11.glAlphaFunc(GL11.GL_GREATER, 0.1F);
                GL11.glColor4f(1.0F, 1.0F, 1.0F, 1.0F);
                GL11.glTranslatef((float) rx, (float) ry, (float) rz);

                DUMMY_ACCESS.set(block, handle.baseMeta, handle.origTe, handle.sameBaseUD);
                DUMMY_RENDER_BLOCKS.blockAccess = DUMMY_ACCESS;
                DUMMY_RENDER_BLOCKS.overrideBlockTexture = null;
                DUMMY_RENDER_BLOCKS.renderAllFaces = true;

                Tessellator tess = Tessellator.instance;
                tess.startDrawingQuads();
                tess.setBrightness(0x00F00000);
                tess.setColorOpaque_F(1.0F, 1.0F, 1.0F);
                DUMMY_RENDER_BLOCKS.renderBlockByRenderType(block, 0, 0, 0);
                if ((handle.sameBaseUD & 1) != 0) {
                    DUMMY_RENDER_BLOCKS.renderBlockByRenderType(block, 0, 1, 0);
                }
                if ((handle.sameBaseUD & 2) != 0) {
                    DUMMY_RENDER_BLOCKS.renderBlockByRenderType(block, 0, -1, 0);
                }
                tess.draw();
            } catch (Throwable ignored) {
                try {
                    Tessellator.instance.draw();
                } catch (Throwable ignored2) {
                }
            } finally {
                DUMMY_RENDER_BLOCKS.renderAllFaces = false;
                DUMMY_ACCESS.clear();
                GL11.glEnable(GL11.GL_LIGHTING);
                GL11.glPopMatrix();
                restoreGlState(pass, depthFunc);
            }
        }
    }

    private static void restoreGlState(int pass, int depthFunc) {
        GL11.glEnable(GL11.GL_CULL_FACE);
        GL11.glEnable(GL11.GL_TEXTURE_2D);
        GL11.glDepthFunc(depthFunc);
        if (pass == 0) {
            GL11.glDisable(GL11.GL_BLEND);
            GL11.glDepthMask(true);
        } else {
            GL11.glDepthMask(false);
        }
    }

    /**
     * キャッシュクリアフック（現在は直接描画のため no-op）。
     */
    public static void clearCache() {
    }

    /**
     * 1 ブロック単体ベイク用の最小 {@link IBlockAccess}。
     * (0, 0, 0) のみ対象ブロックを返し、周囲は空気・屋外昼間明るさを返す。
     */
    private static final class SingleBlockAccess implements IBlockAccess {
        private Block block = Blocks.air;
        private int meta = 0;
        private TileEntity tileEntity = null;
        private byte sameBaseUD = 0;

        void set(Block block, int meta, TileEntity tileEntity, byte sameBaseUD) {
            this.block = (block != null) ? block : Blocks.air;
            this.meta = meta & 0xF;
            this.tileEntity = tileEntity;
            this.sameBaseUD = sameBaseUD;
        }

        void clear() {
            this.block = Blocks.air;
            this.meta = 0;
            this.tileEntity = null;
            this.sameBaseUD = 0;
        }

        private boolean isTargetPos(int x, int y, int z) {
            if (x != 0 || z != 0) {
                return false;
            }
            if (y == 0) {
                return true;
            }
            if (y == 1) {
                return (sameBaseUD & 1) != 0;
            }
            if (y == -1) {
                return (sameBaseUD & 2) != 0;
            }
            return false;
        }

        @Override
        public Block getBlock(int x, int y, int z) {
            return isTargetPos(x, y, z) ? block : Blocks.air;
        }

        @Override
        public TileEntity getTileEntity(int x, int y, int z) {
            return (x == 0 && y == 0 && z == 0) ? tileEntity : null;
        }

        @Override
        public int getLightBrightnessForSkyBlocks(int x, int y, int z, int minBlockLight) {
            return 0x00F00000;
        }

        @Override
        public int getBlockMetadata(int x, int y, int z) {
            return isTargetPos(x, y, z) ? meta : 0;
        }

        @Override
        public int isBlockProvidingPowerTo(int x, int y, int z, int side) {
            return 0;
        }

        @Override
        public boolean isAirBlock(int x, int y, int z) {
            return !isTargetPos(x, y, z) || block == Blocks.air;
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
            return (x == 0 && y == 0 && z == 0) && block.isOpaqueCube();
        }
    }
}
