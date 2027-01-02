package net.suzumiya.crosstie.mixins.mcte;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import jp.ngt.mcte.editor.EntityEditor;
import jp.ngt.mcte.editor.RenderEditor;
import net.minecraft.client.renderer.Tessellator;
import net.suzumiya.crosstie.client.McteEditorWorldLastRenderer;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * {@link RenderEditor} の OpenGL ステート不具合を修正する。
 *
 * <ul>
 *   <li>{@code renderEditor}: {@code glPushMatrix()}・{@code glEnable(GL_RESCALE_NORMAL)}・
 *       {@code glDisable(GL_TEXTURE_2D)} を呼んだ後に {@code !editor.isSelectEnd()} かつ
 *       {@code editor.getTarget(false) == null}（終点未確定のまま空中を向いた状態）で
 *       そのまま return してしまい、行列スタックのリークと {@code GL_TEXTURE_2D} 無効化が
 *       残留して RTM オブジェクトやプレイヤーの手が真っ白になる不具合を修正。</li>
 *   <li>{@code renderBox}: 半透明の選択範囲ボックス描画中に {@code glDepthMask(true)} で
 *       デプスバッファへ書き込んでしまい、後続で描画される選択範囲内の RTM オブジェクト
 *       （TileEntity / Entity）がデプステストで遮蔽されて消える不具合を修正。</li>
 * </ul>
 */
@SideOnly(Side.CLIENT)
@Mixin(value = RenderEditor.class, remap = false)
public class RenderEditorGlStateFixMixin {

    @Inject(method = "renderEditor", at = @At("HEAD"), cancellable = true, remap = false)
    private void crosstie$cancelBeforeGlStateWhenNoTarget(
            EntityEditor editor, double par2, double par4, double par6, float par8, float par9, CallbackInfo ci) {
        if (!McteEditorWorldLastRenderer.isRenderingInWorldLast()
                || editor == null
                || (!editor.isSelectEnd() && editor.getTarget(false) == null)) {
            ci.cancel();
        }
    }

    @Inject(method = "renderEditor", at = @At("TAIL"), remap = false)
    private void crosstie$disableRescaleNormalOnExit(
            EntityEditor editor, double par2, double par4, double par6, float par8, float par9, CallbackInfo ci) {
        GL11.glDisable(GL12.GL_RESCALE_NORMAL);
    }

    /**
     * 半透明の選択範囲ボックス描画中はデプステストを有効に保ったままデプス書き込みのみ無効化し、
     * 選択範囲内の RTM オブジェクトや水面と正しく重畳させる。
     */
    @Inject(method = "renderBox", at = @At("HEAD"), remap = false)
    private void crosstie$prepareDepthStateForSelectionBox(
            double minX, double minY, double minZ, double width, double height, double depth,
            int color, int alpha, CallbackInfo ci) {
        GL11.glEnable(GL11.GL_DEPTH_TEST);
        GL11.glDepthFunc(GL11.GL_LEQUAL);
        GL11.glDepthMask(false);
    }

    /**
     * {@code renderBox} 内の {@code glDepthMask(true)}（先頭・末尾の両方）を無効化する。
     */
    @Redirect(
            method = "renderBox",
            at = @At(value = "INVOKE", target = "Lorg/lwjgl/opengl/GL11;glDepthMask(Z)V"),
            remap = false)
    private void crosstie$disableDepthMaskForSelectionBox(boolean flag) {
        GL11.glDepthMask(false);
    }

    /**
     * {@code renderBox} 完了後、ガラス等の透過ブロックや壁の向こう側に遮蔽された部分（{@code GL_GREATER}）のみ
     * うっすらと透視描画することで、前後関係を保ったままガラス越しでも選択範囲を視認できるようにする。
     */
    @Inject(method = "renderBox", at = @At("TAIL"), remap = false)
    private void crosstie$drawOccludedBoxAndRestoreBlend(
            double minX, double minY, double minZ, double width, double height, double depth,
            int color, int alpha, CallbackInfo ci) {
        int occludedAlpha = Math.max(18, Math.min(72, alpha / 2));
        GL11.glDisable(GL11.GL_LIGHTING);
        GL11.glEnable(GL11.GL_BLEND);
        GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
        GL11.glEnable(GL11.GL_DEPTH_TEST);
        GL11.glDepthMask(false);
        GL11.glDepthFunc(GL11.GL_GREATER);

        crosstie$drawBoxQuads(minX, minY, minZ, width, height, depth, color, occludedAlpha);

        GL11.glDepthFunc(GL11.GL_LEQUAL);
        GL11.glEnable(GL11.GL_LIGHTING);
        GL11.glDisable(GL11.GL_BLEND);
    }

