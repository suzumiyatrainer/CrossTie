package net.suzumiya.crosstie.mixins.rtm;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import jp.ngt.ngtlib.gui.GuiButtonCustom;
import jp.ngt.ngtlib.gui.GuiScreenCustom;
import jp.ngt.ngtlib.gui.GuiTextFieldCustom;
import jp.ngt.rtm.gui.GuiButtonSelectTexture;
import jp.ngt.rtm.gui.GuiSelectModel;
import jp.ngt.rtm.modelpack.texture.ITextureHolder;
import jp.ngt.rtm.modelpack.texture.TextureProperty;
import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.resources.I18n;
import net.minecraft.util.MathHelper;
import net.suzumiya.crosstie.CrossTieConfig;
import net.suzumiya.crosstie.client.gui.CrossTieModelSearchMatcher;
import net.suzumiya.crosstie.client.gui.CrossTieTooltipRenderer;
import net.suzumiya.crosstie.client.gui.GuiFilterTabBar;
import net.suzumiya.crosstie.client.gui.HeldItemTextureHolder;
import net.suzumiya.crosstie.client.gui.ModelGuiPreferenceStore;
import net.suzumiya.crosstie.client.gui.TexturePropertyTooltipBuilder;
import net.suzumiya.crosstie.client.ui.CrossTieUiTheme;
import net.suzumiya.crosstie.network.CrossTiePacketHandler;
import net.suzumiya.crosstie.network.MessageSelectItemTexture;
import org.lwjgl.input.Mouse;
import org.lwjgl.opengl.GL11;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Overwrite;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * {@link jp.ngt.rtm.gui.GuiSelectTexture}（看板・旗・線路標識選択 GUI）の
 * 仮想スクロール最適化・左寄り 7 列リサイズ・統一検索ボックス・右端スライドバー（B-4）、
 * お気に入り・最近使った履歴タブ（B-8）、実寸・フレーム数ツールチップ（B-9）統合 Mixin。
 */
@SideOnly(Side.CLIENT)
@Mixin(targets = "jp.ngt.rtm.gui.GuiSelectTexture")
public abstract class GuiSelectTexturePagingMixin extends GuiScreenCustom {

    @Unique
    private static final int CROSSTIE$FIXED_COLUMNS = 7;
    @Unique
    private static final int CROSSTIE$MARGIN_LEFT = 8;
    @Unique
    private static final int CROSSTIE$RIGHT_RESERVE = 215;
    @Unique
    private static final int CROSSTIE$GAP_X = 4;
    @Unique
    private static final int CROSSTIE$TOP_PADDING = 6;
    @Unique
    private static final int CROSSTIE$BTN_ID_COLOR = 100000;
    @Unique
    private static final int CROSSTIE$BTN_ID_DATAMAP = 100001;

    @Shadow(remap = false)
    public ITextureHolder<?> holder;

    @Shadow(remap = false)
    private List<TextureProperty> properties;

    @Shadow(remap = false)
    private int currentScroll;

    @Shadow(remap = false)
    private int prevScroll;

    @Shadow(remap = false)
    private int uCount;

    @Shadow(remap = false)
    private int vCount;

    @Shadow(remap = false)
    private int SPACING_TEXT_Y;

    @Unique
    private List<TextureProperty> crosstie$filteredProperties;
    @Unique
    private int crosstie$cellW;
    @Unique
    private int crosstie$cellH;
    @Unique
    private int crosstie$offsetX;
    @Unique
    private int crosstie$spacingY;
    @Unique
    private GuiTextFieldCustom crosstie$searchField;
    @Unique
    private GuiTextFieldCustom crosstie$nameField;
    @Unique
    private GuiTextFieldCustom crosstie$argField;
    @Unique
    private GuiButtonCustom crosstie$colorButton;
    @Unique
    private GuiButtonCustom crosstie$dataMapButton;
    @Unique
    private String crosstie$lastSearch = "";
    @Unique
    private boolean crosstie$wasClicking = false;
    @Unique
    private final GuiFilterTabBar crosstie$tabBar = new GuiFilterTabBar();

    @Unique
    private String crosstie$getCategoryKey() {
        return ModelGuiPreferenceStore.categoryFor(this.holder != null ? this.holder.getType() : null);
    }

