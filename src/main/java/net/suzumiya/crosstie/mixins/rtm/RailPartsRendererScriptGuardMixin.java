package net.suzumiya.crosstie.mixins.rtm;

import jp.ngt.ngtlib.io.ScriptUtil;
import jp.ngt.ngtlib.renderer.DisplayList;
import jp.ngt.ngtlib.renderer.GLHelper;
import jp.ngt.ngtlib.util.NGTUtilClient;
import jp.ngt.rtm.modelpack.modelset.ModelSetRailClient;
import jp.ngt.rtm.rail.TileEntityLargeRailCore;
import jp.ngt.rtm.rail.TileEntityLargeRailSwitchCore;
import jp.ngt.rtm.rail.util.Point;
import jp.ngt.rtm.rail.util.RailDir;
import jp.ngt.rtm.rail.util.RailProperty;
import jp.ngt.rtm.rail.util.SwitchType;
import jp.ngt.rtm.render.PartsRenderer;
import jp.ngt.rtm.render.RailPartsRenderer;
import jp.ngt.rtm.render.TileEntityPartsRenderer;
import net.minecraft.util.ResourceLocation;
import net.suzumiya.crosstie.CrossTieConfig;
import net.suzumiya.crosstie.accessors.rtm.ISwitchDynamicDisplayListHolder;
import net.suzumiya.crosstie.client.CrossTieRailCompileTextureHook;
import net.suzumiya.crosstie.client.CrossTieRailLodContext;
import net.suzumiya.crosstie.utils.CrossTieDiagnostics;
import org.lwjgl.opengl.GL11;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import javax.script.ScriptEngine;

/**
 * 2-3, 2-6, Phase 5-4: {@link RailPartsRenderer} の安全な最適化。
 *
 * <ul>
 *   <li>スクリプト無し（{@code script == null}）または {@code renderRailDynamic} が空 {@code {}} / {@code { return; }} のみの
 *       スクリプト（{@code RenderAR_01/02.js} 含む）は {@code usedStaticGeometry} の有無を問わず即スキップ。</li>
 *   <li>{@code compileStaticRailParts} で {@code renderStaticPartsGeometry} が呼ばれなかったカスタムスクリプト
 *       （{@code RenderAR_01/02.js}, {@code hi03} 等）の {@code staticRenderKey} が
 *       {@code BRIGHTNESS_PENDING_RENDER_KEY} のまま残って毎フレーム再コンパイルループになる不具合を修正。</li>
 *   <li>標準系スクリプト（{@code renderStaticPartsGeometry} 使用＋{@code if (renderer.isSwitchRail(...)) { ... }} 単体）では、
 *       通常レールはスキップ、静止分岐レールは {@code bindTexture} を外出しした DisplayList キャッシュで再生。</li>
 * </ul>
 */
@Mixin(value = RailPartsRenderer.class, remap = false)
public abstract class RailPartsRendererScriptGuardMixin extends TileEntityPartsRenderer<ModelSetRailClient> {

    @Unique
    private static final int CROSSTIE$BRIGHTNESS_PENDING_KEY = Integer.MIN_VALUE;

    @Shadow
    protected int currentRailIndex;

    @Unique
    private boolean crosstie$usedStaticGeometry = false;

    /** 0 = 未判定, 1 = 標準（isSwitchRail のみ）, 2 = カスタム（常に実行）, 3 = 完全空/return のみ（常時スキップ） */
    @Unique
    private byte crosstie$dynamicScriptMode = 0;

    @Unique
    private boolean crosstie$compilingSwitchDynamic = false;

    @Unique
    private ResourceLocation crosstie$switchDynamicTexture = null;

    @Unique
    private boolean crosstie$switchDynamicMultiTexture = false;

    @Unique
    private boolean crosstie$compilingLodDynamic = false;

    @Unique
    private ResourceLocation crosstie$lodDynamicTexture = null;

    @Unique
    private boolean crosstie$lodDynamicMultiTexture = false;

    @Unique
    private boolean crosstie$lodScriptAutoExcluded = false;

