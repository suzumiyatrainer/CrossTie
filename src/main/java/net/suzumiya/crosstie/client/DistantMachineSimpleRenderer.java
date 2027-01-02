package net.suzumiya.crosstie.client;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import jp.ngt.ngtlib.renderer.DisplayList;
import jp.ngt.ngtlib.renderer.GLHelper;
import jp.ngt.ngtlib.renderer.model.IModelNGT;
import jp.ngt.ngtlib.renderer.model.TextureSet;
import jp.ngt.ngtlib.util.NGTUtilClient;
import jp.ngt.rtm.block.tileentity.TileEntityMachineBase;
import jp.ngt.rtm.modelpack.cfg.MachineConfig;
import jp.ngt.rtm.modelpack.modelset.ModelSetMachineClient;
import jp.ngt.rtm.render.BasicPartsRenderer;
import net.minecraft.util.ResourceLocation;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * Phase 5.5: 16 チャンク（256m）より遠い RTM 機械類 ({@link TileEntityMachineBase}) の超軽量簡略レンダラー。
 *
 * <ul>
 *   <li>TileEntity 内部の変数・状態・Tick は一切変更せず完全維持する。</li>
 *   <li>pass 1（半透明・発光）は描画しない。</li>
 *   <li>pass 0 では JS スクリプト（{@code PartsRenderer}）・パーツ分割・アニメーション・スムージング・複数マテリアルを
 *       すべてバイパスし、{@link ModelSetMachineClient} ごとに 1 つだけ共有する静的 1-VBO DisplayList
 *       （{@code bindTexture} は外側）を 1 回 {@code glCallList} するだけで描画する。</li>
 * </ul>
 */
@SideOnly(Side.CLIENT)
public final class DistantMachineSimpleRenderer {

    private static final class SimpleEntry {
        DisplayList glList;
        DisplayList glListPass1;
        ResourceLocation texture;
        boolean empty;
        boolean scripted;
        boolean warmedUp;
        boolean scriptFailed;
        long lastBakeSlot = Long.MIN_VALUE;
    }