    /**
     * 左寄り 7 列レイアウト・右上共通ボックス群・仮想スクロールの初期化。
     *
     * @author CrossTie
     * @reason 大量テクスチャ時の仮想スクロールと GuiSelectModel 準拠の統一 UI 化
     */
    @Overwrite
    @SuppressWarnings({ "unchecked", "deprecation" })
    public void initGui() {
        super.initGui();
        this.buttonList.clear();

        if (this.crosstie$filteredProperties == null) {
            this.crosstie$filteredProperties = new ArrayList<>();
        }

        // 右上ボックス群（GuiSelectModel / 画像 2 と同一レイアウト・枠線めり込み防止のため argField 幅 98）
        String prevSearch = this.crosstie$lastSearch != null ? this.crosstie$lastSearch : "";
        this.crosstie$nameField = this.setTextField(this.width - 205, 5, 120, 20, "").addTips("Custom Name");
        this.crosstie$nameField.setEnabled(false);
        this.crosstie$argField = this.setTextField(this.width - 205, 30, 98, 20, "").addTips("Custom Parameters");
        this.crosstie$argField.setEnabled(false);
        this.crosstie$searchField = this.setTextField(this.width - 80, 5, 60, 20, prevSearch)
                .addTips(CrossTieModelSearchMatcher.SEARCH_TOOLTIP);

        this.crosstie$dataMapButton = new GuiButtonCustom(CROSSTIE$BTN_ID_DATAMAP, this.width - 105, 30, 20, 20, " ",
                this).addTips("DataMap");
        this.crosstie$colorButton = new GuiButtonCustom(CROSSTIE$BTN_ID_COLOR, this.width - 80, 30, 40, 20, "0xffffff",
                this).addTips("Select Color");

        // 左寄り 7 列（右端を width - 215 付近に収める）
        int availW = Math.max(140, (this.width - CROSSTIE$RIGHT_RESERVE) - CROSSTIE$MARGIN_LEFT);
        int cellW = Math.max(16, (availW - CROSSTIE$GAP_X * (CROSSTIE$FIXED_COLUMNS - 1)) / CROSSTIE$FIXED_COLUMNS);
        int origH = !this.properties.isEmpty() ? this.properties.get(0).getVHeightInGui() : 64;
        int cellH = Math.max(16, Math.min(origH, cellW));
        int spacingY = Math.max(24, Math.min(this.SPACING_TEXT_Y, 36));

        this.uCount = CROSSTIE$FIXED_COLUMNS;
        this.vCount = Math.max(1, (this.height - CROSSTIE$TOP_PADDING) / (cellH + spacingY));
        this.crosstie$cellW = cellW;
        this.crosstie$cellH = cellH;
        this.crosstie$offsetX = CROSSTIE$MARGIN_LEFT;
        this.crosstie$spacingY = spacingY;

        this.crosstie$applyFilter(false);
    }

    @Unique
    private int crosstie$getMaxScrollRow() {
        int size = this.crosstie$filteredProperties != null ? this.crosstie$filteredProperties.size() : 0;
        int totalRows = (size + this.uCount - 1) / Math.max(1, this.uCount);
        return Math.max(0, totalRows - this.vCount);
    }

