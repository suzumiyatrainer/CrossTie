package net.suzumiya.crosstie.client.hud;

import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.InputEvent;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import jp.ngt.rtm.RTMBlock;
import jp.ngt.rtm.RTMItem;
import jp.ngt.rtm.item.ItemCrowbar;
import jp.ngt.rtm.item.ItemRail;
import jp.ngt.rtm.rail.BlockMarker;
import net.minecraft.block.Block;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.FontRenderer;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.ScaledResolution;
import net.minecraft.item.Item;
import net.minecraft.item.ItemBlock;
import net.minecraft.item.ItemStack;
import net.minecraftforge.client.event.RenderGameOverlayEvent;
import net.minecraftforge.event.world.WorldEvent;
import net.suzumiya.crosstie.CrossTieConfig;
import net.suzumiya.crosstie.client.CrossTieKeyBindings;
import org.lwjgl.input.Keyboard;
import org.lwjgl.input.Mouse;
import org.lwjgl.opengl.GL11;

/**
 * レール情報オーバーレイ HUD レンダラー（読み取り専用）。
 *
 * <p>
 * WorldEdit-Remastered の進捗オーバーレイ（バニラ {@code GuiIngame#func_110326_a} /
 * レコード再生名領域 {@code height - 68}）の 1 段下に、極薄の灰色半透明背景（透過 75% = alpha 25%）と
 * 白文字で控えめに表示する。
 */
@SideOnly(Side.CLIENT)
public final class RailInfoHudRenderer {

    public static final RailInfoHudRenderer INSTANCE = new RailInfoHudRenderer();

    /** 透過 75%（不透明度 25% = 0x40）の極薄グレー半透明背景 */
    private static final int BG_COLOR = 0x40202020;
    /** 白文字 */
    private static final int TEXT_COLOR = 0xFFFFFF;
    /** WorldEdit-Remastered (height - 68, 高さ 9 -> 下端 -59) の 1 段下に背景上端を置く */
    private static final int BG_TOP_OFFSET_FROM_BOTTOM = 57;
    private static final int PAD_X = 4;
    private static final int PAD_Y = 2;

    private boolean toggleActive = false;

    // 同一ターゲット時の再計算回避用キャッシュ
    private boolean hasCache = false;
    private int cachedDimId;
    private int cachedCoreX;
    private int cachedCoreY;
    private int cachedCoreZ;
    private int cachedMapIndex;
    private int cachedSampleIndex;
    private int cachedGaugeMm;
    private String cachedLine = "";

    private RailInfoHudRenderer() {
    }

    @SubscribeEvent
    public void onWorldUnload(WorldEvent.Unload event) {
        if (event.world != null && event.world.isRemote) {
            this.hasCache = false;
            this.cachedLine = "";
        }
    }

    @SubscribeEvent
    public void onKeyInput(InputEvent.KeyInputEvent event) {
        if (CrossTieConfig.railInfoHudMode == RailInfoHudMode.TOGGLE
                && CrossTieKeyBindings.railInfoHudKey != null
                && CrossTieKeyBindings.railInfoHudKey.getKeyCode() != Keyboard.KEY_NONE
                && CrossTieKeyBindings.railInfoHudKey.isPressed()) {
            this.toggleActive = !this.toggleActive;
        }
    }

