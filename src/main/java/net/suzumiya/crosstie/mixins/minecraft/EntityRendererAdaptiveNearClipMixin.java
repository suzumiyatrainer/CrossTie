package net.suzumiya.crosstie.mixins.minecraft;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import jp.ngt.ngtlib.util.NGTUtilClient;
import jp.ngt.rtm.entity.train.EntityBogie;
import jp.ngt.rtm.entity.vehicle.EntityVehicleBase;
import net.minecraft.block.Block;
import net.minecraft.block.material.Material;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.EntityRenderer;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.init.Blocks;
import net.minecraft.util.AxisAlignedBB;
import net.minecraft.util.MathHelper;
import net.minecraft.world.World;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.List;

/**
 * バニラ Minecraft 1.7.10 の固定 {@code zNear = 0.05F} による 24-bit 深度バッファ精度劣化（中〜遠距離での
 * 車両戸袋・ホームドア・車番プレート等の Z ファイティング）を解消する適応的 Near クリップ Mixin。
 *
 * <p>カメラ周囲の最近接ブロック・エンティティまでの安全距離 {@code minClearance} と
 * 実際の FOV（ズーム倍率反映済み）・アスペクト比から、画面四隅を含め幾何学的に 100% クリップしない
 * 最大 {@code zNear} を毎フレーム算出して {@code Project.gluPerspective} の {@code index = 2} へ渡す。</p>
 *
 * <p>Angelica ({@code index = 0}) および NotFine ({@code index = 3}) の {@code @ModifyArg} とは
 * 引数インデックスが完全分離されており競合しない。また Distant Horizons 3.5.0 は
 * {@code ActiveRenderInfo} 経由で実 OpenGL 射影行列を読み取るため、深度合成・VanillaFade も自動追従する。</p>
 */
@SideOnly(Side.CLIENT)
@Mixin(EntityRenderer.class)
public abstract class EntityRendererAdaptiveNearClipMixin {

    @Unique
    private float crosstie$cameraPartialTicks = 0.0F;
    @Unique
    private float crosstie$cameraFov = 70.0F;
    @Unique
    private float crosstie$cameraAspect = 16.0F / 9.0F;
    @Unique
    private final AxisAlignedBB crosstie$entitySearchBox = AxisAlignedBB.getBoundingBox(0, 0, 0, 0, 0, 0);

    @Inject(method = { "setupCameraTransform", "func_78479_a" }, at = @At("HEAD"), require = 0)
    private void crosstie$captureCameraPartialTicks(float partialTicks, int pass, CallbackInfo ci) {
        this.crosstie$cameraPartialTicks = partialTicks;
    }

    @ModifyArg(
            method = { "setupCameraTransform", "func_78479_a" },
            at = @At(
                    value = "INVOKE",
                    target = "Lorg/lwjgl/util/glu/Project;gluPerspective(FFFF)V",
                    ordinal = 0,
                    remap = false
            ),
            index = 0,
            require = 0
    )
    private float crosstie$observeCameraFov(float fov) {
        this.crosstie$cameraFov = fov;
        return fov;
    }

    @ModifyArg(
            method = { "setupCameraTransform", "func_78479_a" },
            at = @At(
                    value = "INVOKE",
                    target = "Lorg/lwjgl/util/glu/Project;gluPerspective(FFFF)V",
                    ordinal = 0,
                    remap = false
            ),
            index = 1,
            require = 0
    )
    private float crosstie$observeCameraAspect(float aspect) {
        this.crosstie$cameraAspect = aspect;
        return aspect;
    }

