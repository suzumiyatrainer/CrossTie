package net.suzumiya.crosstie.mixins.rtm;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import jp.ngt.ngtlib.renderer.GLHelper;
import jp.ngt.rtm.entity.vehicle.EntityVehicleBase;
import jp.ngt.rtm.render.Parts;
import jp.ngt.rtm.render.PartsRenderer;
import net.suzumiya.crosstie.accessors.rtm.IPartsEmptyMaterialCheck;
import net.suzumiya.crosstie.utils.CrossTiePartsRenderContext;

import org.lwjgl.opengl.GL11;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * {@code Parts.render()} に対する唯一の {@code HEAD}/{@code RETURN} ガード Mixin。
 * <ul>
 * <li>HEAD: まずドア残像抑制・空マテリアルスキップを判定し、スキップ時は {@code glPushMatrix()} /
 * {@link CrossTiePartsRenderContext#enter()} を呼ばずに即キャンセルする。
 * 描画継続時のみ {@code GL11.glPushMatrix()} + {@link CrossTiePartsRenderContext#enter()} を実行する。</li>
 * <li>RETURN: {@code GL11.glPopMatrix()} + {@link CrossTiePartsRenderContext#exit()} を実行する。</li>
 * </ul>
 *
 * <p>別 Mixin が {@code Parts.render()} の {@code HEAD} で {@code ci.cancel()} を行うと、
 * 先に実行された {@code glPushMatrix()} / {@code enter()} に対応する {@code RETURN}（{@code glPopMatrix()} / {@code exit()}）
 * がスキップされて OpenGL 行列スタックが破壊されるため、{@code Parts.render()} のキャンセル判定はすべてここに一元化する。</p>
 */
@SideOnly(Side.CLIENT)
@Mixin(value = Parts.class, remap = false)
public abstract class RtmPartsMatrixPushMixin {

    @Shadow
    public String[] objNames;

    /**
     * ネストされた Parts.render() 呼び出しごとに実際に glPushMatrix() を実行したかを記録するビットスタック。
     * DisplayList コンパイル中は glPushMatrix()/glPopMatrix() を記録しないようにしつつ、
     * HEAD/RETURN の対応を絶対に崩さない。
     */
    @Unique
    private static final ThreadLocal<long[]> CROSSTIE_PUSH_STACK = ThreadLocal.withInitial(() -> new long[2]);

    /**
     * Parts.render() の開始時: スキップ判定を通過した場合のみ処理を実行する。
     */
    @Inject(method = "render", at = @At("HEAD"), cancellable = true)
    private void crosstie$onRenderHead(PartsRenderer<?, ?> renderer, CallbackInfo ci) {
        // 1. 車両ドア動作中の固定ドア残像抑制（旧 PartsDoorGhostFixMixin から統合）
        if (crosstie$shouldSuppressStaticDoorGhost()) {
            ci.cancel();
            return;
        }
        // 2. 該当マテリアル ID のポリゴンが 0 枚のパーツをスキップ（P2-R1）
        if (this instanceof IPartsEmptyMaterialCheck
                && ((IPartsEmptyMaterialCheck) this).crosstie$shouldSkipEmptyMaterial(renderer)) {
            ci.cancel();
            return;
        }
        boolean pushed = false;
        if (!GLHelper.isCompiling()) {
            GL11.glPushMatrix();
            pushed = true;
        }
        long[] stack = CROSSTIE_PUSH_STACK.get();
        int depth = (int) stack[0];
        if (depth < 64) {
            long bit = 1L << depth;
            if (pushed) {
                stack[1] |= bit;
            } else {
                stack[1] &= ~bit;
            }
        }
        stack[0] = depth + 1;
        CrossTiePartsRenderContext.enter();
    }

    /**
     * Parts.render() の終了時: HEAD で実際に push した場合のみ glPopMatrix() を実行し、コンテキストから抜ける。
     */
    @Inject(method = "render", at = @At("RETURN"))
    private void crosstie$onRenderReturn(PartsRenderer<?, ?> renderer, CallbackInfo ci) {
        long[] stack = CROSSTIE_PUSH_STACK.get();
        int depth = (int) stack[0] - 1;
        boolean shouldPop = false;
        if (depth >= 0) {
            stack[0] = depth;
            if (depth < 64) {
                long bit = 1L << depth;
                shouldPop = (stack[1] & bit) != 0L;
                stack[1] &= ~bit;
            }
        }
        if (shouldPop) {
            GL11.glPopMatrix();
        }
        CrossTiePartsRenderContext.exit();
    }

    @Unique
    private boolean crosstie$shouldSuppressStaticDoorGhost() {
        Object vehicleObj = CrossTiePartsRenderContext.getCurrentVehicle();
        if (!(vehicleObj instanceof EntityVehicleBase)) {
            return false;
        }
        EntityVehicleBase<?> vehicle = (EntityVehicleBase<?>) vehicleObj;
        if (vehicle.doorMoveL <= 0 && vehicle.doorMoveR <= 0) {
            return false;
        }
        if (this.objNames == null || this.objNames.length == 0) {
            return false;
        }
        if (crosstie$isAnimatedDoor(this.objNames)) {
            return false;
        }
        return crosstie$containsStaticDoorName(this.objNames);
    }

    @Unique
    private static boolean crosstie$isAnimatedDoor(String[] names) {
        for (String name : names) {
            if (name == null) continue;
            String lower = name.toLowerCase().trim();
            if (lower.equals("doorfl") || lower.equals("doorfr") || lower.equals("doorbl") || lower.equals("doorbr") ||
                lower.equals("doorfl1") || lower.equals("doorfr1") || lower.equals("doorbl1") || lower.equals("doorbr1") ||
                lower.equals("door_fl") || lower.equals("door_fr") || lower.equals("door_bl") || lower.equals("door_br") ||
                lower.equals("doorl") || lower.equals("doorr") || lower.equals("door_l") || lower.equals("door_r") ||
                lower.equals("door1") || lower.equals("door2") || lower.equals("door3") || lower.equals("door4") ||
                lower.startsWith("doorfl") || lower.startsWith("doorfr") || lower.startsWith("doorbl") || lower.startsWith("doorbr")) {
                return true;
            }
        }
        return false;
    }

    @Unique
    private static boolean crosstie$containsStaticDoorName(String[] names) {
        for (String name : names) {
            if (name == null) continue;
            String lower = name.toLowerCase().trim();
            if (lower.contains("doorla_f") || lower.contains("door_close") || lower.contains("doorclose") ||
                lower.contains("door_static") || lower.contains("doorstatic") || lower.contains("door_base") ||
                lower.contains("door_fix") || lower.contains("doorfix") || lower.contains("door_c") ||
                lower.contains("door_bg") || lower.contains("door_def") || lower.contains("door_closed") ||
                lower.equals("door_0") || lower.equals("door0") || lower.contains("door_stop") || lower.contains("doorstop")) {
                return true;
            }
        }
        return false;
    }
}