    @SubscribeEvent
    public void onRenderGameOverlay(RenderGameOverlayEvent.Post event) {
        if (event.type != RenderGameOverlayEvent.ElementType.HOTBAR) {
            return;
        }

        Minecraft mc = Minecraft.getMinecraft();
        if (mc == null || mc.theWorld == null || mc.thePlayer == null || mc.fontRenderer == null
                || mc.currentScreen != null) {
            return;
        }

        if (!shouldDisplay(mc)) {
            return;
        }

        RailMetricsCalculator.RailTarget target = RailMetricsCalculator.resolveTarget(mc.theWorld, mc.objectMouseOver);
        if (target == null) {
            this.hasCache = false;
            return;
        }

        int dimId = mc.theWorld.provider != null ? mc.theWorld.provider.dimensionId : 0;
        int gaugeMm = CrossTieConfig.railInfoHudGaugeMm;
        String line;
        if (this.hasCache
                && this.cachedDimId == dimId
                && this.cachedCoreX == target.core.xCoord
                && this.cachedCoreY == target.core.yCoord
                && this.cachedCoreZ == target.core.zCoord
                && this.cachedMapIndex == target.railMapIndex
                && this.cachedSampleIndex == target.nearestIndex
                && this.cachedGaugeMm == gaugeMm) {
            line = this.cachedLine;
        } else {
            RailMetricsCalculator.RailMetrics metrics = RailMetricsCalculator.calculate(target, gaugeMm);
            line = RailMetricsCalculator.formatHudLine(metrics);
            this.hasCache = true;
            this.cachedDimId = dimId;
            this.cachedCoreX = target.core.xCoord;
            this.cachedCoreY = target.core.yCoord;
            this.cachedCoreZ = target.core.zCoord;
            this.cachedMapIndex = target.railMapIndex;
            this.cachedSampleIndex = target.nearestIndex;
            this.cachedGaugeMm = gaugeMm;
            this.cachedLine = line;
        }

        if (line == null || line.isEmpty()) {
            return;
        }

        ScaledResolution sr = event.resolution;
        FontRenderer fr = mc.fontRenderer;
        int textW = fr.getStringWidth(line);
        int textX = (sr.getScaledWidth() - textW) / 2;
        int bgTop = sr.getScaledHeight() - BG_TOP_OFFSET_FROM_BOTTOM;
        int textY = bgTop + PAD_Y;
        int bgBottom = textY + fr.FONT_HEIGHT + PAD_Y;

        GL11.glPushAttrib(GL11.GL_ENABLE_BIT | GL11.GL_COLOR_BUFFER_BIT);
        GL11.glEnable(GL11.GL_BLEND);
        GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
        try {
            Gui.drawRect(textX - PAD_X, bgTop, textX + textW + PAD_X, bgBottom, BG_COLOR);
            fr.drawStringWithShadow(line, textX, textY, TEXT_COLOR);
        } finally {
            GL11.glPopAttrib();
        }
    }

    private boolean shouldDisplay(Minecraft mc) {
        RailInfoHudMode mode = CrossTieConfig.railInfoHudMode;
        if (mode == null) {
            mode = RailInfoHudMode.CROWBAR;
        }
        switch (mode) {
            case CROWBAR:
                return isHoldingCrowbar(mc.thePlayer.getHeldItem());
            case RAIL_OR_MARKER:
                return isHoldingRailOrMarker(mc.thePlayer.getHeldItem());
            case ALWAYS:
                return true;
            case TOGGLE:
                return this.toggleActive;
            case PUSH:
                return isHudKeyDown();
            case OFF:
            default:
                return false;
        }
    }

    private static boolean isHudKeyDown() {
        if (CrossTieKeyBindings.railInfoHudKey == null) {
            return false;
        }
        int keyCode = CrossTieKeyBindings.railInfoHudKey.getKeyCode();
        if (keyCode == Keyboard.KEY_NONE) {
            return false;
        }
        if (keyCode < 0) {
            int button = keyCode + 100;
            return button >= 0 && button < Mouse.getButtonCount() && Mouse.isButtonDown(button);
        }
        return Keyboard.isKeyDown(keyCode);
    }

    private static boolean isHoldingCrowbar(ItemStack stack) {
        if (stack == null || stack.getItem() == null) {
            return false;
        }
        Item item = stack.getItem();
        return item == RTMItem.crowbar || item instanceof ItemCrowbar;
    }

    private static boolean isHoldingRailOrMarker(ItemStack stack) {
        if (stack == null || stack.getItem() == null) {
            return false;
        }
        Item item = stack.getItem();
        if (item == RTMItem.itemLargeRail || item instanceof ItemRail) {
            return true;
        }
        if (item instanceof ItemBlock) {
            Block block = ((ItemBlock) item).field_150939_a;
            return block instanceof BlockMarker
                    || block == RTMBlock.marker
                    || block == RTMBlock.markerSwitch
                    || block == RTMBlock.markerStraight
                    || block == RTMBlock.markerVoid;
        }
        return false;
    }
}