    /** 0.2秒 (200ms = 4 tick) 絶対時刻スロット: 外部JSモデルを間引きなしでその時点の状態へ定期照合 */
    private static final long SCRIPTED_TIME_SLOT_MS = 200L;
    private static final int MAX_SCRIPTED_INDIVIDUAL_ENTRIES = 256;
    private static final WeakHashMap<ModelSetMachineClient, SimpleEntry> CACHE = new WeakHashMap<>();
    /** カスタム JS モデルは個体ごと（向き・周辺ブロック・発車標表示など）に見た目が異なるため座標キー LRU で分離 */
    private static final LinkedHashMap<Long, DistantMachineSimpleRenderer.SimpleEntry> SCRIPTED_INDIVIDUAL_CACHE =
            new LinkedHashMap<Long, DistantMachineSimpleRenderer.SimpleEntry>(64, 0.75F, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<Long, DistantMachineSimpleRenderer.SimpleEntry> eldest) {
                    if (size() > MAX_SCRIPTED_INDIVIDUAL_ENTRIES) {
                        DistantMachineSimpleRenderer.SimpleEntry e = eldest.getValue();
                        if (e != null) {
                            if (e.glList != null) GLHelper.deleteGLList(e.glList);
                            if (e.glListPass1 != null) GLHelper.deleteGLList(e.glListPass1);
                        }
                        return true;
                    }
                    return false;
                }
            };

    private static long packTilePos(TileEntityMachineBase tile) {
        return (((long) tile.xCoord & 0x3FFFFFFL) << 38)
                | (((long) tile.zCoord & 0x3FFFFFFL) << 12)
                | ((long) tile.yCoord & 0xFFFL);
    }

    private DistantMachineSimpleRenderer() {
    }

    public static boolean renderSimplifiedPass0(
            TileEntityMachineBase tile,
            double x, double y, double z) {
        Object rawSet = tile.getModelSet();
        if (!(rawSet instanceof ModelSetMachineClient)) {
            return false;
        }
        ModelSetMachineClient modelSet = (ModelSetMachineClient) rawSet;
        if (modelSet.isDummy() || modelSet.modelObj == null || modelSet.modelObj.model == null) {
            return true; // ダミーは遠距離で描く必要なし
        }

        MachineConfig cfg = modelSet.getConfig();
        boolean isScripted = modelSet.modelObj.renderer != null
                && !(modelSet.modelObj.renderer instanceof BasicPartsRenderer);
        // 外部 JS を持つモデルは外側 DisplayList に焼き込まず、通常レンダラー（Parts 内部 DisplayList 直接描画）へ委譲
        if (isScripted) {
            return false;
        }

        SimpleEntry entry;
        if (isScripted) {
            Long posKey = Long.valueOf(packTilePos(tile));
            entry = SCRIPTED_INDIVIDUAL_CACHE.get(posKey);
            if (entry == null) {
                entry = new SimpleEntry();
                SCRIPTED_INDIVIDUAL_CACHE.put(posKey, entry);
            }
        } else {
            entry = CACHE.get(modelSet);
            if (entry == null) {
                entry = new SimpleEntry();
                CACHE.put(modelSet, entry);
            }
        }

        long currentSlot = System.currentTimeMillis() / SCRIPTED_TIME_SLOT_MS;
        boolean needsTimeRebake = isScripted && !entry.scriptFailed && entry.warmedUp
                && (entry.lastBakeSlot != currentSlot);

        boolean needsWarmupDraw = false;
        if (!entry.empty && (!GLHelper.isValid(entry.glList) || needsTimeRebake)) {
            if (GLHelper.isCompiling()) {
                return false;
            }
            IModelNGT model = modelSet.modelObj.model;
            // KaizPatchX 1.10.4 の AsyncCachedModel は UNLOADED 状態で getGroupObjects() が空を返しつつ
            // 非同期ロードをキューに積むため、empty=true をキャッシュせず通常レンダラーへフォールバックして待機する
            if (model.getGroupObjects() == null || model.getGroupObjects().isEmpty()) {
                return false;
            }

            if (isScripted && !entry.scriptFailed) {
                if (!entry.warmedUp) {
                    // 1フレーム目: Parts 内部の DisplayList をネスト無しでウォームアップしつつそのまま描画する
                    needsWarmupDraw = true;
                } else {
                    // 2フレーム目: JS スクリプト (PartsRenderer) の pass 0 出力を単一 DisplayList へ焼き込む
                    DisplayList dl = GLHelper.generateGLList(entry.glList);
                    entry.glList = dl;
                    boolean compiledOk = false;
                    GLHelper.startCompile(dl);
                    try {
                        modelSet.modelObj.render(tile, cfg, 0, 0.0F);
                        compiledOk = true;
                    } catch (Throwable t) {
                        entry.scriptFailed = true;
                    } finally {
                        GLHelper.endCompile();
                    }
                    if (compiledOk) {
                        entry.scripted = true;
                        entry.texture = null;
                        entry.empty = false;
                        entry.lastBakeSlot = currentSlot;
                        if (modelSet.modelObj.alphaBlend || modelSet.modelObj.light) {
                            DisplayList dl1 = GLHelper.generateGLList(entry.glListPass1);
                            boolean compiledPass1 = false;
                            GLHelper.startCompile(dl1);
                            try {
                                modelSet.modelObj.render(tile, cfg, 1, 0.0F);
                                compiledPass1 = true;
                            } catch (Throwable ignored) {
                            } finally {
                                GLHelper.endCompile();
                            }
                            if (compiledPass1) {
                                entry.glListPass1 = dl1;
                            } else {
                                GLHelper.deleteGLList(dl1);
                                entry.glListPass1 = null;
                            }
                        }
                    } else {
                        GLHelper.deleteGLList(dl);
                        entry.glList = null;
                    }
                }
            }

            if (!needsWarmupDraw && (!isScripted || entry.scriptFailed) && !GLHelper.isValid(entry.glList)) {
                ResourceLocation tex = null;
                TextureSet[] textures = modelSet.modelObj.textures;
                if (textures != null && textures.length > 0 && textures[0] != null && textures[0].material != null) {
                    tex = textures[0].material.texture;
                }
                entry.texture = tex;
                entry.scripted = false;

                DisplayList dl = GLHelper.generateGLList(entry.glList);
                entry.glList = dl;
                GLHelper.startCompile(dl);
                try {
                    // スムージング OFF・JS バイパスでモデル全体を単一 DisplayList へ静的に焼き込む
                    model.renderAll(false);
                } finally {
                    GLHelper.endCompile();
                }
                entry.empty = false;
            }
        }

        if (!needsWarmupDraw && (entry.empty || !GLHelper.isValid(entry.glList))) {
            return true;
        }

        GL11.glPushMatrix();
        GL11.glEnable(GL12.GL_RESCALE_NORMAL);
        GL11.glTranslatef((float) x + 0.5F, (float) y + 0.5F, (float) z + 0.5F);
        if (cfg.rotateByMetadata) {
            switch (tile.getBlockMetadata()) {
                case 0:
                    GL11.glRotatef(180.0F, 0.0F, 0.0F, 1.0F);
                    break;
                case 1:
                    break;
                case 2:
                    GL11.glRotatef(-90.0F, 1.0F, 0.0F, 0.0F);
                    break;
                case 3:
                    GL11.glRotatef(90.0F, 1.0F, 0.0F, 0.0F);
                    break;
                case 4:
                    GL11.glRotatef(90.0F, 0.0F, 0.0F, 1.0F);
                    break;
                case 5:
                    GL11.glRotatef(-90.0F, 0.0F, 0.0F, 1.0F);
                    break;
            }
        }
        GL11.glTranslatef(0.0F, -0.5F, 0.0F);
        GL11.glTranslatef(tile.getOffsetX(), tile.getOffsetY(), tile.getOffsetZ());

        float scale = tile.getScale();
        if (scale != 1.0F) {
            GL11.glScalef(scale, scale, scale);
        }

        float roll = tile.getRotationRoll();
        if (roll != 0.0F) {
            GL11.glRotatef(roll, 0.0F, 0.0F, 1.0F);
        }
        float pitch = tile.getRotationPitch();
        if (pitch != 0.0F) {
            GL11.glRotatef(pitch, 1.0F, 0.0F, 0.0F);
        }
        float yaw = tile.getRotationYaw();
        if (cfg.rotateByMetadata && tile.getBlockMetadata() == 0) {
            yaw = -yaw;
        }
        if (yaw != 0.0F) {
            GL11.glRotatef(yaw, 0.0F, 1.0F, 0.0F);
        }

        if (!cfg.doCulling) {
            GL11.glDisable(GL11.GL_CULL_FACE);
        }

        // P3-2: 透過・半透明モデルのみ alpha test & blend を切り替え、不要なバッチ分断と glAlphaFunc 漏出を防ぐ
        boolean needsAlphaBlend = modelSet.modelObj.alphaBlend;
        boolean changedAlphaFunc = false;
        boolean wasBlend = false;
        if (needsAlphaBlend) {
            GL11.glEnable(GL11.GL_ALPHA_TEST);
            GL11.glAlphaFunc(GL11.GL_GREATER, 0.05F);
            changedAlphaFunc = true;
            wasBlend = net.suzumiya.crosstie.client.CrossTieBlendStateHelper.isAngelicaBlendAlreadyEnabled();
            if (!wasBlend) {
                GL11.glEnable(GL11.GL_BLEND);
                GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
            }
        }

        if (needsWarmupDraw) {
            try {
                modelSet.modelObj.render(tile, cfg, 0, 0.0F);
                if (modelSet.modelObj.alphaBlend || modelSet.modelObj.light) {
                    modelSet.modelObj.render(tile, cfg, 1, 0.0F);
                }
                entry.warmedUp = true;
            } catch (Throwable t) {
                entry.scriptFailed = true;
            }
        } else {
            // bindTexture は DisplayList 外側（OptiFine シェーダー MultiTexID 安全）
            if (!entry.scripted && entry.texture != null) {
                NGTUtilClient.bindTexture(entry.texture);
            }
            GLHelper.callList(entry.glList);
        }

        if (needsAlphaBlend && !wasBlend) {
            GL11.glDisable(GL11.GL_BLEND);
        }
        if (changedAlphaFunc) {
            GL11.glAlphaFunc(GL11.GL_GREATER, 0.1F);
        }

        if (!cfg.doCulling) {
            GL11.glEnable(GL11.GL_CULL_FACE);
        }
        GL11.glDisable(GL12.GL_RESCALE_NORMAL);
        GL11.glPopMatrix();
        return true;
    }

    /**
     * 遠距離簡略描画の pass 1（半透明ガラス・発光）。
     * pass 1 用 DisplayList が焼き込み済みの場合のみ 1 callList で超軽量描画する。
     */
    public static boolean renderSimplifiedPass1(
            TileEntityMachineBase tile,
            double x, double y, double z) {
        Object rawSet = tile.getModelSet();
        if (!(rawSet instanceof ModelSetMachineClient)) {
            return false;
        }
        ModelSetMachineClient modelSet = (ModelSetMachineClient) rawSet;
        if (modelSet.isDummy() || modelSet.modelObj == null) {
            return true;
        }
        boolean isScripted = modelSet.modelObj.renderer != null
                && !(modelSet.modelObj.renderer instanceof BasicPartsRenderer);
        if (isScripted) {
            return false;
        }
        SimpleEntry entry = isScripted
                ? SCRIPTED_INDIVIDUAL_CACHE.get(Long.valueOf(packTilePos(tile)))
                : CACHE.get(modelSet);
        if (entry == null || !GLHelper.isValid(entry.glListPass1)) {
            return true; // 半透明パーツを持たないモデルはスキップ
        }

        MachineConfig cfg = modelSet.getConfig();
        GL11.glPushMatrix();
        GL11.glEnable(GL12.GL_RESCALE_NORMAL);
        GL11.glTranslatef((float) x + 0.5F, (float) y + 0.5F, (float) z + 0.5F);
        if (cfg.rotateByMetadata) {
            switch (tile.getBlockMetadata()) {
                case 0:
                    GL11.glRotatef(180.0F, 0.0F, 0.0F, 1.0F);
                    break;
                case 2:
                    GL11.glRotatef(-90.0F, 1.0F, 0.0F, 0.0F);
                    break;
                case 3:
                    GL11.glRotatef(90.0F, 1.0F, 0.0F, 0.0F);
                    break;
                case 4:
                    GL11.glRotatef(90.0F, 0.0F, 0.0F, 1.0F);
                    break;
                case 5:
                    GL11.glRotatef(-90.0F, 0.0F, 0.0F, 1.0F);
                    break;
                default:
                    break;
            }
        }
        GL11.glTranslatef(0.0F, -0.5F, 0.0F);
        GL11.glTranslatef(tile.getOffsetX(), tile.getOffsetY(), tile.getOffsetZ());
        float scale = tile.getScale();
        if (scale != 1.0F) {
            GL11.glScalef(scale, scale, scale);
        }
        float roll = tile.getRotationRoll();
        if (roll != 0.0F) {
            GL11.glRotatef(roll, 0.0F, 0.0F, 1.0F);
        }
        float pitch = tile.getRotationPitch();
        if (pitch != 0.0F) {
            GL11.glRotatef(pitch, 1.0F, 0.0F, 0.0F);
        }
        float yaw = tile.getRotationYaw();
        if (cfg.rotateByMetadata && tile.getBlockMetadata() == 0) {
            yaw = -yaw;
        }
        if (yaw != 0.0F) {
            GL11.glRotatef(yaw, 0.0F, 1.0F, 0.0F);
        }
        if (!cfg.doCulling) {
            GL11.glDisable(GL11.GL_CULL_FACE);
        }

        boolean enabledBlend = CrossTieBlendStateHelper.enterPass1Blend();
        GL11.glDepthMask(false);
        GLHelper.callList(entry.glListPass1);
        GL11.glDepthMask(true);
        CrossTieBlendStateHelper.exitPass1Blend(enabledBlend);

        if (!cfg.doCulling) {
            GL11.glEnable(GL11.GL_CULL_FACE);
        }
        GL11.glDisable(GL12.GL_RESCALE_NORMAL);
        GL11.glPopMatrix();
        return true;
    }
}
