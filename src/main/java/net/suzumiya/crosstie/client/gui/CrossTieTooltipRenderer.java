package net.suzumiya.crosstie.client.gui;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import net.minecraft.client.gui.FontRenderer;
import net.minecraft.client.gui.Gui;
import net.suzumiya.crosstie.client.ui.CrossTieUiTheme;
import org.lwjgl.opengl.GL11;

import java.util.List;

/**
 * {@link CrossTieUiTheme} 準拠のダークツールチップ描画ヘルパー。
 */
@SideOnly(Side.CLIENT)
public final class CrossTieTooltipRenderer {

    public static final class Line {
        public final String text;
        public final int color;

        public Line(String text, int color) {
            this.text = text != null ? text : "";
            this.color = color;
        }
    }

    private CrossTieTooltipRenderer() {
    }

    public static void drawTooltip(List<Line> lines, int mouseX, int mouseY,
            int screenWidth, int screenHeight, FontRenderer font) {
        if (lines == null || lines.isEmpty() || font == null) {
            return;
        }

        int maxW = 0;
        for (int i = 0; i < lines.size(); i++) {
            int w = font.getStringWidth(lines.get(i).text);
            if (w > maxW) {
                maxW = w;
            }
        }

        final int padX = 6;
        final int padY = 5;
        final int lineGap = 2;
        int boxW = maxW + padX * 2;
        int boxH = padY * 2 + lines.size() * font.FONT_HEIGHT + Math.max(0, lines.size() - 1) * lineGap;
        if (lines.size() > 1) {
            boxH += 3; // 見出し下の余白
        }

        int x = mouseX + 12;
        int y = mouseY - 12;

        if (x + boxW + 4 > screenWidth) {
            x = mouseX - 12 - boxW;
        }
        if (x < 4) {
            x = 4;
        }
        if (y + boxH + 4 > screenHeight) {
            y = screenHeight - boxH - 4;
        }
        if (y < 4) {
            y = 4;
        }

        GL11.glPushAttrib(GL11.GL_ENABLE_BIT | GL11.GL_COLOR_BUFFER_BIT);
        GL11.glPushMatrix();
        GL11.glTranslatef(0.0F, 0.0F, 300.0F);
        GL11.glDisable(GL11.GL_LIGHTING);
        GL11.glDisable(GL11.GL_DEPTH_TEST);
        GL11.glEnable(GL11.GL_BLEND);

        // 外枠 + ダーク背景 + 上端アクセントライン
        Gui.drawRect(x - 1, y - 1, x + boxW + 1, y + boxH + 1, CrossTieUiTheme.ARGB_BORDER);
        Gui.drawRect(x, y, x + boxW, y + boxH, CrossTieUiTheme.ARGB_BG_DARK_TRANSLUCENT);
        Gui.drawRect(x, y, x + boxW, y + 1, CrossTieUiTheme.ARGB_ACCENT_PRIMARY);

        int drawY = y + padY;
        for (int i = 0; i < lines.size(); i++) {
            Line line = lines.get(i);
            font.drawStringWithShadow(line.text, x + padX, drawY, line.color);
            drawY += font.FONT_HEIGHT + lineGap;
            if (i == 0 && lines.size() > 1) {
                Gui.drawRect(x + padX, drawY, x + boxW - padX, drawY + 1,
                        CrossTieUiTheme.ARGB_ACCENT_SECONDARY_TRANSLUCENT);
                drawY += 3;
            }
        }

        GL11.glColor4f(1.0F, 1.0F, 1.0F, 1.0F);
        GL11.glPopMatrix();
        GL11.glPopAttrib();
    }
}
