package net.suzumiya.crosstie.gui;

import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.resources.I18n;
import net.suzumiya.crosstie.client.ui.CrossTieUiTheme;
import org.lwjgl.opengl.GL11;

import java.util.List;

public class GuiWarningScreen extends GuiScreen {
    private final GuiScreen parentScreen;
    private final String warningMessage;

    public GuiWarningScreen(GuiScreen parentScreen, String warningMessage) {
        this.parentScreen = parentScreen;
        this.warningMessage = warningMessage != null ? warningMessage : "";
    }

    @SuppressWarnings("unchecked")
    @Override
    public void initGui() {
        this.buttonList.clear();
        int maxTextWidth = Math.max(160, Math.min(340, this.width - 60));
        List<String> lines = this.fontRendererObj.listFormattedStringToWidth(this.warningMessage, maxTextWidth);
        int textBlockHeight = lines.size() * (this.fontRendererObj.FONT_HEIGHT + 3);
        int panelHeight = Math.max(88, textBlockHeight + 56);
        int panelBottom = (this.height + panelHeight) / 2;
        int btnY = Math.min(this.height - 28, panelBottom + 12);
        this.buttonList.add(new GuiButton(0, this.width / 2 - 100, btnY, 200, 20, I18n.format("gui.back")));
    }

    @Override
    protected void actionPerformed(GuiButton button) {
        if (button.id == 0) {
            this.mc.displayGuiScreen(this.parentScreen);
        }
    }

    @Override
    protected void keyTyped(char typedChar, int keyCode) {
        if (keyCode == 1) { // ESC で親画面に戻る
            this.mc.displayGuiScreen(this.parentScreen);
            return;
        }
        super.keyTyped(typedChar, keyCode);
    }

    @SuppressWarnings("unchecked")
    @Override
    public void drawScreen(int mouseX, int mouseY, float partialTicks) {
        this.drawDefaultBackground();

        int maxTextWidth = Math.max(160, Math.min(340, this.width - 60));
        List<String> lines = this.fontRendererObj.listFormattedStringToWidth(this.warningMessage, maxTextWidth);
        int lineStep = this.fontRendererObj.FONT_HEIGHT + 3;
        int textBlockHeight = lines.size() * lineStep;

        int panelWidth = maxTextWidth + 32;
        int panelHeight = Math.max(88, textBlockHeight + 56);
        int panelLeft = (this.width - panelWidth) / 2;
        int panelTop = (this.height - panelHeight) / 2;
        int panelRight = panelLeft + panelWidth;
        int panelBottom = panelTop + panelHeight;

        // CrossTie 共通ダークカードパネル + 警告アクセントライン
        drawRect(panelLeft - 1, panelTop - 1, panelRight + 1, panelBottom + 1, CrossTieUiTheme.ARGB_BORDER);
        drawRect(panelLeft, panelTop, panelRight, panelBottom, CrossTieUiTheme.ARGB_BG_PANEL_TRANSLUCENT);
        drawRect(panelLeft, panelTop, panelRight, panelTop + 3, CrossTieUiTheme.ARGB_DANGER);

        // 警告タイトル
        String title = I18n.format("crosstie.gui.warning.title");
        GL11.glPushMatrix();
        GL11.glScalef(1.3F, 1.3F, 1.0F);
        this.drawCenteredString(this.fontRendererObj, title,
                (int) ((this.width / 2.0F) / 1.3F),
                (int) ((panelTop + 14) / 1.3F),
                0xFF6B6B);
        GL11.glPopMatrix();

        // 区切り線
        drawRect(panelLeft + 16, panelTop + 34, panelRight - 16, panelTop + 35,
                CrossTieUiTheme.ARGB_ACCENT_SECONDARY_TRANSLUCENT);

        // 自動折り返し本文
        int startY = panelTop + 44;
        for (int i = 0; i < lines.size(); i++) {
            this.drawCenteredString(this.fontRendererObj, lines.get(i),
                    this.width / 2, startY + i * lineStep, CrossTieUiTheme.RGB_TEXT_PRIMARY);
        }

        super.drawScreen(mouseX, mouseY, partialTicks);
    }
}