    /**
     * 選択範囲の枠線描画時もデプステストは有効・デプス書き込みのみ無効にする。
     */
    @Inject(method = "renderFrame", at = @At("HEAD"), remap = false)
    private void crosstie$prepareDepthStateForFrame(
            double minX, double minY, double minZ, double width, double height, double depth,
            int color, int alpha, CallbackInfo ci) {
        GL11.glDisable(GL11.GL_LIGHTING);
        GL11.glEnable(GL11.GL_DEPTH_TEST);
        GL11.glDepthFunc(GL11.GL_LEQUAL);
        GL11.glDepthMask(false);
        GL11.glEnable(GL11.GL_BLEND);
        GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
    }

    /**
     * 枠線のうちガラスや壁の向こう側に隠れた部分（{@code GL_GREATER}）を薄めの半透明ラインで描画する。
     */
    @Inject(method = "renderFrame", at = @At("TAIL"), remap = false)
    private void crosstie$drawOccludedFrame(
            double minX, double minY, double minZ, double width, double height, double depth,
            int color, int alpha, CallbackInfo ci) {
        int occludedAlpha = Math.max(64, Math.min(128, alpha / 2));
        GL11.glDepthFunc(GL11.GL_GREATER);
        crosstie$drawFrameLines(minX, minY, minZ, width, height, depth, color, occludedAlpha);
        GL11.glDepthFunc(GL11.GL_LEQUAL);
        GL11.glEnable(GL11.GL_LIGHTING);
    }

    /**
     * ペーストプレビュー描画時は前後関係が崩れないようデプステスト・デプス書き込みを有効にする。
     */
    @Inject(method = "renderBlocks", at = @At("HEAD"), remap = false)
    private void crosstie$enableDepthForPastePreview(
            EntityEditor editor, int x, int y, int z, CallbackInfo ci) {
        GL11.glEnable(GL11.GL_DEPTH_TEST);
        GL11.glDepthFunc(GL11.GL_LEQUAL);
        GL11.glDepthMask(true);
    }

    @Unique
    private static void crosstie$drawBoxQuads(
            double minX, double minY, double minZ, double width, double height, double depth,
            int color, int alpha) {
        double maxX = minX + width;
        double maxY = minY + height;
        double maxZ = minZ + depth;
        Tessellator t = Tessellator.instance;
        t.startDrawingQuads();
        t.setColorRGBA_I(color, alpha);
        t.addVertex(maxX, minY, minZ);
        t.addVertex(maxX, maxY, minZ);
        t.addVertex(maxX, maxY, maxZ);
        t.addVertex(maxX, minY, maxZ);

        t.addVertex(minX, minY, maxZ);
        t.addVertex(minX, maxY, maxZ);
        t.addVertex(minX, maxY, minZ);
        t.addVertex(minX, minY, minZ);

        t.addVertex(maxX, maxY, maxZ);
        t.addVertex(maxX, maxY, minZ);
        t.addVertex(minX, maxY, minZ);
        t.addVertex(minX, maxY, maxZ);

        t.addVertex(maxX, minY, minZ);
        t.addVertex(maxX, minY, maxZ);
        t.addVertex(minX, minY, maxZ);
        t.addVertex(minX, minY, minZ);

        t.addVertex(maxX, minY, maxZ);
        t.addVertex(maxX, maxY, maxZ);
        t.addVertex(minX, maxY, maxZ);
        t.addVertex(minX, minY, maxZ);

        t.addVertex(minX, minY, minZ);
        t.addVertex(minX, maxY, minZ);
        t.addVertex(maxX, maxY, minZ);
        t.addVertex(maxX, minY, minZ);
        t.draw();
    }

    @Unique
    private static void crosstie$drawFrameLines(
            double minX, double minY, double minZ, double width, double height, double depth,
            int color, int alpha) {
        double maxX = minX + width;
        double maxY = minY + height;
        double maxZ = minZ + depth;
        Tessellator t = Tessellator.instance;
        t.startDrawing(GL11.GL_LINES);
        t.setColorRGBA_I(color, alpha);

        t.addVertex(minX, minY, minZ); t.addVertex(maxX, minY, minZ);
        t.addVertex(minX, minY, maxZ); t.addVertex(maxX, minY, maxZ);
        t.addVertex(minX, minY, minZ); t.addVertex(minX, minY, maxZ);
        t.addVertex(maxX, minY, minZ); t.addVertex(maxX, minY, maxZ);

        t.addVertex(minX, minY, minZ); t.addVertex(minX, maxY, minZ);
        t.addVertex(maxX, minY, minZ); t.addVertex(maxX, maxY, minZ);
        t.addVertex(minX, minY, maxZ); t.addVertex(minX, maxY, maxZ);
        t.addVertex(maxX, minY, maxZ); t.addVertex(maxX, maxY, maxZ);

        t.addVertex(minX, maxY, minZ); t.addVertex(maxX, maxY, minZ);
        t.addVertex(minX, maxY, maxZ); t.addVertex(maxX, maxY, maxZ);
        t.addVertex(minX, maxY, minZ); t.addVertex(minX, maxY, maxZ);
        t.addVertex(maxX, maxY, minZ); t.addVertex(maxX, maxY, maxZ);
        t.draw();
    }
}