    @Unique
    private void crosstie$applyFilter(boolean resetScroll) {
        if (this.crosstie$filteredProperties == null) {
            this.crosstie$filteredProperties = new ArrayList<>();
        }
        this.crosstie$filteredProperties.clear();

        String query = this.crosstie$searchField != null ? this.crosstie$searchField.getText() : "";
        boolean favEnabled = CrossTieConfig.enableModelGuiFavoritesAndHistory;
        GuiFilterTabBar.Tab activeTab = favEnabled ? this.crosstie$tabBar.getActiveTab() : GuiFilterTabBar.Tab.ALL;
        String category = this.crosstie$getCategoryKey();

        if (activeTab == GuiFilterTabBar.Tab.RECENT) {
            Map<String, TextureProperty> byKey = new HashMap<>(this.properties.size());
            for (int i = 0; i < this.properties.size(); i++) {
                TextureProperty prop = this.properties.get(i);
                if (prop != null && prop.texture != null) {
                    byKey.put(prop.texture, prop);
                }
            }
            List<String> recentIds = ModelGuiPreferenceStore.getRecentList(category);
            for (int i = 0; i < recentIds.size(); i++) {
                TextureProperty prop = byKey.get(recentIds.get(i));
                if (prop == null) {
                    continue;
                }
                String displayName = prop.displayName != null ? prop.displayName : "";
                String baseName = CrossTieModelSearchMatcher.extractTextureBaseName(prop.texture);
                if (CrossTieModelSearchMatcher.matches(displayName, baseName, "", query)) {
                    this.crosstie$filteredProperties.add(prop);
                }
            }
        } else {
            for (int i = 0; i < this.properties.size(); i++) {
                TextureProperty prop = this.properties.get(i);
                if (prop == null) {
                    continue;
                }
                if (activeTab == GuiFilterTabBar.Tab.FAVORITES
                        && !ModelGuiPreferenceStore.isFavorite(category, prop.texture)) {
                    continue;
                }
                String displayName = prop.displayName != null ? prop.displayName : "";
                String baseName = CrossTieModelSearchMatcher.extractTextureBaseName(prop.texture);
                if (CrossTieModelSearchMatcher.matches(displayName, baseName, "", query)) {
                    this.crosstie$filteredProperties.add(prop);
                }
            }
            if (activeTab == GuiFilterTabBar.Tab.FAVORITES) {
                this.crosstie$filteredProperties.sort(Comparator.comparing(
                        p -> p.displayName != null ? p.displayName : (p.texture != null ? p.texture : "")));
            }
        }

        if (resetScroll) {
            this.currentScroll = 0;
        }
        int maxScroll = this.crosstie$getMaxScrollRow();
        if (this.currentScroll < 0) {
            this.currentScroll = 0;
        } else if (this.currentScroll > maxScroll) {
            this.currentScroll = maxScroll;
        }
        this.prevScroll = this.currentScroll;

        if (CrossTieConfig.signboardGuiPagingEnabled) {
            this.crosstie$buildPage(this.currentScroll);
        } else {
            this.crosstie$buildAll();
        }
    }

    @Inject(method = { "actionPerformed", "func_146284_a" }, at = @At("HEAD"), cancellable = true, require = 0)
    private void crosstie$onActionPerformed(GuiButton guibutton, CallbackInfo ci) {
        if (guibutton == null) {
            return;
        }
        if (guibutton.id == CROSSTIE$BTN_ID_COLOR || guibutton.id == CROSSTIE$BTN_ID_DATAMAP) {
            ci.cancel();
            return;
        }
        if (CrossTieConfig.enableModelGuiFavoritesAndHistory && guibutton instanceof GuiButtonSelectTexture) {
            TextureProperty prop = ((GuiButtonSelectTexture) guibutton).property;
            if (prop != null && prop.texture != null) {
                ModelGuiPreferenceStore.recordRecent(this.crosstie$getCategoryKey(), prop.texture);
            }
        }
        // B-6: 空中右クリックで開いた手持ちアイテム用テクスチャ選択時は専用パケットで同期して閉じる
        if (this.holder instanceof HeldItemTextureHolder && guibutton instanceof GuiButtonSelectTexture) {
            TextureProperty prop = ((GuiButtonSelectTexture) guibutton).property;
            if (prop != null && prop.texture != null && !prop.texture.isEmpty()) {
                CrossTiePacketHandler.INSTANCE.sendToServer(new MessageSelectItemTexture(prop.texture));
            }
            if (this.mc != null) {
                this.mc.displayGuiScreen(null);
            }
            ci.cancel();
        }
    }

    @Override
    protected void mouseClicked(int mouseX, int mouseY, int mouseButton) {
        if (CrossTieConfig.enableModelGuiFavoritesAndHistory) {
            if (this.crosstie$tabBar.handleClick(this.width, mouseX, mouseY, mouseButton)) {
                this.crosstie$applyFilter(true);
                return;
            }
            if (mouseButton == 1) {
                GuiButtonSelectTexture hovered = this.crosstie$findHoveredTextureButton(mouseX, mouseY);
                if (hovered != null && hovered.property != null && hovered.property.texture != null) {
                    ModelGuiPreferenceStore.toggleFavorite(this.crosstie$getCategoryKey(), hovered.property.texture);
                    GuiFilterTabBar.playClickSound();
                    if (this.crosstie$tabBar.getActiveTab() == GuiFilterTabBar.Tab.FAVORITES) {
                        this.crosstie$applyFilter(false);
                    }
                    return;
                }
            }
        }
        super.mouseClicked(mouseX, mouseY, mouseButton);
    }

