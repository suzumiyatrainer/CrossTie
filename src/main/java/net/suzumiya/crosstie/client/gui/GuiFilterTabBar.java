package net.suzumiya.crosstie.client.gui;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import net.minecraft.client.Minecraft;
import net.minecraft.client.audio.PositionedSoundRecord;
import net.minecraft.client.gui.FontRenderer;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.resources.I18n;
import net.minecraft.util.ResourceLocation;
import net.suzumiya.crosstie.client.ui.CrossTieUiTheme;
import org.lwjgl.opengl.GL11;

/**
 * {@code GuiSelectModel} / {@code GuiSelectTexture} の右上ボックス群直下（{@code y = 54..70}）に配置する
 * 共通フィルタタブバー（{@code All} / {@code ★ Fav} / {@code Recent}）および {@code ★} バッジ描画ヘルパー。
 */
@SideOnly(Side.CLIENT)
public final class GuiFilterTabBar {

    public enum Tab {
        ALL,
        FAVORITES,
        RECENT
    }

    public static final int BAR_Y = 54;
    public static final int BAR_HEIGHT = 16;
    public static final int BAR_RIGHT_MARGIN = 20;
    public static final int BAR_LEFT_OFFSET_FROM_RIGHT = 205;
    private static final int TAB_GAP = 2;
    private static final int TAB_W_ALL = 60;
    private static final int TAB_W_FAV = 61;
    private static final int TAB_W_RECENT = 60;
    private static final int RGB_PIN_GOLD = 0xF2C94C;
    public static final int SIDE_STAR_GAP = 2;
    public static final int SIDE_STAR_SIZE = 16;

    private static final ResourceLocation CLICK_SOUND = new ResourceLocation("gui.button.press");

    private Tab activeTab = Tab.ALL;

    public Tab getActiveTab() {
        return this.activeTab;
    }

    public void setActiveTab(Tab tab) {
        this.activeTab = tab != null ? tab : Tab.ALL;
    }

    public boolean isMouseOverBar(int screenWidth, int mouseX, int mouseY) {
        int left = screenWidth - BAR_LEFT_OFFSET_FROM_RIGHT;
        int right = screenWidth - BAR_RIGHT_MARGIN;
        return mouseX >= left && mouseX <= right && mouseY >= BAR_Y && mouseY <= BAR_Y + BAR_HEIGHT;
    }

    /**
     * 左クリックでタブが切り替わった場合 {@code true} を返す。
     */
    public boolean handleClick(int screenWidth, int mouseX, int mouseY, int mouseButton) {
        if (mouseButton != 0 || mouseY < BAR_Y || mouseY > BAR_Y + BAR_HEIGHT) {
            return false;
        }
        int x0 = screenWidth - BAR_LEFT_OFFSET_FROM_RIGHT;
        int x1 = x0 + TAB_W_ALL + TAB_GAP;
        int x2 = x1 + TAB_W_FAV + TAB_GAP;

        Tab clicked = null;
        if (mouseX >= x0 && mouseX < x0 + TAB_W_ALL) {
            clicked = Tab.ALL;
        } else if (mouseX >= x1 && mouseX < x1 + TAB_W_FAV) {
            clicked = Tab.FAVORITES;
        } else if (mouseX >= x2 && mouseX < x2 + TAB_W_RECENT) {
            clicked = Tab.RECENT;
        }

        if (clicked != null && clicked != this.activeTab) {
            this.activeTab = clicked;
            playClickSound();
            return true;
        }
        return clicked != null;
    }

    public void draw(FontRenderer font, int screenWidth, int mouseX, int mouseY) {
        if (font == null) {
            return;
        }
        GL11.glPushAttrib(GL11.GL_ENABLE_BIT | GL11.GL_COLOR_BUFFER_BIT);
        GL11.glDisable(GL11.GL_LIGHTING);
        GL11.glDisable(GL11.GL_DEPTH_TEST);
        GL11.glEnable(GL11.GL_BLEND);

        int x0 = screenWidth - BAR_LEFT_OFFSET_FROM_RIGHT;
        int x1 = x0 + TAB_W_ALL + TAB_GAP;
        int x2 = x1 + TAB_W_FAV + TAB_GAP;

        drawSingleTab(font, x0, BAR_Y, TAB_W_ALL, BAR_HEIGHT,
                I18n.format("crosstie.gui.modelSelect.tab.all"),
                this.activeTab == Tab.ALL, mouseX, mouseY);
        drawSingleTab(font, x1, BAR_Y, TAB_W_FAV, BAR_HEIGHT,
                "★ " + I18n.format("crosstie.gui.modelSelect.tab.fav"),
                this.activeTab == Tab.FAVORITES, mouseX, mouseY);
        drawSingleTab(font, x2, BAR_Y, TAB_W_RECENT, BAR_HEIGHT,
                I18n.format("crosstie.gui.modelSelect.tab.recent"),
                this.activeTab == Tab.RECENT, mouseX, mouseY);

        GL11.glColor4f(1.0F, 1.0F, 1.0F, 1.0F);
        GL11.glPopAttrib();
    }

