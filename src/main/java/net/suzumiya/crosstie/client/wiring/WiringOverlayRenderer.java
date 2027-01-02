package net.suzumiya.crosstie.client.wiring;

import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.InputEvent;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import jp.ngt.rtm.electric.IBlockConnective;
import jp.ngt.rtm.item.ItemCrowbar;
import jp.ngt.rtm.item.ItemInstalledObject;
import jp.ngt.rtm.item.ItemWire;
import net.minecraft.block.Block;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.FontRenderer;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.ScaledResolution;
import net.minecraft.client.renderer.RenderGlobal;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.item.Item;
import net.minecraft.item.ItemBlock;
import net.minecraft.item.ItemStack;
import net.minecraft.util.AxisAlignedBB;
import net.minecraftforge.client.event.RenderGameOverlayEvent;
import net.minecraftforge.client.event.RenderWorldLastEvent;
import net.minecraftforge.event.world.WorldEvent;
import net.suzumiya.crosstie.CrossTieConfig;
import net.suzumiya.crosstie.client.CrossTieKeyBindings;
import net.suzumiya.crosstie.electric.WiringOverlayMode;
import org.lwjgl.input.Keyboard;
import org.lwjgl.input.Mouse;
import org.lwjgl.opengl.GL11;

import java.util.List;

/**
 * 配線・ワイヤレス接続可視化オーバーレイ（B-7）の 2 パス 3D ライン描画および 1 行要約 HUD レンダラー。
 */
@SideOnly(Side.CLIENT)
public final class WiringOverlayRenderer {

    public static final WiringOverlayRenderer INSTANCE = new WiringOverlayRenderer();

    private static final int HUD_BG_COLOR = 0x40202020;
    private static final int HUD_TEXT_COLOR = 0xE6F2F4;
    private static final int HUD_TOP_OFFSET_FROM_BOTTOM = 57;

    private static final double DASH_DRAW_LEN = 0.65D;
    private static final double DASH_GAP_LEN = 0.35D;
    private static final double BOX_EXPAND = 0.005D;

    private boolean toggleActive = false;
    private WiringOverlaySnapshot lastRenderedSnapshot = null;

    private WiringOverlayRenderer() {
    }

    @SubscribeEvent
    public void onWorldUnload(WorldEvent.Unload event) {
        if (event.world != null && event.world.isRemote) {
            this.lastRenderedSnapshot = null;
            WiringGraphCollector.clearAll();
        }
    }

    @SubscribeEvent
    public void onKeyInput(InputEvent.KeyInputEvent event) {
        if (CrossTieConfig.wiringOverlayMode == WiringOverlayMode.TOGGLE
                && CrossTieKeyBindings.wiringOverlayKey != null
                && CrossTieKeyBindings.wiringOverlayKey.getKeyCode() != Keyboard.KEY_NONE
                && CrossTieKeyBindings.wiringOverlayKey.isPressed()) {
            this.toggleActive = !this.toggleActive;
        }
    }

    @SubscribeEvent
    public void onRenderWorldLast(RenderWorldLastEvent event) {
        Minecraft mc = Minecraft.getMinecraft();
        if (mc == null || mc.theWorld == null || mc.thePlayer == null || mc.renderViewEntity == null) {
            this.lastRenderedSnapshot = null;
            return;
        }
        if (mc.currentScreen != null || !shouldDisplay(mc)) {
            this.lastRenderedSnapshot = null;
            return;
        }

        WiringOverlaySnapshot snapshot = WiringGraphCollector.getOrUpdate(mc, event.partialTicks);
        this.lastRenderedSnapshot = snapshot;
        if (snapshot == null || snapshot.isEmpty()) {
            return;
        }

        EntityLivingBase view = mc.renderViewEntity;
        double camX = view.lastTickPosX + (view.posX - view.lastTickPosX) * event.partialTicks;
        double camY = view.lastTickPosY + (view.posY - view.lastTickPosY) * event.partialTicks;
        double camZ = view.lastTickPosZ + (view.posZ - view.lastTickPosZ) * event.partialTicks;

        GL11.glPushAttrib(GL11.GL_ENABLE_BIT | GL11.GL_COLOR_BUFFER_BIT | GL11.GL_LINE_BIT | GL11.GL_DEPTH_BUFFER_BIT);
        GL11.glPushMatrix();
        GL11.glTranslated(-camX, -camY, -camZ);

        GL11.glDisable(GL11.GL_TEXTURE_2D);
        GL11.glDisable(GL11.GL_LIGHTING);
        GL11.glEnable(GL11.GL_BLEND);
        GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
        GL11.glDepthMask(false);

        if (CrossTieConfig.wiringOverlayThroughWalls) {
            // Pass 1: 壁越し（半透明）
            GL11.glDisable(GL11.GL_DEPTH_TEST);
            renderPass(snapshot, 0.30F);
        }

        // Pass 2: 視界内（鮮明）
        GL11.glEnable(GL11.GL_DEPTH_TEST);
        renderPass(snapshot, 0.92F);

        GL11.glDepthMask(true);
        GL11.glColor4f(1.0F, 1.0F, 1.0F, 1.0F);
        GL11.glPopMatrix();
        GL11.glPopAttrib();
    }