    /**
     * {@link GuiScreenCustom#drawScreen} から確実に呼び出される背景描画フック。
     * スライドバーのドラッグ処理・スライドバー本体・カラーパレットを {@link GuiSelectModel} と同一方式で描画する。
     */
    @Override
    protected void drawGuiContainerBackgroundLayer(float partialTicks, int mouseX, int mouseY) {
        boolean clickIsAvailable = mouseX < this.width && mouseX >= this.width - 16;
        if (Mouse.isButtonDown(0) && (this.crosstie$wasClicking || clickIsAvailable)) {
            this.crosstie$wasClicking = true;
            int maxScroll = this.crosstie$getMaxScrollRow();
            if (maxScroll > 0) {
                int clampedY = Math.max(8, Math.min(mouseY, this.height - 8));
                float ratio = (float) (clampedY - 8) / (float) Math.max(1, this.height - 16);
                int targetScroll = MathHelper.floor_float(ratio * (maxScroll + 1));
                targetScroll = Math.max(0, Math.min(maxScroll, targetScroll));
                if (targetScroll != this.currentScroll) {
                    this.prevScroll = this.currentScroll;
                    this.currentScroll = targetScroll;
                    this.crosstie$rebuildButtons();
                }
            }
        } else {
            this.crosstie$wasClicking = false;
        }

        GL11.glColor4f(1.0F, 1.0F, 1.0F, 1.0F);
        if (this.crosstie$filteredProperties != null && !this.crosstie$filteredProperties.isEmpty()) {
            this.crosstie$drawScrollBar(mouseY);
        }
        this.crosstie$drawColorPallet();
    }

    @Inject(method = { "drawScreen", "func_73863_a" }, at = @At("TAIL"), require = 0)
    private void crosstie$drawOverlaysAndTooltip(int mouseX, int mouseY, float partialTicks, CallbackInfo ci) {
        boolean favEnabled = CrossTieConfig.enableModelGuiFavoritesAndHistory;
        String category = this.crosstie$getCategoryKey();

        if (favEnabled) {
            this.crosstie$tabBar.draw(this.fontRendererObj, this.width, mouseX, mouseY);

            // 可視のテクスチャボタンにお気に入り ★ バッジを描画
            for (int i = 0; i < this.buttonList.size(); i++) {
                Object obj = this.buttonList.get(i);
                if (!(obj instanceof GuiButtonSelectTexture)) {
                    continue;
                }
                GuiButtonSelectTexture btn = (GuiButtonSelectTexture) obj;
                if (btn.yPosition + btn.height < 0 || btn.yPosition > this.height) {
                    continue;
                }
                if (btn.property != null && ModelGuiPreferenceStore.isFavorite(category, btn.property.texture)) {
                    GuiFilterTabBar.drawStarBadge(this.fontRendererObj, btn.xPosition + btn.width, btn.yPosition);
                }
            }

            if (this.crosstie$filteredProperties != null && this.crosstie$filteredProperties.isEmpty()) {
                GuiFilterTabBar.Tab tab = this.crosstie$tabBar.getActiveTab();
                int centerX = Math.max(80, (this.width - CROSSTIE$RIGHT_RESERVE) / 2);
                if (tab == GuiFilterTabBar.Tab.FAVORITES) {
                    this.drawCenteredString(this.fontRendererObj,
                            I18n.format("crosstie.gui.modelSelect.emptyFav"),
                            centerX, this.height / 2 - 4, CrossTieUiTheme.RGB_TEXT_MUTED);
                } else if (tab == GuiFilterTabBar.Tab.RECENT) {
                    this.drawCenteredString(this.fontRendererObj,
                            I18n.format("crosstie.gui.modelSelect.emptyRecent"),
                            centerX, this.height / 2 - 4, CrossTieUiTheme.RGB_TEXT_MUTED);
                }
            }
        }

        // B-9: 実寸サイズ・フレーム数・属性ツールチップ描画
        if (CrossTieConfig.enableTextureGuiTooltip) {
            GuiButtonSelectTexture hovered = this.crosstie$findHoveredTextureButton(mouseX, mouseY);
            if (hovered != null && hovered.property != null) {
                boolean isFav = favEnabled && ModelGuiPreferenceStore.isFavorite(category, hovered.property.texture);
                List<CrossTieTooltipRenderer.Line> tipLines = TexturePropertyTooltipBuilder.build(
                        hovered.property, isFav, favEnabled);
                CrossTieTooltipRenderer.drawTooltip(tipLines, mouseX, mouseY,
                        this.width, this.height, this.fontRendererObj);
            }
        }
    }