    @Unique
    private String[] crosstie$lastBlacklistRef = null;

    @Unique
    private boolean crosstie$cachedBlacklisted = false;

    @Unique
    private static final int CROSSTIE$LOD_WARMUP_FRAMES = 2;

    @Inject(method = "renderStaticPartsGeometry", at = @At("HEAD"), require = 0, remap = false)
    private void crosstie$markStaticGeometryUsed(TileEntityLargeRailCore tileEntity, CallbackInfoReturnable<Boolean> cir) {
        if (!this.crosstie$usedStaticGeometry) {
            this.crosstie$usedStaticGeometry = true;
            // 未確定時に暫定で mode=2 にキャッシュされていた場合、再評価を許可する
            if (this.crosstie$dynamicScriptMode == 2) {
                this.crosstie$dynamicScriptMode = 0;
            }
        }
    }

    /**
     * 案C: {@code compileStaticRailParts} 発生時にモデル名・理由別の診断カウンタを記録する。
     */
    @Inject(method = "compileStaticRailParts", at = @At("HEAD"), require = 0, remap = false)
    private void crosstie$recordStaticCompileDiagnostics(
            TileEntityLargeRailCore tileEntity, double x, double y, double z, float par8, CallbackInfo ci) {
        if (!CrossTieDiagnostics.isRailCompileDiagEnabled() || tileEntity == null) {
            return;
        }
        int reason;
        if (tileEntity.getStaticRenderKey(this.currentRailIndex) == CROSSTIE$BRIGHTNESS_PENDING_KEY) {
            reason = CrossTieDiagnostics.RAIL_COMPILE_REASON_BRIGHTNESS_PENDING;
        } else if (!tileEntity.shouldRerenderRail) {
            reason = CrossTieDiagnostics.RAIL_COMPILE_REASON_NO_LIST;
        } else if (tileEntity instanceof ISwitchDynamicDisplayListHolder) {
            reason = ((ISwitchDynamicDisplayListHolder) tileEntity).crosstie$getLastRerenderReason();
        } else {
            reason = CrossTieDiagnostics.RAIL_COMPILE_REASON_OTHER;
        }
        String modelName = crosstie$getModelNameSafe();
        CrossTieDiagnostics.recordRailStaticCompile(modelName, reason);
    }

    @Unique
    private String crosstie$getModelNameSafe() {
        try {
            ModelSetRailClient ms = this.modelSet;
            if (ms != null && ms.getConfig() != null) {
                return ms.getConfig().getName();
            }
        } catch (Throwable ignored) {
        }
        return "(unknown)";
    }

    @Unique
    private boolean crosstie$isBlacklistedForLod() {
        if (this.crosstie$lodScriptAutoExcluded || this.crosstie$lodDynamicMultiTexture) {
            return true;
        }
        String[] blacklist = CrossTieConfig.railLodScriptBlacklist;
        if (blacklist == null || blacklist.length == 0) {
            return false;
        }
        if (this.crosstie$lastBlacklistRef == blacklist) {
            return this.crosstie$cachedBlacklisted;
        }
        String modelName = crosstie$getModelNameSafe();
        boolean matched = false;
        for (int i = 0; i < blacklist.length; i++) {
            String pattern = blacklist[i];
            if (pattern != null && !pattern.isEmpty() && modelName.contains(pattern)) {
                matched = true;
                break;
            }
        }
        this.crosstie$lastBlacklistRef = blacklist;
        this.crosstie$cachedBlacklisted = matched;
        return matched;
    }

    /**
     * Phase 5-4: {@code compileStaticRailParts} 完了時に {@code renderStaticPartsGeometry} が呼ばれなかった場合
     * （{@code RenderAR_01/02.js}, {@code hi03} 等）、{@code staticRenderKey} が初期値
     * {@code BRIGHTNESS_PENDING_RENDER_KEY} のまま残って毎フレーム再コンパイルし続ける暴走を防止する。
     */
    @Inject(method = "compileStaticRailParts", at = @At("RETURN"), require = 0, remap = false)
    private void crosstie$clearPendingKeyAfterCustomStaticCompile(
            TileEntityLargeRailCore tileEntity, double x, double y, double z, float par8, CallbackInfo ci) {
        if (tileEntity != null
                && tileEntity.getStaticRenderKey(this.currentRailIndex) == CROSSTIE$BRIGHTNESS_PENDING_KEY
                && !tileEntity.shouldRerenderRail) {
            tileEntity.setStaticRenderKey(this.currentRailIndex, 0);
        }
    }