    @SubscribeEvent
    public void onRenderGameOverlay(RenderGameOverlayEvent.Post event) {
        if (event.type != RenderGameOverlayEvent.ElementType.HOTBAR) {
            return;
        }
        Minecraft mc = Minecraft.getMinecraft();
        if (mc == null || mc.thePlayer == null || mc.currentScreen != null) {
            return;
        }
        if (mc.gameSettings != null && mc.gameSettings.hideGUI) {
            return;
        }
        WiringOverlaySnapshot snapshot = this.lastRenderedSnapshot;
        if (snapshot == null || snapshot.hudSummary == null || snapshot.hudSummary.isEmpty()) {
            return;
        }

        FontRenderer fr = mc.fontRenderer;
        if (fr == null) {
            return;
        }
        ScaledResolution sr = event.resolution;
        int sw = sr.getScaledWidth();
        int sh = sr.getScaledHeight();

        int textW = fr.getStringWidth(snapshot.hudSummary);
        int bgW = textW + 8;
        int bgH = fr.FONT_HEIGHT + 4;
        int bgX = (sw - bgW) / 2;
        int bgY = sh - HUD_TOP_OFFSET_FROM_BOTTOM;

        GL11.glPushAttrib(GL11.GL_ENABLE_BIT | GL11.GL_COLOR_BUFFER_BIT);
        GL11.glEnable(GL11.GL_BLEND);
        Gui.drawRect(bgX, bgY, bgX + bgW, bgY + bgH, HUD_BG_COLOR);
        fr.drawStringWithShadow(snapshot.hudSummary, bgX + 4, bgY + 2, HUD_TEXT_COLOR);
        GL11.glColor4f(1.0F, 1.0F, 1.0F, 1.0F);
        GL11.glPopAttrib();
    }

    private static void renderPass(WiringOverlaySnapshot snapshot, float alpha) {
        List<WiringOverlaySnapshot.Edge> edges = snapshot.edges;
        for (int i = 0; i < edges.size(); i++) {
            WiringOverlaySnapshot.Edge e = edges.get(i);
            applyEdgeStyle(e.type, alpha);
            if (e.dashed) {
                drawDashedLine(e.x1, e.y1, e.z1, e.x2, e.y2, e.z2);
            } else {
                GL11.glBegin(GL11.GL_LINES);
                GL11.glVertex3d(e.x1, e.y1, e.z1);
                GL11.glVertex3d(e.x2, e.y2, e.z2);
                GL11.glEnd();
            }
        }

        List<WiringOverlaySnapshot.NodeBox> nodes = snapshot.nodes;
        GL11.glLineWidth(2.0F);
        for (int i = 0; i < nodes.size(); i++) {
            WiringOverlaySnapshot.NodeBox n = nodes.get(i);
            applyNodeColor(n.kind, alpha);
            AxisAlignedBB bb = AxisAlignedBB.getBoundingBox(
                    n.x - BOX_EXPAND, n.y - BOX_EXPAND, n.z - BOX_EXPAND,
                    n.x + 1.0D + BOX_EXPAND, n.y + 1.0D + BOX_EXPAND, n.z + 1.0D + BOX_EXPAND);
            RenderGlobal.drawOutlinedBoundingBox(bb, -1);
        }
    }