    @ModifyArg(
            method = { "setupCameraTransform", "func_78479_a" },
            at = @At(
                    value = "INVOKE",
                    target = "Lorg/lwjgl/util/glu/Project;gluPerspective(FFFF)V",
                    ordinal = 0,
                    remap = false
            ),
            index = 2,
            require = 0
    )
    private float crosstie$computeAdaptiveNearClip(float originalNear) {
        if (originalNear <= 0.0F) {
            return originalNear;
        }
        Minecraft mc = Minecraft.getMinecraft();
        if (mc == null || mc.theWorld == null || mc.renderViewEntity == null || mc.gameSettings == null) {
            return originalNear;
        }
        // F5 三人称・乗車中・就寝中・水中/溶岩中・シェーダー使用時はバニラ固定値を維持して副作用ゼロを保証
        if (mc.gameSettings.thirdPersonView != 0) {
            return originalNear;
        }
        EntityLivingBase view = mc.renderViewEntity;
        if (view.isRiding() || view.isPlayerSleeping()
                || view.isInsideOfMaterial(Material.water) || view.isInsideOfMaterial(Material.lava)) {
            return originalNear;
        }
        try {
            if (NGTUtilClient.usingShader()) {
                return originalNear;
            }
        } catch (Throwable ignored) {
        }

        float fov = this.crosstie$cameraFov;
        float aspect = this.crosstie$cameraAspect;
        if (!Float.isFinite(fov) || fov <= 0.5F || fov >= 175.0F || !Float.isFinite(aspect) || aspect <= 0.05F) {
            return originalNear;
        }

        float pt = this.crosstie$cameraPartialTicks;
        double camX = view.lastTickPosX + (view.posX - view.lastTickPosX) * pt;
        double camY = view.lastTickPosY + (view.posY - view.lastTickPosY) * pt;
        if (!(view instanceof EntityPlayer)) {
            camY += view.getEyeHeight();
        }
        double camZ = view.lastTickPosZ + (view.posZ - view.lastTickPosZ) * pt;

        boolean zoomed = fov < 50.0F;
        double maxCap = zoomed
                ? Math.min(2.5D, 0.85D * (70.0D / Math.max((double) fov, 5.0D)))
                : 0.85D;
        double tanHalf = Math.tan(Math.toRadians((double) fov * 0.5D));
        double cornerScale = Math.sqrt(1.0D + tanHalf * tanHalf * (1.0D + (double) aspect * (double) aspect));
        double maxRequiredClearance = maxCap * cornerScale + 0.20D;
        int searchR = Math.min(Math.max((int) Math.ceil(maxRequiredClearance), 2), 4);

        World world = mc.theWorld;
        int cx = MathHelper.floor_double(camX);
        int cy = MathHelper.floor_double(camY);
        int cz = MathHelper.floor_double(camZ);

        double minClearance = maxRequiredClearance;

        // 1. カメラ周囲の最近接ブロック距離（フルブロック外接箱 + TE は大型モデルのはみ出し用に ±0.5 拡張）
        for (int dx = -searchR; dx <= searchR; dx++) {
            int bx = cx + dx;
            double distX = pointToIntervalDist(camX, bx, bx + 1.0D);
            if (distX >= minClearance) continue;
            for (int dz = -searchR; dz <= searchR; dz++) {
                int bz = cz + dz;
                double distZ = pointToIntervalDist(camZ, bz, bz + 1.0D);
                if (distX * distX + distZ * distZ >= minClearance * minClearance) continue;
                for (int dy = -searchR; dy <= searchR; dy++) {
                    int by = cy + dy;
                    if (by < 0 || by > 255) continue;
                    Block block = world.getBlock(bx, by, bz);
                    if (block == null || block == Blocks.air || block.getMaterial() == Material.air) {
                        continue;
                    }
                    double pad = 0.0D;
                    if (block.hasTileEntity(world.getBlockMetadata(bx, by, bz))) {
                        pad = 0.5D;
                    }
                    double bdx = pointToIntervalDist(camX, bx - pad, bx + 1.0D + pad);
                    double bdy = pointToIntervalDist(camY, by - pad, by + 1.0D + pad);
                    double bdz = pointToIntervalDist(camZ, bz - pad, bz + 1.0D + pad);
                    double dSq = bdx * bdx + bdy * bdy + bdz * bdz;
                    if (dSq < minClearance * minClearance) {
                        minClearance = Math.sqrt(dSq);
                        if (minClearance <= 0.18D) {
                            return originalNear;
                        }
                    }
                }
            }
        }

        // 2. カメラ周囲の最近接他エンティティ距離（RTM 車両はモデルが AABB より大きいため安全余白を拡張）
        double entSearch = minClearance + 2.5D;
        AxisAlignedBB searchBox = this.crosstie$entitySearchBox.setBounds(
                camX - entSearch, camY - entSearch, camZ - entSearch,
                camX + entSearch, camY + entSearch, camZ + entSearch);
        @SuppressWarnings("unchecked")
        List<Entity> nearby = world.getEntitiesWithinAABBExcludingEntity(view, searchBox);
        if (nearby != null) {
            for (int i = 0; i < nearby.size(); i++) {
                Entity e = nearby.get(i);
                if (e == null || e.isDead || e.boundingBox == null) continue;
                double pad = (e instanceof EntityVehicleBase || e instanceof EntityBogie) ? 2.5D : 0.25D;
                AxisAlignedBB bb = e.boundingBox;
                double edx = pointToIntervalDist(camX, bb.minX - pad, bb.maxX + pad);
                double edy = pointToIntervalDist(camY, bb.minY - pad, bb.maxY + pad);
                double edz = pointToIntervalDist(camZ, bb.minZ - pad, bb.maxZ + pad);
                double dSq = edx * edx + edy * edy + edz * edz;
                if (dSq < minClearance * minClearance) {
                    minClearance = Math.sqrt(dSq);
                    if (minClearance <= 0.18D) {
                        return originalNear;
                    }
                }
            }
        }

        // 画面四隅の距離 = zNear * cornerScale が minClearance - 0.12 を絶対に超えない値に制限
        double safeNear = (minClearance - 0.12D) / cornerScale;
        if (safeNear <= (double) originalNear) {
            return originalNear;
        }
        return (float) Math.min(safeNear, maxCap);
    }

    @Unique
    private static double pointToIntervalDist(double p, double min, double max) {
        if (p < min) return min - p;
        if (p > max) return p - max;
        return 0.0D;
    }
}