    @Unique
    private GuiButtonSelectTexture crosstie$findHoveredTextureButton(int mouseX, int mouseY) {
        // 右上コントロール群・タブバー・右端スライドバー上ではテクスチャホバーを抑止
        if (mouseX >= this.width - 16) {
            return null;
        }
        if (mouseX >= this.width - 210 && mouseY <= GuiFilterTabBar.BAR_Y + GuiFilterTabBar.BAR_HEIGHT + 4) {
            return null;
        }
        for (int i = 0; i < this.buttonList.size(); i++) {
            Object obj = this.buttonList.get(i);
            if (!(obj instanceof GuiButtonSelectTexture)) {
                continue;
            }
            GuiButtonSelectTexture btn = (GuiButtonSelectTexture) obj;
            if (btn.yPosition + btn.height + this.crosstie$spacingY < 0 || btn.yPosition > this.height) {
                continue;
            }
            int padX = Math.max(0, (this.crosstie$cellW - btn.width) / 2);
            int left = btn.xPosition - padX;
            int right = left + this.crosstie$cellW;
            int top = btn.yPosition;
            int bottom = btn.yPosition + btn.height + Math.min(this.crosstie$spacingY, 26);
            if (mouseX >= left && mouseX < right && mouseY >= top && mouseY < bottom) {
                return btn;
            }
        }
        return null;
    }

    @Unique
    private void crosstie$drawColorPallet() {
        Tessellator tess = Tessellator.instance;
        GL11.glDisable(GL11.GL_TEXTURE_2D);
        GL11.glColor4f(1.0F, 1.0F, 1.0F, 1.0F);
        tess.startDrawingQuads();
        tess.setColorOpaque_I(0xFFFFFF);
        tess.addVertex(this.width - 20, 50, this.zLevel);
        tess.addVertex(this.width - 20, 30, this.zLevel);
        tess.addVertex(this.width - 40, 30, this.zLevel);
        tess.addVertex(this.width - 40, 50, this.zLevel);
        tess.draw();
        GL11.glEnable(GL11.GL_TEXTURE_2D);
    }

    @Unique
    private void crosstie$drawScrollBar(int mouseY) {
        Tessellator tessellator = Tessellator.instance;

        GL11.glDisable(GL11.GL_TEXTURE_2D);
        GL11.glColor4f(1.0F, 1.0F, 1.0F, 1.0F);
        tessellator.startDrawingQuads();
        tessellator.setColorOpaque_I(0xFFFFFF);
        tessellator.addVertex(this.width - 7, this.height - 8, this.zLevel);
        tessellator.addVertex(this.width - 7, 8.0D, this.zLevel);
        tessellator.addVertex(this.width - 9, 8.0D, this.zLevel);
        tessellator.addVertex(this.width - 9, this.height - 8, this.zLevel);
        tessellator.draw();
        GL11.glEnable(GL11.GL_TEXTURE_2D);

        int maxScroll = this.crosstie$getMaxScrollRow();
        int buttonY = 0;
        if (this.crosstie$wasClicking) {
            buttonY = (mouseY < 8 ? 8 : Math.min(mouseY, this.height - 8)) - 8;
        } else if (maxScroll > 0) {
            buttonY = this.currentScroll * (this.height - 16) / maxScroll;
        }

        GL11.glColor4f(1.0F, 1.0F, 1.0F, 1.0F);
        this.mc.getTextureManager().bindTexture(GuiSelectModel.ButtonBlue);
        tessellator.startDrawingQuads();
        tessellator.addVertexWithUV(this.width, buttonY + 16, this.zLevel, 1.0D, 0.0625D);
        tessellator.addVertexWithUV(this.width, buttonY, this.zLevel, 1.0D, 0.0D);
        tessellator.addVertexWithUV(this.width - 16, buttonY, this.zLevel, 0.9375D, 0.0D);
        tessellator.addVertexWithUV(this.width - 16, buttonY + 16, this.zLevel, 0.9375D, 0.0625D);
        tessellator.draw();
    }

    @Override
    protected void keyTyped(char typedChar, int keyCode) {
        super.keyTyped(typedChar, keyCode);
        if (this.crosstie$searchField != null) {
            String current = this.crosstie$searchField.getText();
            if (!current.equals(this.crosstie$lastSearch)) {
                this.crosstie$lastSearch = current;
                this.crosstie$applyFilter(true);
            }
        }
    }

