package net.suzumiya.crosstie.client.dh;

import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.FontRenderer;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.ScaledResolution;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.util.MovingObjectPosition;
import net.minecraft.util.Vec3;
import net.minecraft.world.World;
import net.minecraftforge.client.event.RenderGameOverlayEvent;
import net.minecraftforge.client.event.RenderWorldLastEvent;
import net.suzumiya.crosstie.CrossTieConfig;
import org.lwjgl.opengl.GL11;

/**
 * DH 遠景デバッグ用オーバーレイ（既定 OFF・再起動不要）。
 *
 * <ul>
 * <li>3D ワールド上：MC 標準描画距離（{@code clientChunks * 16}）の境界リングに赤い線を描画。</li>
 * <li>HUD（ホットバー上）：クライアント描画距離と、画面中心でポインティングしているブロック座標までの実距離を表示。</li>
 * </ul>
 */
@SideOnly(Side.CLIENT)
public final class DhDebugOverlayRenderer {

    public static final DhDebugOverlayRenderer INSTANCE = new DhDebugOverlayRenderer();

    private static final int RING_SEGMENTS = 128;
    private static final double MAX_RAYTRACE_DIST = 256.0D;

    private DhDebugOverlayRenderer() {
    }

    @SubscribeEvent
    public void onRenderWorldLast(RenderWorldLastEvent event) {
        if (!CrossTieConfig.farProxyDebugOverlay) {
            return;
        }
        Minecraft mc = Minecraft.getMinecraft();
        if (mc == null || mc.theWorld == null || mc.renderViewEntity == null) {
            return;
        }

        EntityLivingBase view = mc.renderViewEntity;
        float pt = event.partialTicks;
        @SuppressWarnings("unused")
        double camX = view.lastTickPosX + (view.posX - view.lastTickPosX) * pt;
        double camY = view.lastTickPosY + (view.posY - view.lastTickPosY) * pt;
        @SuppressWarnings("unused")
        double camZ = view.lastTickPosZ + (view.posZ - view.lastTickPosZ) * pt;

        int clientChunks = DistantHorizonsCompat.getClientRenderDistanceChunks();
        double mcRadius = (double) clientChunks * 16.0D;
        double groundY = estimateGroundY(mc.theWorld, view);

        GL11.glPushAttrib(GL11.GL_ENABLE_BIT | GL11.GL_LINE_BIT | GL11.GL_COLOR_BUFFER_BIT);
        GL11.glPushMatrix();
        GL11.glDisable(GL11.GL_TEXTURE_2D);
        GL11.glDisable(GL11.GL_LIGHTING);
        GL11.glDisable(GL11.GL_FOG);
        GL11.glEnable(GL11.GL_BLEND);
        GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
        GL11.glEnable(GL11.GL_DEPTH_TEST);
        GL11.glLineWidth(2.5F);

        try {
            // MC 標準描画距離と DH 領域の境目に赤いリングを描画（地上付近と視線付近の 2 段 + 縦ガイド線）
            GL11.glColor4f(1.0F, 0.15F, 0.15F, 0.92F);
            double lowerY = groundY + 0.25D - camY;
            double upperY = Math.max(groundY + 12.0D, view.posY) - camY;

            drawHorizontalRing(mcRadius, lowerY);
            drawHorizontalRing(mcRadius, upperY);

            // 16 方位に縦の赤いポール線を描画して境界位置を一目で判別可能にする
            GL11.glBegin(GL11.GL_LINES);
            for (int i = 0; i < 16; i++) {
                double rad = (Math.PI * 2.0D * i) / 16.0D;
                double rx = Math.cos(rad) * mcRadius;
                double rz = Math.sin(rad) * mcRadius;
                GL11.glVertex3d(rx, lowerY, rz);
                GL11.glVertex3d(rx, upperY, rz);
            }
            GL11.glEnd();
        } finally {
            GL11.glPopMatrix();
            GL11.glPopAttrib();
        }
    }

