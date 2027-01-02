package net.suzumiya.crosstie.mixins.rtm;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import jp.ngt.ngtlib.gui.GuiTextFieldCustom;
import jp.ngt.rtm.gui.GuiButtonSelectModel;
import jp.ngt.rtm.gui.GuiSelectModel;
import jp.ngt.rtm.modelpack.IModelSelector;
import jp.ngt.rtm.modelpack.modelset.IModelSetClient;
import jp.ngt.rtm.modelpack.modelset.ModelSetBase;
import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.gui.GuiTextField;
import net.minecraft.client.resources.I18n;
import net.suzumiya.crosstie.CrossTieConfig;
import net.suzumiya.crosstie.client.gui.CrossTieModelSearchMatcher;
import net.suzumiya.crosstie.client.gui.GuiFilterTabBar;
import net.suzumiya.crosstie.client.gui.ModelGuiPreferenceStore;
import net.suzumiya.crosstie.client.ui.CrossTieUiTheme;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * {@link GuiSelectModel} の検索ボックス強化（B-5）および
 * お気に入り・最近使った履歴タブ（B-8）を統合するクライアント専用 Mixin。
 */
@SideOnly(Side.CLIENT)
@Mixin(value = GuiSelectModel.class)
public abstract class GuiSelectModelSearchMixin extends GuiScreen {

    @Shadow(remap = false)
    public IModelSelector selector;

    @Shadow(remap = false)
    private List<ModelSetBase> modelListAll;

    @Shadow(remap = false)
    private List<ModelSetBase> modelListSelect;

    @Shadow(remap = false)
    private GuiButtonSelectModel[] selectButtons;

    @Shadow(remap = false)
    private GuiTextField searchField;

    @Shadow(remap = false)
    private int currentScroll;

    @Shadow(remap = false)
    private void resetButtonPos() {
    }

    @Shadow(remap = false)
    private void resetModelList() {
    }

    @Unique
    private final GuiFilterTabBar crosstie$tabBar = new GuiFilterTabBar();

    @Unique
    private String crosstie$getCategoryKey() {
        return ModelGuiPreferenceStore.categoryFor(this.selector);
    }

    @Inject(method = { "initGui", "func_73866_w_" }, at = @At("TAIL"), require = 0)
    private void crosstie$updateSearchTooltip(CallbackInfo ci) {
        if (this.searchField instanceof GuiTextFieldCustom) {
            ((GuiTextFieldCustom) this.searchField).addTips(CrossTieModelSearchMatcher.SEARCH_TOOLTIP);
        }
    }

    @SuppressWarnings("unchecked")
    @Inject(method = "resetModelList", at = @At("HEAD"), cancellable = true, remap = false)
    private void crosstie$resetModelListEnhanced(CallbackInfo ci) {
        if (this.selectButtons != null) {
            this.buttonList.removeAll(Arrays.asList(this.selectButtons));
        }
        this.modelListSelect.clear();
        this.currentScroll = 0;

        String keyword = this.searchField != null ? this.searchField.getText() : "";
        boolean favEnabled = CrossTieConfig.enableModelGuiFavoritesAndHistory;
        GuiFilterTabBar.Tab activeTab = favEnabled ? this.crosstie$tabBar.getActiveTab() : GuiFilterTabBar.Tab.ALL;
        String category = this.crosstie$getCategoryKey();

        if (activeTab == GuiFilterTabBar.Tab.RECENT) {
            Map<String, ModelSetBase> byName = new HashMap<>(this.modelListAll.size());
            for (int i = 0; i < this.modelListAll.size(); i++) {
                ModelSetBase set = this.modelListAll.get(i);
                if (set != null && set.getConfig() != null && set.getConfig().getName() != null) {
                    byName.put(set.getConfig().getName(), set);
                }
            }
            List<String> recentIds = ModelGuiPreferenceStore.getRecentList(category);
            for (int i = 0; i < recentIds.size(); i++) {
                ModelSetBase set = byName.get(recentIds.get(i));
                if (set == null || set.getConfig() == null) {
                    continue;
                }
                if (CrossTieModelSearchMatcher.matches(set.getConfig().getName(), set.getConfig().tags, keyword)) {
                    this.modelListSelect.add(set);
                }
            }
        } else {
            for (int i = 0; i < this.modelListAll.size(); i++) {
                ModelSetBase set = this.modelListAll.get(i);
                if (set == null || set.getConfig() == null) {
                    continue;
                }
                String modelName = set.getConfig().getName();
                if (activeTab == GuiFilterTabBar.Tab.FAVORITES
                        && !ModelGuiPreferenceStore.isFavorite(category, modelName)) {
                    continue;
                }
                if (CrossTieModelSearchMatcher.matches(modelName, set.getConfig().tags, keyword)) {
                    this.modelListSelect.add(set);
                }
            }
            // All タブ・Fav タブともに従来通りの名前順
            this.modelListSelect.sort(Comparator.comparing(o -> o.getConfig().getName()));
        }

        int i0 = (this.height / 2) - 16;
        this.selectButtons = new GuiButtonSelectModel[this.modelListSelect.size()];
        String currentModelName = this.selector != null ? this.selector.getModelName() : "";
        for (int i = 0; i < this.selectButtons.length; i++) {
            ModelSetBase modelSet = this.modelListSelect.get(i);
            String name = modelSet.getConfig().getName();
            this.selectButtons[i] = new GuiButtonSelectModel(i, 10, i0 + 32 * i,
                    (IModelSetClient) modelSet, name, (GuiSelectModel) (Object) this);
            this.buttonList.add(this.selectButtons[i]);
            if (name != null && name.equals(currentModelName)) {
                this.currentScroll = i;
                this.selectButtons[i].isSelected = true;
            }
        }
        this.resetButtonPos();

        this.buttonList.add(new GuiButton(10900, this.width + 36, this.height - 20, 100, 20, "cancel"));
        ci.cancel();
    }