    /**
     * ホイール入力をフィルタ結果の最大行数へ正確にクランプする。
     *
     * @author CrossTie
     * @reason 検索結果が変化しても画面外へスクロールしないようにするため
     */
    @Overwrite
    public void handleMouseInput() {
        super.handleMouseInput();
        int scroll = Mouse.getEventDWheel();
        if (scroll != 0) {
            this.prevScroll = this.currentScroll;
            int delta = Integer.compare(scroll, 0);
            int maxScroll = this.crosstie$getMaxScrollRow();
            this.currentScroll = Math.max(0, Math.min(maxScroll, this.currentScroll - delta));
            if (this.currentScroll != this.prevScroll) {
                this.crosstie$rebuildButtons();
            }
        }
    }

    @Inject(method = "renewButton", at = @At("HEAD"), cancellable = true, require = 1, remap = false)
    private void crosstie$renewButtonVirtual(int scroll, CallbackInfo ci) {
        if (!CrossTieConfig.signboardGuiPagingEnabled) {
            return;
        }
        if (this.currentScroll != this.prevScroll) {
            this.crosstie$buildPage(this.currentScroll);
        }
        ci.cancel();
    }

    @Unique
    private void crosstie$rebuildButtons() {
        if (CrossTieConfig.signboardGuiPagingEnabled) {
            this.crosstie$buildPage(this.currentScroll);
        } else {
            this.crosstie$buildAll();
        }
    }

    @Unique
    @SuppressWarnings("unchecked")
    private void crosstie$addFixedRightButtons() {
        if (this.crosstie$dataMapButton != null) {
            this.buttonList.add(this.crosstie$dataMapButton);
        }
        if (this.crosstie$colorButton != null) {
            this.buttonList.add(this.crosstie$colorButton);
        }
    }

    @SuppressWarnings("unchecked")
    @Unique
    private void crosstie$buildPage(int scrollRow) {
        this.buttonList.clear();
        this.crosstie$addFixedRightButtons();

        final int x = this.crosstie$cellW;
        final int y = this.crosstie$cellH;
        final int stepX = x + CROSSTIE$GAP_X;
        final int rows = this.vCount + 1;
        final List<TextureProperty> list = this.crosstie$filteredProperties;
        if (list == null || list.isEmpty()) {
            return;
        }

        for (int v = 0; v < rows; v++) {
            final int row = scrollRow + v;
            for (int u = 0; u < this.uCount; u++) {
                final int index = row * this.uCount + u;
                if (index >= list.size()) {
                    return;
                }

                final TextureProperty prop = list.get(index);
                final float scale = (prop.width > prop.height) ? (float) x / Math.max(1.0F, prop.width)
                        : (float) y / Math.max(1.0F, prop.height);
                final int w = Math.max(4, (int) (prop.width * scale));
                final int h = Math.max(4, (int) (prop.height * scale));
                final int xPos = stepX * u + ((x - w) / 2) + this.crosstie$offsetX;
                final int yPos = CROSSTIE$TOP_PADDING + (y * v + (v * this.crosstie$spacingY)) + ((y - h) / 2);
                this.buttonList.add(new GuiButtonSelectTexture(index, xPos, yPos, w, h, prop));
            }
        }
    }

    @SuppressWarnings("unchecked")
    @Unique
    private void crosstie$buildAll() {
        this.buttonList.clear();
        this.crosstie$addFixedRightButtons();

        final int x = this.crosstie$cellW;
        final int y = this.crosstie$cellH;
        final int stepX = x + CROSSTIE$GAP_X;
        final List<TextureProperty> list = this.crosstie$filteredProperties;
        if (list == null || list.isEmpty()) {
            return;
        }
        final int yCount = (list.size() + this.uCount - 1) / this.uCount;

        for (int v = 0; v < yCount; v++) {
            for (int u = 0; u < this.uCount; u++) {
                final int index = v * this.uCount + u;
                if (index >= list.size()) {
                    return;
                }

                final TextureProperty prop = list.get(index);
                final float scale = (prop.width > prop.height) ? (float) x / Math.max(1.0F, prop.width)
                        : (float) y / Math.max(1.0F, prop.height);
                final int w = Math.max(4, (int) (prop.width * scale));
                final int h = Math.max(4, (int) (prop.height * scale));
                final int xPos = stepX * u + ((x - w) / 2) + this.crosstie$offsetX;
                final int yPos = CROSSTIE$TOP_PADDING
                        + (y * (v - this.currentScroll) + ((v - this.currentScroll) * this.crosstie$spacingY))
                        + ((y - h) / 2);
                this.buttonList.add(new GuiButtonSelectTexture(index, xPos, yPos, w, h, prop));
            }
        }
    }
}