    @SubscribeEvent
    public void onRenderGameOverlay(RenderGameOverlayEvent.Post event) {
        if (event.type != RenderGameOverlayEvent.ElementType.HOTBAR) {
            return;
        }
        if (!CrossTieConfig.farProxyDebugOverlay) {
            return;
        }
        Minecraft mc = Minecraft.getMinecraft();
        if (mc == null || mc.theWorld == null || mc.renderViewEntity == null || mc.fontRenderer == null) {
            return;
        }

        EntityLivingBase view = mc.renderViewEntity;
        World world = mc.theWorld;
        float pt = event.partialTicks;
        int clientChunks = DistantHorizonsCompat.getClientRenderDistanceChunks();
        int mcDistBlocks = clientChunks * 16;
        int dhChunks = DistantHorizonsCompat.getDhRenderDistanceChunks();
        int proxyChunks = DistantHorizonsCompat.getEffectiveFarProxyRangeChunks();

        String targetText = buildTargetDistanceText(world, view, pt);
        String line = String.format("MC: %dc (%dm) | DH: %dc (Proxy: %dc) | %s", clientChunks, mcDistBlocks, dhChunks,
                proxyChunks, targetText);

        ScaledResolution sr = event.resolution;
        FontRenderer fr = mc.fontRenderer;
        int textW = fr.getStringWidth(line);
        int x = Math.max(6, (sr.getScaledWidth() - textW) / 2);
        int y = 8;

        Gui.drawRect(x - 5, y - 3, x + textW + 5, y + fr.FONT_HEIGHT + 3, 0xA810141C);
        Gui.drawRect(x - 5, y - 3, x + textW + 5, y - 2, 0xFF56B6C2);
        fr.drawStringWithShadow(line, x, y, 0xFFE8EEF2);
    }

    private static void drawHorizontalRing(double radius, double relY) {
        GL11.glBegin(GL11.GL_LINE_LOOP);
        for (int i = 0; i < RING_SEGMENTS; i++) {
            double rad = (Math.PI * 2.0D * i) / RING_SEGMENTS;
            GL11.glVertex3d(Math.cos(rad) * radius, relY, Math.sin(rad) * radius);
        }
        GL11.glEnd();
    }

    private static String buildTargetDistanceText(World world, EntityLivingBase view, float partialTicks) {
        double eyeX = view.lastTickPosX + (view.posX - view.lastTickPosX) * partialTicks;
        double eyeY = view.lastTickPosY + (view.posY - view.lastTickPosY) * partialTicks + view.getEyeHeight();
        double eyeZ = view.lastTickPosZ + (view.posZ - view.lastTickPosZ) * partialTicks;

        Vec3 look = view.getLook(partialTicks);
        Vec3 start = Vec3.createVectorHelper(eyeX, eyeY, eyeZ);
        Vec3 end = Vec3.createVectorHelper(eyeX + look.xCoord * MAX_RAYTRACE_DIST,
                eyeY + look.yCoord * MAX_RAYTRACE_DIST, eyeZ + look.zCoord * MAX_RAYTRACE_DIST);

        MovingObjectPosition mop = world.rayTraceBlocks(start, end, false);
        if (mop != null && mop.typeOfHit == MovingObjectPosition.MovingObjectType.BLOCK && mop.hitVec != null) {
            double dx = mop.hitVec.xCoord - eyeX;
            double dy = mop.hitVec.yCoord - eyeY;
            double dz = mop.hitVec.zCoord - eyeZ;
            double dist = Math.sqrt(dx * dx + dy * dy + dz * dz);
            return String.format("Target: (%d, %d, %d) %.1fm", mop.blockX, mop.blockY, mop.blockZ, dist);
        }

        // 未ロード遠景を指している場合は、プレイヤー直下の地面推定高度平面との交点距離を算出
        double groundY = estimateGroundY(world, view);
        if (look.yCoord < -0.005D && eyeY > groundY) {
            double t = (groundY - eyeY) / look.yCoord;
            if (t > 0.0D && t <= 4096.0D) {
                int bx = (int) Math.floor(eyeX + look.xCoord * t);
                int by = (int) Math.floor(groundY);
                int bz = (int) Math.floor(eyeZ + look.zCoord * t);
                return String.format("Target(est): (%d, %d, %d) %.1fm", bx, by, bz, t);
            }
        }
        return "Target: --";
    }

    private static double estimateGroundY(World world, EntityLivingBase view) {
        int px = (int) Math.floor(view.posX);
        int pz = (int) Math.floor(view.posZ);
        int startY = Math.min(255, Math.max(0, (int) Math.floor(view.posY)));
        for (int y = startY; y >= 0; y--) {
            if (!world.isAirBlock(px, y, pz)) {
                return (double) (y + 1);
            }
        }
        return Math.max(0.0D, Math.floor(view.posY));
    }
}