    @Inject(method = { "mouseClicked", "func_73864_a" }, at = @At("HEAD"), cancellable = true, require = 0)
    private void crosstie$onMouseClicked(int mouseX, int mouseY, int mouseButton, CallbackInfo ci) {
        if (!CrossTieConfig.enableModelGuiFavoritesAndHistory) {
            return;
        }
        if (this.crosstie$tabBar.handleClick(this.width, mouseX, mouseY, mouseButton)) {
            this.resetModelList();
            ci.cancel();
            return;
        }
        if (this.selectButtons != null && (mouseButton == 0 || mouseButton == 1)) {
            for (int i = 0; i < this.selectButtons.length && i < this.modelListSelect.size(); i++) {
                GuiButtonSelectModel btn = this.selectButtons[i];
                if (btn == null || !btn.visible) {
                    continue;
                }
                if (btn.yPosition < -32 || btn.yPosition >= this.height + 32) {
                    continue;
                }
                // ボタン右横の独立 ☆/★ ボタン（左・右クリック両対応）
                boolean hitSideStar = GuiFilterTabBar.isMouseOverSideStarButton(
                        btn.xPosition + btn.width, btn.yPosition, btn.height, mouseX, mouseY);
                // ボタン本体右クリックでのお気に入りトグルも維持
                boolean hitBodyRightClick = (mouseButton == 1)
                        && mouseX >= btn.xPosition && mouseX < btn.xPosition + btn.width
                        && mouseY >= btn.yPosition && mouseY < btn.yPosition + btn.height;
                if (hitSideStar || hitBodyRightClick) {
                    ModelSetBase set = this.modelListSelect.get(i);
                    if (set != null && set.getConfig() != null) {
                        ModelGuiPreferenceStore.toggleFavorite(this.crosstie$getCategoryKey(),
                                set.getConfig().getName());
                        GuiFilterTabBar.playClickSound();
                        if (this.crosstie$tabBar.getActiveTab() == GuiFilterTabBar.Tab.FAVORITES) {
                            this.resetModelList();
                        }
                        ci.cancel();
                    }
                    return;
                }
            }
        }
    }

    @Inject(method = { "actionPerformed", "func_146284_a" }, at = @At("HEAD"), require = 0)
    private void crosstie$recordRecentOnSelect(GuiButton button, CallbackInfo ci) {
        if (!CrossTieConfig.enableModelGuiFavoritesAndHistory || button == null) {
            return;
        }
        if (button.id >= 0 && button.id < this.modelListSelect.size()) {
            ModelSetBase set = this.modelListSelect.get(button.id);
            if (set != null && set.getConfig() != null) {
                ModelGuiPreferenceStore.recordRecent(this.crosstie$getCategoryKey(), set.getConfig().getName());
            }
        }
    }

    @Inject(method = { "drawScreen", "func_73863_a" }, at = @At("TAIL"), require = 0)
    private void crosstie$drawFavoritesOverlay(int mouseX, int mouseY, float partialTicks, CallbackInfo ci) {
        if (!CrossTieConfig.enableModelGuiFavoritesAndHistory) {
            return;
        }
        String category = this.crosstie$getCategoryKey();

        // タブバー描画
        this.crosstie$tabBar.draw(this.fontRendererObj, this.width, mouseX, mouseY);

        // 各モデルボタンの右横に独立した ☆ / ★ お気に入りボタンを描画
        if (this.selectButtons != null) {
            for (int i = 0; i < this.selectButtons.length && i < this.modelListSelect.size(); i++) {
                GuiButtonSelectModel btn = this.selectButtons[i];
                if (btn == null || !btn.visible) {
                    continue;
                }
                if (btn.yPosition < -32 || btn.yPosition >= this.height + 32) {
                    continue;
                }
                ModelSetBase set = this.modelListSelect.get(i);
                if (set != null && set.getConfig() != null) {
                    boolean isFav = ModelGuiPreferenceStore.isFavorite(category, set.getConfig().getName());
                    GuiFilterTabBar.drawSideStarButton(
                            this.fontRendererObj,
                            btn.xPosition + btn.width, btn.yPosition, btn.height,
                            isFav, mouseX, mouseY);
                }
            }
        }

        // Fav / Recent が空のときの案内表示
        if (this.modelListSelect.isEmpty()) {
            GuiFilterTabBar.Tab tab = this.crosstie$tabBar.getActiveTab();
            if (tab == GuiFilterTabBar.Tab.FAVORITES) {
                this.fontRendererObj.drawStringWithShadow(
                        I18n.format("crosstie.gui.modelSelect.emptyFav"),
                        14, this.height / 2 - 4, CrossTieUiTheme.RGB_TEXT_MUTED);
            } else if (tab == GuiFilterTabBar.Tab.RECENT) {
                this.fontRendererObj.drawStringWithShadow(
                        I18n.format("crosstie.gui.modelSelect.emptyRecent"),
                        14, this.height / 2 - 4, CrossTieUiTheme.RGB_TEXT_MUTED);
            }
        }
    }
}