    private static void drawDashedLine(double x1, double y1, double z1, double x2, double y2, double z2) {
        double dx = x2 - x1;
        double dy = y2 - y1;
        double dz = z2 - z1;
        double len = Math.sqrt(dx * dx + dy * dy + dz * dz);
        if (len < 0.01D) {
            return;
        }
        double inv = 1.0D / len;
        double ux = dx * inv;
        double uy = dy * inv;
        double uz = dz * inv;

        GL11.glBegin(GL11.GL_LINES);
        double pos = 0.0D;
        while (pos < len) {
            double segEnd = Math.min(len, pos + DASH_DRAW_LEN);
            GL11.glVertex3d(x1 + ux * pos, y1 + uy * pos, z1 + uz * pos);
            GL11.glVertex3d(x1 + ux * segEnd, y1 + uy * segEnd, z1 + uz * segEnd);
            pos += (DASH_DRAW_LEN + DASH_GAP_LEN);
        }
        GL11.glEnd();
    }

    private static void applyEdgeStyle(WiringOverlaySnapshot.EdgeType type, float alpha) {
        switch (type) {
            case DIRECT:
                GL11.glLineWidth(2.5F);
                GL11.glColor4f(0.949F, 0.788F, 0.298F, alpha); // #F2C94C
                break;
            case TO_ENTITY:
                GL11.glLineWidth(2.0F);
                GL11.glColor4f(0.749F, 0.894F, 0.922F, alpha); // #BFE4EB
                break;
            case WIRELESS:
                GL11.glLineWidth(2.0F);
                GL11.glColor4f(0.753F, 0.518F, 0.988F, alpha); // #C084FC
                break;
            case WIRE:
            default:
                GL11.glLineWidth(2.0F);
                GL11.glColor4f(0.157F, 0.729F, 0.647F, alpha); // #28BAA5
                break;
        }
    }

    private static void applyNodeColor(WiringOverlaySnapshot.NodeKind kind, float alpha) {
        switch (kind) {
            case ORIGIN:
                GL11.glColor4f(0.749F, 0.894F, 0.922F, alpha); // #BFE4EB
                break;
            case CONNECTOR_IN:
                GL11.glColor4f(0.157F, 0.729F, 0.647F, alpha); // #28BAA5
                break;
            case CONNECTOR_OUT:
                GL11.glColor4f(0.961F, 0.620F, 0.043F, alpha); // #F59E0B
                break;
            case WIRELESS_PEER:
                GL11.glColor4f(0.753F, 0.518F, 0.988F, alpha); // #C084FC
                break;
            case DEVICE:
            default:
                GL11.glColor4f(0.949F, 0.788F, 0.298F, alpha); // #F2C94C
                break;
        }
    }

    private boolean shouldDisplay(Minecraft mc) {
        WiringOverlayMode mode = CrossTieConfig.wiringOverlayMode;
        if (mode == null || mode == WiringOverlayMode.OFF) {
            return false;
        }
        switch (mode) {
            case CROWBAR:
                return isHoldingCrowbar(mc.thePlayer.getHeldItem());
            case CROWBAR_OR_WIRE:
                return isHoldingCrowbarOrWiringItem(mc.thePlayer.getHeldItem());
            case TOGGLE:
                return this.toggleActive;
            case PUSH:
                return isOverlayKeyDown();
            default:
                return false;
        }
    }

    private static boolean isHoldingCrowbar(ItemStack stack) {
        return stack != null && stack.getItem() instanceof ItemCrowbar;
    }

    private static boolean isHoldingCrowbarOrWiringItem(ItemStack stack) {
        if (stack == null || stack.getItem() == null) {
            return false;
        }
        Item item = stack.getItem();
        if (item instanceof ItemCrowbar || item instanceof ItemWire) {
            return true;
        }
        if (item instanceof ItemInstalledObject) {
            int dmg = stack.getItemDamage();
            // 碍子(3)・コネクタ(4,5)・信号機(6)・信号変換器(10) 等
            return dmg == 3 || dmg == 4 || dmg == 5 || dmg == 6 || dmg == 10;
        }
        if (item instanceof ItemBlock) {
            Block b = ((ItemBlock) item).field_150939_a;
            return b instanceof IBlockConnective;
        }
        return false;
    }

    private static boolean isOverlayKeyDown() {
        if (CrossTieKeyBindings.wiringOverlayKey == null) {
            return false;
        }
        int code = CrossTieKeyBindings.wiringOverlayKey.getKeyCode();
        if (code == Keyboard.KEY_NONE) {
            return false;
        }
        try {
            if (code < 0) {
                return Mouse.isButtonDown(code + 100);
            }
            return Keyboard.isKeyDown(code);
        } catch (Throwable ignored) {
            return false;
        }
    }
}
