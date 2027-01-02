package net.suzumiya.crosstie.mixins.rtm;

import jp.ngt.rtm.block.tileentity.TileEntityCrossingGate;
import jp.ngt.rtm.block.tileentity.TileEntityMachineBase;
import jp.ngt.rtm.electric.TileEntitySignal;
import net.minecraft.client.Minecraft;
import net.minecraft.entity.Entity;
import net.minecraft.tileentity.TileEntity;
import net.minecraftforge.client.MinecraftForgeClient;
import net.suzumiya.crosstie.CrossTieConfig;
import net.suzumiya.crosstie.client.AngelicaShadowCompat;
import net.suzumiya.crosstie.client.dh.DhRtmProxyRenderer;
import net.suzumiya.crosstie.client.dh.DhWorldReadSetHook;
import net.suzumiya.crosstie.client.dh.DistantHorizonsCompat;
import net.suzumiya.crosstie.client.DistantMachineSimpleRenderer;
import net.suzumiya.crosstie.utils.AabbCacheHelper;
import net.suzumiya.crosstie.utils.ActionPartsMathPicker;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * RTM {@code RenderMachine} の距離ベース描画カリング・シャドウパス分離・遠距離の超軽量簡略描画。
 *
 * <ul>
 *   <li>シャドウパス: 96m 超で影描画をスキップ。</li>
 *   <li>DH 非導入時: クライアント描画距離まで描画（16 チャンク (256m) 超は簡略描画）、最大描画距離超はスキップ。</li>
 *   <li>DH 導入かつ有効時: クライアント描画距離まで通常描画（256m 超は簡略描画）、
 *       クライアント描画距離〜DH 最大描画距離は TileEntity 内部変数を一切変更せずに
 *       共有 1-VBO 静的 DisplayList ({@link DistantMachineSimpleRenderer}) で超軽量描画し、
 *       DH 最大描画距離超はスキップ。</li>
 * </ul>
 */
@Mixin(targets = "jp.ngt.rtm.block.tileentity.RenderMachine", remap = false)
public abstract class RenderMachineCullingMixin {

    @Unique
    private static final double SHADOW_MAX_DIST_SQ = 96.0D * 96.0D;

    @Unique
    private boolean crosstie$recordingReadSet = false;

    @Unique
    private long crosstie$profileStartNs = 0L;

    @Unique
    private static double crosstie$getSimplifiedLodDistSq() {
        double dist = (double) Math.max(CrossTieConfig.machineSimplifiedLodChunks, 2) * 16.0D;
        return dist * dist;
    }

    @Inject(method = { "renderTileEntityAt", "func_147500_a" }, at = @At("HEAD"), cancellable = true, remap = false)
    private void crosstie$controlMachineRendering(TileEntity tileEntity, double x, double y, double z, float partialTicks,
            CallbackInfo ci) {
        if (!CrossTieConfig.machineTesrCullingEnabled || tileEntity == null) {
            return;
        }

        Minecraft mc = Minecraft.getMinecraft();
        Entity viewer = mc.renderViewEntity;
        if (viewer == null) {
            return;
        }

        boolean dhActive = DistantHorizonsCompat.isDhRenderingActive();
        double clientMaxDistSq = DistantHorizonsCompat.getClientRenderDistanceSq(0);
        double effectiveMaxDistSq = dhActive ? DistantHorizonsCompat.getEffectiveRenderDistanceSq(0) : clientMaxDistSq;

        double distSq = AabbCacheHelper.distanceSqToRenderBounds(
                tileEntity, viewer.posX, viewer.posY, viewer.posZ);

        // シャドウパス時は Angelica の影の描画距離に連動して遠方の小型機械の影描画をカリング
        if (ActionPartsMathPicker.isShadowPassActive()) {
            double shadowLimitSq = Math.min(clientMaxDistSq, AngelicaShadowCompat.getShadowMaxDistSq(SHADOW_MAX_DIST_SQ));
            if (distSq > shadowLimitSq) {
                ci.cancel();
            }
            return;
        }

        // disableSignalCulling 有効時は信号機・踏切のメインパス描画を保護（変数ロジック・現示表示に一切影響なし）
        if (CrossTieConfig.disableSignalCulling
                && (tileEntity instanceof TileEntitySignal || tileEntity instanceof TileEntityCrossingGate)) {
            return;
        }

        // 最大描画距離（DH 有効時は DH 最大距離、通常時はクライアント描画距離）以降は描画のみスキップ
        if (distSq > effectiveMaxDistSq) {
            ci.cancel();
            return;
        }

        // DH 有効時はクライアント描画距離または設定閾値の小さい方で超軽量簡略描画へ切り替え（通常時は設定閾値: 既定 10 チャンク = 160m 超）
        double configuredLodDistSq = crosstie$getSimplifiedLodDistSq();
        double simplifyThresholdSq = dhActive ? Math.min(configuredLodDistSq, clientMaxDistSq) : configuredLodDistSq;

        // 遠距離の RTM 機械類は内部変数を維持したまま描画のみ圧倒的簡略化
        if (distSq > simplifyThresholdSq && tileEntity instanceof TileEntityMachineBase) {
            int pass = MinecraftForgeClient.getRenderPass();
            if (pass == 1) {
                if (DistantMachineSimpleRenderer.renderSimplifiedPass1((TileEntityMachineBase) tileEntity, x, y, z)) {
                    ci.cancel();
                }
                return;
            }
            if (DistantMachineSimpleRenderer.renderSimplifiedPass0((TileEntityMachineBase) tileEntity, x, y, z)) {
                ci.cancel();
                return;
            }
        }

        // 通常描画の 1 フレームに相乗りし、追加コスト 0 で動的 JS Machine の Read-Set を事前録画
        if (dhActive && tileEntity instanceof TileEntityMachineBase
                && MinecraftForgeClient.getRenderPass() == 0
                && DhWorldReadSetHook.getActiveContext() == null
                && DhRtmProxyRenderer.INSTANCE.needsLiveReadSetRecord((TileEntityMachineBase) tileEntity)) {
            DhWorldReadSetHook.beginRecording();
            this.crosstie$recordingReadSet = true;
        }

        if (net.suzumiya.crosstie.diagnostics.RtmPerformanceProfiler.sampling) {
            this.crosstie$profileStartNs = System.nanoTime();
        } else {
            this.crosstie$profileStartNs = 0L;
        }
    }

    @Inject(method = { "renderTileEntityAt", "func_147500_a" }, at = @At("RETURN"), remap = false)
    private void crosstie$finishLiveReadSetRecord(TileEntity tileEntity, double x, double y, double z, float partialTicks,
            CallbackInfo ci) {
        if (this.crosstie$recordingReadSet) {
            this.crosstie$recordingReadSet = false;
            long[] recorded = DhWorldReadSetHook.endRecording();
            if (tileEntity instanceof TileEntityMachineBase) {
                DhRtmProxyRenderer.INSTANCE.onLiveReadSetRecorded((TileEntityMachineBase) tileEntity, recorded);
            }
        }
        long start = this.crosstie$profileStartNs;
        if (start != 0L) {
            this.crosstie$profileStartNs = 0L;
            long elapsed = System.nanoTime() - start;
            String name = "unknown";
            if (tileEntity instanceof TileEntityMachineBase) {
                String mn = ((TileEntityMachineBase) tileEntity).getModelName();
                if (mn != null && !mn.isEmpty()) {
                    name = mn;
                }
            }
            net.suzumiya.crosstie.diagnostics.RtmPerformanceProfiler.recordRender("Machine:" + name, elapsed);
        }
    }
}
