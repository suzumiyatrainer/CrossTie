package net.suzumiya.crosstie.mixins.recipeplus;

import net.minecraft.block.Block;
import net.minecraft.client.renderer.RenderBlocks;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.init.Blocks;
import net.minecraft.util.IIcon;
import net.minecraft.world.IBlockAccess;
import net.minecraftforge.client.ForgeHooksClient;
import net.suzumiya.crosstie.compat.mimic.GlassStairsRenderCompat;
import net.suzumiya.crosstie.compat.mimic.MimicBlockCompat;
import net.suzumiya.crosstie.compat.recipeplus.RecipePlusGrassCompat;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * RecipePlusMod の Ex草ブロック (階段・ハーフ・クォーター・フェンス・フェンスゲート・壁) および
 * 擬態ブロック（Suzumiya-KwsmMod SSPC / BambooMod / Ha10gen's BuildingMaterialMod）について:
 * <ul>
 *   <li>草ブロック擬態時の側面・下面の土部分へのバイオーム草色ティント誤適用防止 (AO ON/OFF 両対応)</li>
 *   <li>ガラス・氷等の半透明ブロック擬態時のレンダーパス動的選別 (pass 0 / pass 1)</li>
 *   <li>同色ガラス擬態時の隣接面カリング ({@link Block#shouldSideBeRendered})</li>
 *   <li>RecipePlus Exガラス階段および各種擬態ガラス階段のブロック内重複面・内壁除去</li>
 * </ul>
 * を行う Mixin。
 *
 * <p>
 * CrossTie は refmap 非生成構成のため、SRG 名と MCP 名の両方を明示して
 * {@code remap = false} で注入する。
 */
@Mixin(value = RenderBlocks.class, remap = false)
public abstract class RenderBlocksRecipePlusGrassMixin {

        // --- 擬態ブロックのレンダーパス選別 (pass 0: 不透明/カットアウト, pass 1: 半透明ガラス等)
        //     および ガラス階段のブロック内つなぎ目・重複面除去描画 ---

        @Inject(method = { "func_147805_b",
                        "renderBlockByRenderType" }, at = @At("HEAD"), cancellable = true, remap = false, require = 0)
        private void crosstie$filterMimicRenderPass(Block block, int x, int y, int z,
                        CallbackInfoReturnable<Boolean> cir) {
                RenderBlocks self = (RenderBlocks) (Object) this;
                if (MimicBlockCompat.isMimicBlock(block)) {
                        int currentPass = ForgeHooksClient.getWorldRenderPass();
                        if (currentPass >= 0) {
                                int expectedPass = MimicBlockCompat.getExpectedRenderPass(self.blockAccess, block, x, y,
                                                z);
                                if (currentPass != expectedPass) {
                                        cir.setReturnValue(Boolean.FALSE);
                                        return;
                                }
                        }
                }
                if (GlassStairsRenderCompat.isGlassStairs(self.blockAccess, block, x, y, z)) {
                        boolean rendered = GlassStairsRenderCompat.renderSeamlessGlassStairs(self, block, x, y, z);
                        cir.setReturnValue(Boolean.valueOf(rendered));
                }
        }

        // --- 擬態ガラスブロックの隣接面カリング & ガラス階段内部面スキップ (shouldSideBeRendered / func_149646_a) ---

        @Unique
        private boolean crosstie$shouldSideBeRenderedWithMimicGlass(Block block, IBlockAccess world, int nx, int ny,
                        int nz, int side) {
                if (GlassStairsRenderCompat.shouldSkipInternalFace(side)) {
                        return false;
                }
                RenderBlocks self = (RenderBlocks) (Object) this;
                Boolean override = MimicBlockCompat.shouldSideBeRenderedForMimicGlass(self, block, world, nx, ny, nz,
                                side);
                if (override != null) {
                        return override.booleanValue();
                }
                return block.shouldSideBeRendered(world, nx, ny, nz, side);
        }

        @Redirect(method = { "func_147736_d", "renderStandardBlockWithColorMultiplier", "func_147751_a",
                        "renderStandardBlockWithAmbientOcclusion", "func_147808_b",
                        "renderStandardBlockWithAmbientOcclusionPartial" }, at = @At(value = "INVOKE", target = "Lnet/minecraft/block/Block;func_149646_a(Lnet/minecraft/world/IBlockAccess;IIII)Z"), remap = false, require = 0)
        private boolean crosstie$cullMimicGlassSideSrg(Block targetBlock, IBlockAccess world, int nx, int ny, int nz,
                        int side) {
                return crosstie$shouldSideBeRenderedWithMimicGlass(targetBlock, world, nx, ny, nz, side);
        }

        @Redirect(method = { "func_147736_d", "renderStandardBlockWithColorMultiplier", "func_147751_a",
                        "renderStandardBlockWithAmbientOcclusion", "func_147808_b",
                        "renderStandardBlockWithAmbientOcclusionPartial" }, at = @At(value = "INVOKE", target = "Lnet/minecraft/block/Block;shouldSideBeRendered(Lnet/minecraft/world/IBlockAccess;IIII)Z"), remap = false, require = 0)
        private boolean crosstie$cullMimicGlassSideMcp(Block targetBlock, IBlockAccess world, int nx, int ny, int nz,
                        int side) {
                return crosstie$shouldSideBeRenderedWithMimicGlass(targetBlock, world, nx, ny, nz, side);
        }

        @Unique
        private void crosstie$applyUnmultipliedColor(Tessellator tessellator, float cr, float cg, float cb,
                        Block block, int x, int y, int z, float r, float g, float b) {
                IBlockAccess world = ((RenderBlocks) (Object) this).blockAccess;
                if ((r != 1.0F || g != 1.0F || b != 1.0F)
                                && RecipePlusGrassCompat.isGrassCompatBlock(world, block, x, y, z)) {
                        float nr = r > 0.0F ? cr / r : cr;
                        float ng = g > 0.0F ? cg / g : cg;
                        float nb = b > 0.0F ? cb / b : cb;
                        tessellator.setColorOpaque_F(nr, ng, nb);
                } else {
                        tessellator.setColorOpaque_F(cr, cg, cb);
                }
        }

        @Unique
        private IIcon crosstie$resolveGrassTopIconForAo(RenderBlocks self, Block iconBlock, Block block,
                        int x, int y, int z, float r, float g, float b) {
                if (RecipePlusGrassCompat.isDynamicGrassMimic(self.blockAccess, block, x, y, z)) {
                        IIcon topIcon = block.getIcon(self.blockAccess, x, y, z, 1);
                        if (topIcon != null) {
                                return topIcon;
                        }
                        return Blocks.grass.getIcon(1, 0);
                }
                return self.getBlockIcon(iconBlock);
        }

        // --- AO パス (スムースライティング ON): SSPC 草擬態時の grass_top 判定補正 ---

        @Redirect(method = { "func_147751_a", "renderStandardBlockWithAmbientOcclusion", "func_147808_b",
                        "renderStandardBlockWithAmbientOcclusionPartial" }, at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/RenderBlocks;func_147745_b(Lnet/minecraft/block/Block;)Lnet/minecraft/util/IIcon;"), remap = false, require = 0)
        private IIcon crosstie$fixSspcGrassAoTopIconSrg(RenderBlocks self, Block iconBlock, Block block, int x, int y,
                        int z, float r, float g, float b) {
                return crosstie$resolveGrassTopIconForAo(self, iconBlock, block, x, y, z, r, g, b);
        }

        @Redirect(method = { "func_147751_a", "renderStandardBlockWithAmbientOcclusion", "func_147808_b",
                        "renderStandardBlockWithAmbientOcclusionPartial" }, at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/RenderBlocks;getBlockIcon(Lnet/minecraft/block/Block;)Lnet/minecraft/util/IIcon;"), remap = false, require = 0)
        private IIcon crosstie$fixSspcGrassAoTopIconMcp(RenderBlocks self, Block iconBlock, Block block, int x, int y,
                        int z, float r, float g, float b) {
                return crosstie$resolveGrassTopIconForAo(self, iconBlock, block, x, y, z, r, g, b);
        }

        // --- SRG (実機環境: func_147736_d / func_78386_a) ---

        @Redirect(method = { "func_147736_d",
                        "renderStandardBlockWithColorMultiplier" }, at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/Tessellator;func_78386_a(FFF)V", ordinal = 0), remap = false, require = 0)
        private void crosstie$fixGrassColorYNegSrg(Tessellator tessellator, float cr, float cg, float cb, Block block,
                        int x, int y, int z, float r, float g, float b) {
                crosstie$applyUnmultipliedColor(tessellator, cr, cg, cb, block, x, y, z, r, g, b);
        }

        @Redirect(method = { "func_147736_d",
                        "renderStandardBlockWithColorMultiplier" }, at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/Tessellator;func_78386_a(FFF)V", ordinal = 2), remap = false, require = 0)
        private void crosstie$fixGrassColorZNegBaseSrg(Tessellator tessellator, float cr, float cg, float cb,
                        Block block, int x, int y, int z, float r, float g, float b) {
                crosstie$applyUnmultipliedColor(tessellator, cr, cg, cb, block, x, y, z, r, g, b);
        }

        @Redirect(method = { "func_147736_d",
                        "renderStandardBlockWithColorMultiplier" }, at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/Tessellator;func_78386_a(FFF)V", ordinal = 3), remap = false, require = 0)
        private void crosstie$fixGrassColorZNegOverlaySrg(Tessellator tessellator, float cr, float cg, float cb,
                        Block block, int x, int y, int z, float r, float g, float b) {
                crosstie$applyUnmultipliedColor(tessellator, cr, cg, cb, block, x, y, z, r, g, b);
        }

        @Redirect(method = { "func_147736_d",
                        "renderStandardBlockWithColorMultiplier" }, at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/Tessellator;func_78386_a(FFF)V", ordinal = 4), remap = false, require = 0)
        private void crosstie$fixGrassColorZPosBaseSrg(Tessellator tessellator, float cr, float cg, float cb,
                        Block block, int x, int y, int z, float r, float g, float b) {
                crosstie$applyUnmultipliedColor(tessellator, cr, cg, cb, block, x, y, z, r, g, b);
        }

        @Redirect(method = { "func_147736_d",
                        "renderStandardBlockWithColorMultiplier" }, at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/Tessellator;func_78386_a(FFF)V", ordinal = 5), remap = false, require = 0)
        private void crosstie$fixGrassColorZPosOverlaySrg(Tessellator tessellator, float cr, float cg, float cb,
                        Block block, int x, int y, int z, float r, float g, float b) {
                crosstie$applyUnmultipliedColor(tessellator, cr, cg, cb, block, x, y, z, r, g, b);
        }

        @Redirect(method = { "func_147736_d",
                        "renderStandardBlockWithColorMultiplier" }, at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/Tessellator;func_78386_a(FFF)V", ordinal = 6), remap = false, require = 0)
        private void crosstie$fixGrassColorXNegBaseSrg(Tessellator tessellator, float cr, float cg, float cb,
                        Block block, int x, int y, int z, float r, float g, float b) {
                crosstie$applyUnmultipliedColor(tessellator, cr, cg, cb, block, x, y, z, r, g, b);
        }

        @Redirect(method = { "func_147736_d",
                        "renderStandardBlockWithColorMultiplier" }, at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/Tessellator;func_78386_a(FFF)V", ordinal = 7), remap = false, require = 0)
        private void crosstie$fixGrassColorXNegOverlaySrg(Tessellator tessellator, float cr, float cg, float cb,
                        Block block, int x, int y, int z, float r, float g, float b) {
                crosstie$applyUnmultipliedColor(tessellator, cr, cg, cb, block, x, y, z, r, g, b);
        }

        @Redirect(method = { "func_147736_d",
                        "renderStandardBlockWithColorMultiplier" }, at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/Tessellator;func_78386_a(FFF)V", ordinal = 8), remap = false, require = 0)
        private void crosstie$fixGrassColorXPosBaseSrg(Tessellator tessellator, float cr, float cg, float cb,
                        Block block, int x, int y, int z, float r, float g, float b) {
                crosstie$applyUnmultipliedColor(tessellator, cr, cg, cb, block, x, y, z, r, g, b);
        }

        @Redirect(method = { "func_147736_d",
                        "renderStandardBlockWithColorMultiplier" }, at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/Tessellator;func_78386_a(FFF)V", ordinal = 9), remap = false, require = 0)
        private void crosstie$fixGrassColorXPosOverlaySrg(Tessellator tessellator, float cr, float cg, float cb,
                        Block block, int x, int y, int z, float r, float g, float b) {
                crosstie$applyUnmultipliedColor(tessellator, cr, cg, cb, block, x, y, z, r, g, b);
        }

        // --- MCP (開発環境: setColorOpaque_F) ---

        @Redirect(method = { "func_147736_d",
                        "renderStandardBlockWithColorMultiplier" }, at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/Tessellator;setColorOpaque_F(FFF)V", ordinal = 0), remap = false, require = 0)
        private void crosstie$fixGrassColorYNegMcp(Tessellator tessellator, float cr, float cg, float cb, Block block,
                        int x, int y, int z, float r, float g, float b) {
                crosstie$applyUnmultipliedColor(tessellator, cr, cg, cb, block, x, y, z, r, g, b);
        }

        @Redirect(method = { "func_147736_d",
                        "renderStandardBlockWithColorMultiplier" }, at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/Tessellator;setColorOpaque_F(FFF)V", ordinal = 2), remap = false, require = 0)
        private void crosstie$fixGrassColorZNegBaseMcp(Tessellator tessellator, float cr, float cg, float cb,
                        Block block, int x, int y, int z, float r, float g, float b) {
                crosstie$applyUnmultipliedColor(tessellator, cr, cg, cb, block, x, y, z, r, g, b);
        }

        @Redirect(method = { "func_147736_d",
                        "renderStandardBlockWithColorMultiplier" }, at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/Tessellator;setColorOpaque_F(FFF)V", ordinal = 3), remap = false, require = 0)
        private void crosstie$fixGrassColorZNegOverlayMcp(Tessellator tessellator, float cr, float cg, float cb,
                        Block block, int x, int y, int z, float r, float g, float b) {
                crosstie$applyUnmultipliedColor(tessellator, cr, cg, cb, block, x, y, z, r, g, b);
        }

        @Redirect(method = { "func_147736_d",
                        "renderStandardBlockWithColorMultiplier" }, at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/Tessellator;setColorOpaque_F(FFF)V", ordinal = 4), remap = false, require = 0)
        private void crosstie$fixGrassColorZPosBaseMcp(Tessellator tessellator, float cr, float cg, float cb,
                        Block block, int x, int y, int z, float r, float g, float b) {
                crosstie$applyUnmultipliedColor(tessellator, cr, cg, cb, block, x, y, z, r, g, b);
        }

        @Redirect(method = { "func_147736_d",
                        "renderStandardBlockWithColorMultiplier" }, at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/Tessellator;setColorOpaque_F(FFF)V", ordinal = 5), remap = false, require = 0)
        private void crosstie$fixGrassColorZPosOverlayMcp(Tessellator tessellator, float cr, float cg, float cb,
                        Block block, int x, int y, int z, float r, float g, float b) {
                crosstie$applyUnmultipliedColor(tessellator, cr, cg, cb, block, x, y, z, r, g, b);
        }

        @Redirect(method = { "func_147736_d",
                        "renderStandardBlockWithColorMultiplier" }, at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/Tessellator;setColorOpaque_F(FFF)V", ordinal = 6), remap = false, require = 0)
        private void crosstie$fixGrassColorXNegBaseMcp(Tessellator tessellator, float cr, float cg, float cb,
                        Block block, int x, int y, int z, float r, float g, float b) {
                crosstie$applyUnmultipliedColor(tessellator, cr, cg, cb, block, x, y, z, r, g, b);
        }

        @Redirect(method = { "func_147736_d",
                        "renderStandardBlockWithColorMultiplier" }, at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/Tessellator;setColorOpaque_F(FFF)V", ordinal = 7), remap = false, require = 0)
        private void crosstie$fixGrassColorXNegOverlayMcp(Tessellator tessellator, float cr, float cg, float cb,
                        Block block, int x, int y, int z, float r, float g, float b) {
                crosstie$applyUnmultipliedColor(tessellator, cr, cg, cb, block, x, y, z, r, g, b);
        }

        @Redirect(method = { "func_147736_d",
                        "renderStandardBlockWithColorMultiplier" }, at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/Tessellator;setColorOpaque_F(FFF)V", ordinal = 8), remap = false, require = 0)
        private void crosstie$fixGrassColorXPosBaseMcp(Tessellator tessellator, float cr, float cg, float cb,
                        Block block, int x, int y, int z, float r, float g, float b) {
                crosstie$applyUnmultipliedColor(tessellator, cr, cg, cb, block, x, y, z, r, g, b);
        }

        @Redirect(method = { "func_147736_d",
                        "renderStandardBlockWithColorMultiplier" }, at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/Tessellator;setColorOpaque_F(FFF)V", ordinal = 9), remap = false, require = 0)
        private void crosstie$fixGrassColorXPosOverlayMcp(Tessellator tessellator, float cr, float cg, float cb,
                        Block block, int x, int y, int z, float r, float g, float b) {
                crosstie$applyUnmultipliedColor(tessellator, cr, cg, cb, block, x, y, z, r, g, b);
        }

        @ModifyVariable(method = { "func_147800_a",
                        "renderBlockAsItem" }, at = @At("STORE"), ordinal = 0, remap = false, require = 0)
        private boolean crosstie$fixGrassItemFlag(boolean isGrass, Block block, int meta, float brightness) {
                return isGrass || RecipePlusGrassCompat.isRecipePlusGrassBlock(block);
        }

        @Unique
        private void crosstie$renderGrassItemTopFace(RenderBlocks self, Block faceBlock, double x, double y, double z,
                        IIcon icon, Block itemBlock, int meta, float brightness) {
                if (RecipePlusGrassCompat.isRecipePlusGrassBlock(itemBlock) && itemBlock.getRenderType() != 0) {
                        int color = itemBlock.getRenderColor(meta);
                        float r = (float) (color >> 16 & 255) / 255.0F;
                        float g = (float) (color >> 8 & 255) / 255.0F;
                        float b = (float) (color & 255) / 255.0F;
                        Tessellator.instance.setColorOpaque_F(r * brightness, g * brightness, b * brightness);
                        self.renderFaceYPos(faceBlock, x, y, z, icon);
                } else {
                        self.renderFaceYPos(faceBlock, x, y, z, icon);
                }
        }

        @Redirect(method = { "func_147800_a",
                        "renderBlockAsItem" }, at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/RenderBlocks;func_147806_b(Lnet/minecraft/block/Block;DDDLnet/minecraft/util/IIcon;)V"), remap = false, require = 0)
        private void crosstie$tintGrassItemTopSrg(RenderBlocks self, Block faceBlock, double x, double y, double z,
                        IIcon icon, Block itemBlock, int meta, float brightness) {
                crosstie$renderGrassItemTopFace(self, faceBlock, x, y, z, icon, itemBlock, meta, brightness);
        }

        @Redirect(method = { "func_147800_a",
                        "renderBlockAsItem" }, at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/RenderBlocks;renderFaceYPos(Lnet/minecraft/block/Block;DDDLnet/minecraft/util/IIcon;)V"), remap = false, require = 0)
        private void crosstie$tintGrassItemTopMcp(RenderBlocks self, Block faceBlock, double x, double y, double z,
                        IIcon icon, Block itemBlock, int meta, float brightness) {
                crosstie$renderGrassItemTopFace(self, faceBlock, x, y, z, icon, itemBlock, meta, brightness);
        }
}