    @Unique
    private byte crosstie$resolveDynamicScriptMode(ScriptEngine script) {
        if (this.crosstie$dynamicScriptMode != 0) {
            return this.crosstie$dynamicScriptMode;
        }
        try {
            Object srcObj = script.eval("typeof renderRailDynamic === 'function' ? String(renderRailDynamic) : ''");
            String src = srcObj != null ? srcObj.toString() : "";
            // 本体完全空または return; のみなら usedStaticGeometry の有無に関わらず常時スキップ安全
            if (crosstie$isAlwaysEmptyBody(src)) {
                this.crosstie$dynamicScriptMode = 3;
                return 3;
            }
            // 時間依存・フレーム依存が疑われるカスタムスクリプトは案Aの自動キャッシュ対象から除外
            if (crosstie$hasTimeDependentCalls(src)) {
                this.crosstie$lodScriptAutoExcluded = true;
            }
            // renderRailStatic で標準ジオメトリを描画していないレンダラ（hi03 等）はスキップ・ラップしない
            if (!this.crosstie$usedStaticGeometry) {
                this.crosstie$dynamicScriptMode = 2;
                return 2;
            }
            if (crosstie$isSwitchOnlyBody(src)) {
                this.crosstie$dynamicScriptMode = 1;
            } else {
                this.crosstie$dynamicScriptMode = 2;
            }
        } catch (Throwable t) {
            this.crosstie$dynamicScriptMode = 2;
        }
        return this.crosstie$dynamicScriptMode;
    }

    @Unique
    private static String crosstie$extractBody(String fnSource) {
        if (fnSource == null || fnSource.isEmpty()) {
            return null;
        }
        String noBlockComments = fnSource.replaceAll("/\\*[\\s\\S]*?\\*/", "");
        String noComments = noBlockComments.replaceAll("//[^\\r\\n]*", "");
        int openBrace = noComments.indexOf('{');
        int closeBrace = noComments.lastIndexOf('}');
        if (openBrace < 0 || closeBrace <= openBrace) {
            return null;
        }
        return noComments.substring(openBrace + 1, closeBrace).trim();
    }

    @Unique
    private static boolean crosstie$isAlwaysEmptyBody(String fnSource) {
        String body = crosstie$extractBody(fnSource);
        if (body == null) {
            return false;
        }
        if (body.isEmpty()) {
            return true;
        }
        String compact = body.replaceAll("\\s+", "");
        return "return;".equals(compact) || "return".equals(compact);
    }

    /**
     * JS 関数ソースの本体が単一の {@code if (renderer.isSwitchRail(...)) { ... }}（{@code else} 無し）のみで構成されているか判定する。
     */
    @Unique
    private static boolean crosstie$isSwitchOnlyBody(String fnSource) {
        String body = crosstie$extractBody(fnSource);
        if (body == null || body.isEmpty()) {
            return false;
        }
        if (body.contains("else")) {
            return false;
        }
        String compact = body.replaceAll("\\s+", "");
        if (!compact.startsWith("if(renderer.isSwitchRail(")) {
            return false;
        }
        int condEnd = crosstie$findMatching(compact, 2, '(', ')');
        if (condEnd < 0 || condEnd + 1 >= compact.length() || compact.charAt(condEnd + 1) != '{') {
            return false;
        }
        int blockEnd = crosstie$findMatching(compact, condEnd + 1, '{', '}');
        return blockEnd == compact.length() - 1;
    }