    private void drawSingleTab(FontRenderer font, int x, int y, int w, int h, String label,
            boolean selected, int mouseX, int mouseY) {
        boolean hovered = mouseX >= x && mouseX < x + w && mouseY >= y && mouseY < y + h;

        int borderColor;
        if (selected) {
            borderColor = CrossTieUiTheme.ARGB_ACCENT_PRIMARY;
        } else if (hovered) {
            borderColor = CrossTieUiTheme.ARGB_ACCENT_PRIMARY_TRANSLUCENT;
        } else {
            borderColor = CrossTieUiTheme.ARGB_BORDER;
        }
        int bgColor = selected ? CrossTieUiTheme.ARGB_BG_PANEL : CrossTieUiTheme.ARGB_BG_DARK_TRANSLUCENT;
        int textColor = selected
                ? CrossTieUiTheme.RGB_ACCENT_SECONDARY
                : (hovered ? CrossTieUiTheme.RGB_TEXT_PRIMARY : CrossTieUiTheme.RGB_TEXT_MUTED);

        Gui.drawRect(x, y, x + w, y + h, borderColor);
        Gui.drawRect(x + 1, y + 1, x + w - 1, y + h - 1, bgColor);
        if (selected) {
            Gui.drawRect(x + 1, y + h - 2, x + w - 1, y + h, CrossTieUiTheme.ARGB_ACCENT_PRIMARY);
        }

        int textW = font.getStringWidth(label);
        int textX = x + (w - textW) / 2;
        int textY = y + (h - font.FONT_HEIGHT) / 2;
        font.drawStringWithShadow(label, textX, textY, textColor);
    }

    /**
     * ボタン右上に小さな金色 {@code ★} バッジを描画する。
     */
    public static void drawStarBadge(FontRenderer font, int rightX, int topY) {
        if (font == null) {
            return;
        }
        int boxSize = 11;
        int bx = rightX - boxSize - 1;
        int by = topY + 1;

        GL11.glPushAttrib(GL11.GL_ENABLE_BIT | GL11.GL_COLOR_BUFFER_BIT);
        GL11.glDisable(GL11.GL_LIGHTING);
        GL11.glDisable(GL11.GL_DEPTH_TEST);
        GL11.glEnable(GL11.GL_BLEND);

        Gui.drawRect(bx, by, bx + boxSize, by + boxSize, 0xCC181C20);
        String star = "★";
        int sw = font.getStringWidth(star);
        font.drawStringWithShadow(star, bx + (boxSize - sw) / 2 + 1, by + 1, RGB_PIN_GOLD);

        GL11.glColor4f(1.0F, 1.0F, 1.0F, 1.0F);
        GL11.glPopAttrib();
    }

    /**
     * モデル選択ボタンの右横に独立配置するお気に入りトグルボタン（{@code ☆} / {@code ★}）の当たり判定。
     */
    public static boolean isMouseOverSideStarButton(int btnRightX, int btnTopY, int btnHeight,
            int mouseX, int mouseY) {
        int bx = btnRightX + SIDE_STAR_GAP;
        int by = btnTopY + (btnHeight - SIDE_STAR_SIZE) / 2;
        return mouseX >= bx && mouseX < bx + SIDE_STAR_SIZE && mouseY >= by && mouseY < by + SIDE_STAR_SIZE;
    }

    /**
     * モデル選択ボタンの右横に独立した {@code ☆} / {@code ★} ボタンを描画する。
     */
    public static void drawSideStarButton(FontRenderer font, int btnRightX, int btnTopY, int btnHeight,
            boolean isFavorite, int mouseX, int mouseY) {
        if (font == null) {
            return;
        }
        int bx = btnRightX + SIDE_STAR_GAP;
        int by = btnTopY + (btnHeight - SIDE_STAR_SIZE) / 2;
        boolean hovered = mouseX >= bx && mouseX < bx + SIDE_STAR_SIZE
                && mouseY >= by && mouseY < by + SIDE_STAR_SIZE;

        GL11.glPushAttrib(GL11.GL_ENABLE_BIT | GL11.GL_COLOR_BUFFER_BIT);
        GL11.glDisable(GL11.GL_LIGHTING);
        GL11.glDisable(GL11.GL_DEPTH_TEST);
        GL11.glEnable(GL11.GL_BLEND);

        int borderColor;
        int bgColor;
        int textColor;
        String symbol;
        if (isFavorite) {
            borderColor = hovered ? CrossTieUiTheme.ARGB_ACCENT_SECONDARY : CrossTieUiTheme.ARGB_ACCENT_PRIMARY;
            bgColor = CrossTieUiTheme.ARGB_BG_PANEL;
            textColor = RGB_PIN_GOLD;
            symbol = "★";
        } else {
            borderColor = hovered ? CrossTieUiTheme.ARGB_ACCENT_PRIMARY : CrossTieUiTheme.ARGB_BORDER;
            bgColor = hovered ? CrossTieUiTheme.ARGB_BG_PANEL : 0x99181C20;
            textColor = hovered ? CrossTieUiTheme.RGB_ACCENT_SECONDARY : CrossTieUiTheme.RGB_TEXT_MUTED;
            symbol = "☆";
        }

        Gui.drawRect(bx, by, bx + SIDE_STAR_SIZE, by + SIDE_STAR_SIZE, borderColor);
        Gui.drawRect(bx + 1, by + 1, bx + SIDE_STAR_SIZE - 1, by + SIDE_STAR_SIZE - 1, bgColor);

        int sw = font.getStringWidth(symbol);
        int tx = bx + (SIDE_STAR_SIZE - sw) / 2;
        int ty = by + (SIDE_STAR_SIZE - font.FONT_HEIGHT) / 2 + 1;
        font.drawStringWithShadow(symbol, tx, ty, textColor);

        GL11.glColor4f(1.0F, 1.0F, 1.0F, 1.0F);
        GL11.glPopAttrib();
    }

    public static void playClickSound() {
        try {
            Minecraft mc = Minecraft.getMinecraft();
            if (mc != null && mc.getSoundHandler() != null) {
                mc.getSoundHandler().playSound(PositionedSoundRecord.func_147674_a(CLICK_SOUND, 1.0F));
            }
        } catch (Throwable ignored) {
        }
    }
}