    @Unique
    private static int crosstie$findMatching(String s, int startIdx, char open, char close) {
        int depth = 0;
        for (int i = startIdx; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == open) {
                depth++;
            } else if (c == close) {
                depth--;
                if (depth == 0) {
                    return i;
                }
            }
        }
        return -1;
    }

    @Unique
    private static boolean crosstie$hasTimeDependentCalls(String fnSource) {
        if (fnSource == null || fnSource.isEmpty()) {
            return false;
        }
        return fnSource.contains("getTotalWorldTime")
                || fnSource.contains("currentTimeMillis")
                || fnSource.contains("nanoTime")
                || fnSource.contains("getWorldTime");
    }

    @Unique
    private static int crosstie$computeSubRailsSignature(TileEntityLargeRailCore tileEntity) {
        java.util.List<RailProperty> subs = tileEntity.subRails;
        if (subs == null || subs.isEmpty()) {
            return 0;
        }
        int h = subs.size();
        for (int i = 0; i < subs.size(); i++) {
            RailProperty p = subs.get(i);
            if (p != null && p.railModel != null) {
                h = 31 * h + p.railModel.hashCode();
            }
        }
        return h;
    }

    @Inject(method = "renderRailDynamic", at = @At("HEAD"), cancellable = true, remap = false)
    private void crosstie$guardAndCacheRenderRailDynamic(TileEntityLargeRailCore tileEntity, double x, double y, double z,
            float par8, CallbackInfo ci) {
        if (this.crosstie$compilingSwitchDynamic || this.crosstie$compilingLodDynamic) {
            return;
        }

        ScriptEngine script = (ScriptEngine) ((PartsRenderer<?, ?>) (Object) this).getScript();
        if (script == null) {
            ci.cancel();
            return;
        }

        byte mode = this.crosstie$resolveDynamicScriptMode(script);
        if (mode == 3) {
            // 完全空または return; のみ → 通常・分岐問わず常時スキップ
            ci.cancel();
            return;
        }
        if (mode == 2) {
            // 案A: 遠距離帯（既定10チャンク〜）限定でカスタムスクリプトの動的出力を DisplayList へリプレイキャッシュ
            if (!CrossTieConfig.railLodEnabled
                    || !CrossTieRailLodContext.isFarLodActive()
                    || GLHelper.isCompiling()
                    || this.crosstie$isBlacklistedForLod()
                    || !(tileEntity instanceof ISwitchDynamicDisplayListHolder)) {
                if (tileEntity instanceof ISwitchDynamicDisplayListHolder) {
                    ((ISwitchDynamicDisplayListHolder) tileEntity).crosstie$incrementDynamicWarmupFrames();
                }
                return;
            }
            this.crosstie$handleFarLodCustomDynamic(script, tileEntity, x, y, z, par8, ci);
            return;
        }
        if (mode != 1) {
            return;
        }

        // 1. 通常レール: 標準系スクリプトは完全 no-op のため JS 呼び出しをスキップ
        if (!(tileEntity instanceof TileEntityLargeRailSwitchCore)) {
            ci.cancel();
            return;
        }

        // 2. 分岐レール: 全 Point が静止中のとき DisplayList でキャッシュ描画
        if (this.currentRailIndex != 0 || GLHelper.isCompiling() || this.crosstie$switchDynamicMultiTexture) {
            return;
        }
        TileEntityLargeRailSwitchCore switchCore = (TileEntityLargeRailSwitchCore) tileEntity;
        SwitchType st = switchCore.getSwitch();
        if (st == null || st.getPoints() == null) {
            return;
        }

        Point[] points = st.getPoints();
        int pointStateMask = 0;
        for (int i = 0; i < points.length; i++) {
            Point p = points[i];
            if (p == null || p.branchDir == RailDir.NONE) {
                continue;
            }
            float mov = p.getMovement();
            if (mov > 0.0F && mov < 1.0F) {
                return;
            }
            if (mov >= 1.0F) {
                pointStateMask |= (1 << i);
            }
        }

        if (!(tileEntity instanceof ISwitchDynamicDisplayListHolder)) {
            return;
        }
        ISwitchDynamicDisplayListHolder holder = (ISwitchDynamicDisplayListHolder) tileEntity;
        int skySub = (tileEntity.getWorldObj() != null) ? tileEntity.getWorldObj().skylightSubtracted : 0;
        // shouldRerenderRail 自体は未ロードチャンクで true が残り毎フレーム再コンパイルを招くため、
        // pointStateMask + staticRenderKey + skylightSubtracted で安定判定する
        int stateKey = (31 * pointStateMask + tileEntity.getStaticRenderKey(0)) * 31 + skySub;
        DisplayList dl = holder.crosstie$getSwitchDynamicGLList();

        boolean needsCompile = !GLHelper.isValid(dl)
                || holder.crosstie$getSwitchDynamicStateKey() != stateKey;

        if (needsCompile) {
            dl = GLHelper.generateGLList(dl);
            holder.crosstie$setSwitchDynamicGLList(dl);
            this.crosstie$compilingSwitchDynamic = true;
            CrossTieRailCompileTextureHook.beginCapture();
            GLHelper.startCompile(dl);
            try {
                ScriptUtil.doScriptFunction(script, "renderRailDynamic", tileEntity, 0.0D, 0.0D, 0.0D, par8, 0);
            } finally {
                GLHelper.endCompile();
                ResourceLocation captured = CrossTieRailCompileTextureHook.endCaptureGetTexture();
                if (CrossTieRailCompileTextureHook.hadMultipleTextures()) {
                    this.crosstie$switchDynamicMultiTexture = true;
                    GLHelper.deleteGLList(dl);
                    holder.crosstie$setSwitchDynamicGLList(null);
                    this.crosstie$compilingSwitchDynamic = false;
                    return;
                }
                if (captured != null) {
                    this.crosstie$switchDynamicTexture = captured;
                }
                this.crosstie$compilingSwitchDynamic = false;
            }
            holder.crosstie$setSwitchDynamicStateKey(stateKey);
        }

        if (GLHelper.isValid(dl)) {
            if (this.crosstie$switchDynamicTexture != null) {
                NGTUtilClient.bindTexture(this.crosstie$switchDynamicTexture);
            }
            GL11.glPushMatrix();
            GL11.glTranslatef((float) x, (float) y, (float) z);
            GLHelper.callList(dl);
            GL11.glPopMatrix();
            ci.cancel();
        }
    }

    /**
     * 案A: 遠距離帯（既定10チャンク〜）のカスタムスクリプト（hi03 等）の {@code renderRailDynamic} 出力を
     * DisplayList へキャプチャし、状態キーが変わるまでリプレイする。
     *
     * <p>キャプチャ中にスクリプトが入れ子で {@code GLHelper.startCompile()} を呼んだ場合は
     * {@link CrossTieRailLodContext#NESTED_COMPILE_ABORT} で即中止し、当フレームをライブ実行へフォールバックする。</p>
     */
    @Unique
    @SuppressWarnings("unchecked")
    private void crosstie$handleFarLodCustomDynamic(ScriptEngine script, TileEntityLargeRailCore tileEntity,
            double x, double y, double z, float par8, CallbackInfo ci) {
        ISwitchDynamicDisplayListHolder holder = (ISwitchDynamicDisplayListHolder) tileEntity;

        // 1. 分岐レールの場合は全 Point 静止中のみキャッシュ（動作中はライブ実行）
        int pointStateMask = 0;
        if (tileEntity instanceof TileEntityLargeRailSwitchCore) {
            SwitchType st = ((TileEntityLargeRailSwitchCore) tileEntity).getSwitch();
            if (st == null || st.getPoints() == null) {
                return;
            }
            Point[] points = st.getPoints();
            for (int i = 0; i < points.length; i++) {
                Point p = points[i];
                if (p == null || p.branchDir == RailDir.NONE) {
                    continue;
                }
                float mov = p.getMovement();
                if (mov > 0.0F && mov < 1.0F) {
                    return;
                }
                if (mov >= 1.0F) {
                    pointStateMask |= (1 << i);
                }
            }
        }

        // 2. 静穏判定（初回ウォームアップ: スクリプト内部の初回 compileStaticRender をライブで完了させる）
        if (holder.crosstie$getDynamicWarmupFrames() < CROSSTIE$LOD_WARMUP_FRAMES) {
            holder.crosstie$incrementDynamicWarmupFrames();
            return;
        }

        int railIdx = this.currentRailIndex;
        int skySub = (tileEntity.getWorldObj() != null) ? tileEntity.getWorldObj().skylightSubtracted : 0;
        int rebuildGen = holder.crosstie$getRebuildGeneration();
        int customColor = ((PartsRenderer<TileEntityLargeRailCore, ?>) (Object) this).getColor(tileEntity);
        int subSig = crosstie$computeSubRailsSignature(tileEntity);

        int stateKey = 17;
        stateKey = 31 * stateKey + pointStateMask;
        stateKey = 31 * stateKey + skySub;
        stateKey = 31 * stateKey + rebuildGen;
        stateKey = 31 * stateKey + customColor;
        stateKey = 31 * stateKey + subSig;
        stateKey = 31 * stateKey + railIdx;

        DisplayList dl = holder.crosstie$getLodDynamicGLList(railIdx);
        boolean needsCompile = !GLHelper.isValid(dl)
                || holder.crosstie$getLodDynamicStateKey(railIdx) != stateKey;

        if (needsCompile) {
            dl = GLHelper.generateGLList(dl);
            holder.crosstie$setLodDynamicGLList(railIdx, dl);
            this.crosstie$compilingLodDynamic = true;
            boolean nestedAborted = false;
            CrossTieRailCompileTextureHook.beginCapture();
            GLHelper.startCompile(dl);
            CrossTieRailLodContext.setDynamicCaptureActive(true);
            try {
                ScriptUtil.doScriptFunction(script, "renderRailDynamic", tileEntity, 0.0D, 0.0D, 0.0D, par8, 0);
            } catch (CrossTieRailLodContext.NestedCompileAbortException abort) {
                nestedAborted = true;
            } finally {
                CrossTieRailLodContext.setDynamicCaptureActive(false);
                GLHelper.endCompile();
                ResourceLocation captured = CrossTieRailCompileTextureHook.endCaptureGetTexture();
                if (nestedAborted) {
                    GLHelper.deleteGLList(dl);
                    holder.crosstie$setLodDynamicGLList(railIdx, null);
                    holder.crosstie$setLodDynamicStateKey(railIdx, Integer.MIN_VALUE);
                    this.crosstie$compilingLodDynamic = false;
                    return;
                }
                if (CrossTieRailCompileTextureHook.hadMultipleTextures()) {
                    this.crosstie$lodDynamicMultiTexture = true;
                    GLHelper.deleteGLList(dl);
                    holder.crosstie$setLodDynamicGLList(railIdx, null);
                    holder.crosstie$setLodDynamicStateKey(railIdx, Integer.MIN_VALUE);
                    this.crosstie$compilingLodDynamic = false;
                    return;
                }
                if (captured != null) {
                    this.crosstie$lodDynamicTexture = captured;
                }
                this.crosstie$compilingLodDynamic = false;
            }
            holder.crosstie$setLodDynamicStateKey(railIdx, stateKey);
            if (CrossTieDiagnostics.isRailCompileDiagEnabled()) {
                CrossTieDiagnostics.railLodReplayCompiles.incrementAndGet();
            }
        }

        if (GLHelper.isValid(dl)) {
            if (this.crosstie$lodDynamicTexture != null) {
                NGTUtilClient.bindTexture(this.crosstie$lodDynamicTexture);
            }
            GL11.glPushMatrix();
            GL11.glTranslatef((float) x, (float) y, (float) z);
            GLHelper.callList(dl);
            GL11.glPopMatrix();
            if (CrossTieDiagnostics.isRailCompileDiagEnabled()) {
                CrossTieDiagnostics.railLodReplayHits.incrementAndGet();
            }
            ci.cancel();
        }
    }
}
