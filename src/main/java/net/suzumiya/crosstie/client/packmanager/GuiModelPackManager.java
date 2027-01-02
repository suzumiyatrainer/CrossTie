package net.suzumiya.crosstie.client.packmanager;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.gui.GuiTextField;
import net.minecraft.client.gui.ScaledResolution;
import net.minecraft.client.resources.I18n;
import net.suzumiya.crosstie.CrossTieConfig;
import net.suzumiya.crosstie.client.gui.CrossTieTooltipRenderer;
import net.suzumiya.crosstie.client.ui.CrossTieUiTheme;
import net.suzumiya.crosstie.diagnostics.PackDiagnosticsScanner;
import net.suzumiya.crosstie.network.CrossTiePacketHandler;
import net.suzumiya.crosstie.network.MessagePackListRequest;
import net.suzumiya.crosstie.packmanager.PackManifestEntry;
import net.suzumiya.crosstie.packmanager.PackUpdateService;
import org.lwjgl.input.Mouse;
import org.lwjgl.opengl.GL11;

import java.awt.Desktop;
import java.io.File;
import java.net.URI;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * D-9: ゲーム内モデルパック管理 GUI（CrossTie ダークテーマ統一）。
 *
 * <ul>
 *   <li>デフォルト＝エクスプローラー風グリッド（画像プレビュー）形式、切替でリスト形式（縦スクロール）</li>
 *   <li>ルート {@code icon.png} カスタムアイコン＋未設定時の 6 色隣接回避 ZIP シルエット</li>
 *   <li>マルチ参加時のクライアント⇔サーバー整合確認＆サーバー環境ビュー</li>
 *   <li>マウスホバーツールチップ・詳細パネル・DL/配布元起動・更新スキップ・テンプレートJSONコピー</li>
 *   <li>クローズ時にバックグラウンド自動差分リロード（D-3）を予約実行</li>
 * </ul>
 */
@SideOnly(Side.CLIENT)
public class GuiModelPackManager extends GuiScreen {

    private enum ScopeTab {
        LOCAL,
        SERVER,
        MISMATCH
    }

    private enum FilterTab {
        ALL,
        UPDATES,
        MANAGED
    }

    private enum ContextAction {
        OPEN_DL,
        OPEN_HOME,
        COPY_URL,
        TOGGLE_MUTE,
        COPY_TEMPLATE,
        REVEAL_FOLDER,
        DISABLE,
        ENABLE,
        DELETE
    }

    private static final class ContextMenuItem {
        final ContextAction action;
        final String label;
        final int color;
        final boolean separatorBefore;

        ContextMenuItem(ContextAction action, String label, int color, boolean separatorBefore) {
            this.action = action;
            this.label = label;
            this.color = color;
            this.separatorBefore = separatorBefore;
        }
    }

    private static final int COLOR_DISABLE = 0xFFA726;
    private static final int COLOR_DELETE = 0xFF5252;
    private static final int CTX_ITEM_H = 16;
    private static final int CTX_SEP_H = 5;
    private static final int CTX_PAD = 4;

    private static final int BTN_CLOSE = 1;
    private static final int BTN_MODS_FOLDER = 2;
    private static final int BTN_REFRESH = 3;
    private static final int BTN_VIEW_MODE = 4;
    private static final int BTN_OPEN_DL = 10;
    private static final int BTN_OPEN_HOME = 11;
    private static final int BTN_COPY_URL = 12;
    private static final int BTN_MUTE_OR_TEMPLATE = 13;

    private static final int GRID_CARD_W = 82;
    private static final int GRID_CARD_H = 100;
    private static final int GRID_GAP = 6;
    private static final int LIST_ROW_H = 30;
    private static final int SCROLLBAR_W = 6;

    private final GuiScreen parentScreen;
    private final PackIconCache iconCache = new PackIconCache();

    private ScopeTab scopeTab;
    private FilterTab filterTab = FilterTab.ALL;
    private boolean gridMode = true;
    private boolean isMultiplayer = false;

    private GuiTextField searchField;
    private GuiButton btnViewMode;
    private GuiButton btnRefresh;
    private GuiButton btnOpenDl;
    private GuiButton btnOpenHome;
    private GuiButton btnCopyUrl;
    private GuiButton btnMuteOrTemplate;

    private List<PackManifestEntry> filteredEntries = new ArrayList<PackManifestEntry>();
    private int[] paletteIndices = new int[0];
    private PackManifestEntry selectedEntry = null;
    private int scrollPx = 0;
    private int maxScrollPx = 0;
    private boolean draggingScrollbar = false;

    private long lastParityTs = -1L;
    private int lastServiceHash = -1;
    private String toastMessage = "";
    private long toastExpireMs = 0L;

    // 右クリックコンテキストメニュー状態
    private PackManifestEntry contextTarget = null;
    private List<ContextMenuItem> contextItems = Collections.emptyList();
    private int contextX = 0;
    private int contextY = 0;
    private int contextW = 0;
    private int contextH = 0;

    // 確認モーダル状態
    private ContextAction confirmAction = null;
    private PackManifestEntry confirmTarget = null;
    private boolean confirmDontAskAgain = false;

    public GuiModelPackManager(GuiScreen parentScreen, boolean openServerView) {
        this.parentScreen = parentScreen;
        this.gridMode = !"LIST".equalsIgnoreCase(CrossTieConfig.packManagerViewMode);
        Minecraft mc = Minecraft.getMinecraft();
        this.isMultiplayer = (mc != null && mc.theWorld != null && !mc.isSingleplayer());
        this.scopeTab = (openServerView && this.isMultiplayer) ? ScopeTab.SERVER : ScopeTab.LOCAL;
    }

    @SuppressWarnings("unchecked")
    @Override
    public void initGui() {
        this.buttonList.clear();

        int topBtnY = 8;
        int right = this.width - 10;
        this.buttonList.add(new GuiButton(BTN_CLOSE, right - 54, topBtnY, 54, 18, I18n.format("gui.done")));
        right -= 58;
        this.buttonList.add(new GuiButton(BTN_MODS_FOLDER, right - 52, topBtnY, 52, 18, "mods"));
        right -= 56;
        this.btnRefresh = new GuiButton(BTN_REFRESH, right - 66, topBtnY, 66, 18,
                I18n.format("crosstie.packmanager.btn_refresh"));
        this.buttonList.add(this.btnRefresh);
        right -= 70;
        this.btnViewMode = new GuiButton(BTN_VIEW_MODE, right - 74, topBtnY, 74, 18, getViewModeLabel());
        this.buttonList.add(this.btnViewMode);

        int barY = this.isMultiplayer ? 52 : 34;
        int searchW = Math.min(160, Math.max(90, this.width / 4));
        this.searchField = new GuiTextField(this.fontRendererObj, this.width - 10 - searchW, barY, searchW, 16);
        this.searchField.setMaxStringLength(80);
        this.searchField.setFocused(false);

        // 右ペイン下部アクションボタン
        int detailX = getListAreaRight() + 10;
        int detailW = this.width - detailX - 10;
        int actY1 = this.height - 46;
        int actY2 = this.height - 24;
        int halfW = Math.max(50, (detailW - 4) / 2);

        this.btnOpenDl = new GuiButton(BTN_OPEN_DL, detailX, actY1, halfW, 18,
                I18n.format("crosstie.packmanager.btn_download"));
        this.btnOpenHome = new GuiButton(BTN_OPEN_HOME, detailX + halfW + 4, actY1, detailW - halfW - 4, 18,
                I18n.format("crosstie.packmanager.btn_homepage"));
        this.btnCopyUrl = new GuiButton(BTN_COPY_URL, detailX, actY2, halfW, 18,
                I18n.format("crosstie.packmanager.btn_copy_url"));
        this.btnMuteOrTemplate = new GuiButton(BTN_MUTE_OR_TEMPLATE, detailX + halfW + 4, actY2,
                detailW - halfW - 4, 18, "");
        this.buttonList.add(this.btnOpenDl);
        this.buttonList.add(this.btnOpenHome);
        this.buttonList.add(this.btnCopyUrl);
        this.buttonList.add(this.btnMuteOrTemplate);

        PackUpdateService.INSTANCE.refreshAsync(false, false, null);
        if (this.isMultiplayer) {
            CrossTiePacketHandler.INSTANCE.sendToServer(new MessagePackListRequest());
        }
        rebuildFilteredList(true);
    }

    @Override
    public void onGuiClosed() {
        super.onGuiClosed();
        this.iconCache.disposeAll();
        PackUpdateJoinNotifier.INSTANCE.scheduleBackgroundDiffReloadOnClose();
    }

    @Override
    public boolean doesGuiPauseGame() {
        return false;
    }

    @Override
    public void updateScreen() {
        super.updateScreen();
        if (this.searchField != null) {
            this.searchField.updateCursorCounter();
        }
        List<PackManifestEntry> current = PackUpdateService.INSTANCE.getEntries();
        int hash = current.hashCode() * 31 + (PackUpdateService.INSTANCE.isChecking() ? 1 : 0);
        long parityTs = PackParityCache.getLastReceivedMs();
        if (hash != this.lastServiceHash || parityTs != this.lastParityTs) {
            this.lastServiceHash = hash;
            this.lastParityTs = parityTs;
            rebuildFilteredList(false);
        }
        updateDetailButtons();
    }

    @Override
    protected void actionPerformed(GuiButton button) {
        if (button == null || !button.enabled || this.confirmAction != null) {
            return;
        }
        closeContextMenu();
        switch (button.id) {
            case BTN_CLOSE:
                this.mc.displayGuiScreen(this.parentScreen);
                break;
            case BTN_MODS_FOLDER:
                openModsFolder();
                break;
            case BTN_REFRESH:
                PackUpdateService.INSTANCE.refreshAsync(true, false, null);
                if (this.isMultiplayer) {
                    CrossTiePacketHandler.INSTANCE.sendToServer(new MessagePackListRequest());
                }
                showToast(I18n.format("crosstie.packmanager.refreshing"));
                break;
            case BTN_VIEW_MODE:
                this.gridMode = !this.gridMode;
                CrossTieConfig.setPackManagerViewMode(this.gridMode ? "GRID" : "LIST");
                this.btnViewMode.displayString = getViewModeLabel();
                this.scrollPx = 0;
                rebuildFilteredList(false);
                break;
            case BTN_OPEN_DL:
                if (this.selectedEntry != null) {
                    openUrlInBrowser(this.selectedEntry.getEffectiveDownloadUrl());
                }
                break;
            case BTN_OPEN_HOME:
                if (this.selectedEntry != null) {
                    String u = !this.selectedEntry.homepageUrl.isEmpty()
                            ? this.selectedEntry.homepageUrl
                            : this.selectedEntry.getEffectiveDownloadUrl();
                    openUrlInBrowser(u);
                }
                break;
            case BTN_COPY_URL:
                if (this.selectedEntry != null) {
                    String u = this.selectedEntry.getEffectiveDownloadUrl();
                    if (!u.isEmpty()) {
                        setClipboardString(u);
                        showToast(I18n.format("crosstie.gui.imagePreview.copied"));
                    }
                }
                break;
            case BTN_MUTE_OR_TEMPLATE:
                handleMuteOrTemplateClick();
                break;
            default:
                break;
        }
    }

    private void handleMuteOrTemplateClick() {
        if (this.selectedEntry == null) {
            return;
        }
        if (this.selectedEntry.hasManifest
                && this.selectedEntry.status == PackManifestEntry.UpdateStatus.UPDATE_AVAILABLE) {
            if (PackUpdateService.INSTANCE.isUpdateMuted(this.selectedEntry)) {
                PackUpdateService.INSTANCE.unmuteUpdate(this.selectedEntry);
                showToast(I18n.format("crosstie.packmanager.unmuted"));
            } else {
                PackUpdateService.INSTANCE.muteUpdate(this.selectedEntry);
                showToast(I18n.format("crosstie.packmanager.muted"));
            }
            updateDetailButtons();
        } else if (!this.selectedEntry.hasManifest) {
            String tpl = buildTemplateJson(this.selectedEntry);
            setClipboardString(tpl);
            showToast(I18n.format("crosstie.packmanager.template_copied"));
        }
    }

    @Override
    protected void keyTyped(char typedChar, int keyCode) {
        if (this.confirmAction != null) {
            if (keyCode == 1) { // ESC
                closeConfirmModal();
            }
            return;
        }
        if (keyCode == 1 && !this.contextItems.isEmpty()) {
            closeContextMenu();
            return;
        }
        if (this.searchField != null && this.searchField.isFocused()) {
            if (this.searchField.textboxKeyTyped(typedChar, keyCode)) {
                this.scrollPx = 0;
                rebuildFilteredList(false);
                return;
            }
        }
        if (keyCode == 1) { // ESC
            this.mc.displayGuiScreen(this.parentScreen);
            return;
        }
        super.keyTyped(typedChar, keyCode);
    }

    @Override
    public void handleMouseInput() {
        super.handleMouseInput();
        int wheel = Mouse.getEventDWheel();
        if (wheel != 0 && this.confirmAction == null && this.maxScrollPx > 0) {
            closeContextMenu();
            int delta = wheel > 0 ? -36 : 36;
            this.scrollPx = Math.max(0, Math.min(this.maxScrollPx, this.scrollPx + delta));
        }
    }

    @Override
    protected void mouseClicked(int mouseX, int mouseY, int mouseButton) {
        // 1. 確認モーダル表示中はモーダル内のみ受け付け
        if (this.confirmAction != null) {
            if (mouseButton == 0) {
                handleConfirmModalClick(mouseX, mouseY);
            }
            return;
        }

        // 2. コンテキストメニュー表示中
        if (!this.contextItems.isEmpty()) {
            if (mouseButton == 0 && handleContextMenuClick(mouseX, mouseY)) {
                return;
            }
            closeContextMenu();
            if (mouseButton == 0) {
                // メニュー外左クリックはメニューを閉じて終了（誤操作防止）
                return;
            }
        }

        // 3. パック上での右クリック → コンテキストメニューを開く
        if (mouseButton == 1) {
            PackManifestEntry hit = findEntryAt(mouseX, mouseY);
            if (hit != null) {
                this.selectedEntry = hit;
                updateDetailButtons();
                openContextMenu(hit, mouseX, mouseY);
            }
            return;
        }

        super.mouseClicked(mouseX, mouseY, mouseButton);
        if (this.searchField != null) {
            this.searchField.mouseClicked(mouseX, mouseY, mouseButton);
        }
        if (mouseButton != 0) {
            return;
        }

        // マルチスコープタブクリック
        if (this.isMultiplayer && mouseY >= 32 && mouseY <= 48) {
            int tx = 10;
            if (hitTab(mouseX, tx, 66)) {
                this.scopeTab = ScopeTab.LOCAL;
                this.scrollPx = 0;
                rebuildFilteredList(false);
                return;
            }
            tx += 70;
            if (hitTab(mouseX, tx, 66)) {
                this.scopeTab = ScopeTab.SERVER;
                this.scrollPx = 0;
                rebuildFilteredList(false);
                return;
            }
            tx += 70;
            if (hitTab(mouseX, tx, 92)) {
                this.scopeTab = ScopeTab.MISMATCH;
                this.scrollPx = 0;
                rebuildFilteredList(false);
                return;
            }
        }

        // フィルタタブクリック
        int filterY = this.isMultiplayer ? 52 : 34;
        if (mouseY >= filterY && mouseY <= filterY + 16) {
            int tx = 10;
            if (hitTab(mouseX, tx, 72)) {
                this.filterTab = FilterTab.ALL;
                this.scrollPx = 0;
                rebuildFilteredList(false);
                return;
            }
            tx += 76;
            if (hitTab(mouseX, tx, 82)) {
                this.filterTab = FilterTab.UPDATES;
                this.scrollPx = 0;
                rebuildFilteredList(false);
                return;
            }
            tx += 86;
            if (hitTab(mouseX, tx, 78)) {
                this.filterTab = FilterTab.MANAGED;
                this.scrollPx = 0;
                rebuildFilteredList(false);
                return;
            }
        }

        // スクロールバードラッグ
        int listTop = getListAreaTop();
        int listBot = getListAreaBottom();
        int sbX = getListAreaRight() - SCROLLBAR_W;
        if (this.maxScrollPx > 0 && mouseX >= sbX - 2 && mouseX <= sbX + SCROLLBAR_W + 2
                && mouseY >= listTop && mouseY <= listBot) {
            this.draggingScrollbar = true;
            updateScrollFromMouse(mouseY, listTop, listBot);
            return;
        }

        // リスト／グリッド要素クリック
        PackManifestEntry hit = findEntryAt(mouseX, mouseY);
        if (hit != null) {
            this.selectedEntry = hit;
            updateDetailButtons();
        }
    }

    @Override
    protected void mouseClickMove(int mouseX, int mouseY, int clickedMouseButton, long timeSinceLastClick) {
        super.mouseClickMove(mouseX, mouseY, clickedMouseButton, timeSinceLastClick);
        if (this.draggingScrollbar && this.maxScrollPx > 0) {
            updateScrollFromMouse(mouseY, getListAreaTop(), getListAreaBottom());
        }
    }

    @Override
    protected void mouseMovedOrUp(int mouseX, int mouseY, int state) {
        super.mouseMovedOrUp(mouseX, mouseY, state);
        if (state == 0) {
            this.draggingScrollbar = false;
        }
    }

    private void updateScrollFromMouse(int mouseY, int top, int bot) {
        float ratio = (float) (mouseY - top) / (float) Math.max(1, bot - top);
        ratio = Math.max(0.0F, Math.min(1.0F, ratio));
        this.scrollPx = Math.round(ratio * this.maxScrollPx);
    }

    @Override
    public void drawScreen(int mouseX, int mouseY, float partialTicks) {
        // ダーク背景
        Gui.drawRect(0, 0, this.width, this.height, 0xE614181C);
        // トップアクセントライン
        Gui.drawRect(0, 0, this.width, 2, CrossTieUiTheme.ARGB_ACCENT_PRIMARY);

        // ヘッダータイトル
        String title = I18n.format("crosstie.packmanager.title");
        if (PackUpdateService.INSTANCE.isChecking()) {
            title += " (" + I18n.format("crosstie.packmanager.checking") + ")";
        }
        this.fontRendererObj.drawStringWithShadow(title, 10, 12, CrossTieUiTheme.RGB_ACCENT_SECONDARY);

        // マルチ環境タブ
        if (this.isMultiplayer) {
            int tx = 10;
            int mismatchCount = PackParityCache.hasServerData()
                    ? PackParityCache.computeParity(PackUpdateService.INSTANCE.getEntries()).size()
                    : 0;
            drawTabButton(tx, 32, 66, 16, I18n.format("crosstie.packmanager.scope_local"),
                    this.scopeTab == ScopeTab.LOCAL, mouseX, mouseY);
            tx += 70;
            drawTabButton(tx, 32, 66, 16, I18n.format("crosstie.packmanager.scope_server"),
                    this.scopeTab == ScopeTab.SERVER, mouseX, mouseY);
            tx += 70;
            drawTabButton(tx, 32, 92, 16, I18n.format("crosstie.packmanager.scope_mismatch", mismatchCount),
                    this.scopeTab == ScopeTab.MISMATCH, mouseX, mouseY);
        }

        // フィルタタブ
        int filterY = this.isMultiplayer ? 52 : 34;
        int allCnt = getScopeSourceList().size();
        int updCnt = countUpdates(getScopeSourceList());
        int mngCnt = countManaged(getScopeSourceList());
        int fx = 10;
        drawTabButton(fx, filterY, 72, 16, I18n.format("crosstie.packmanager.tab_all", allCnt),
                this.filterTab == FilterTab.ALL, mouseX, mouseY);
        fx += 76;
        drawTabButton(fx, filterY, 82, 16, I18n.format("crosstie.packmanager.tab_updates", updCnt),
                this.filterTab == FilterTab.UPDATES, mouseX, mouseY);
        fx += 86;
        drawTabButton(fx, filterY, 78, 16, I18n.format("crosstie.packmanager.tab_managed", mngCnt),
                this.filterTab == FilterTab.MANAGED, mouseX, mouseY);

        if (this.searchField != null) {
            this.searchField.drawTextBox();
            if (this.searchField.getText().isEmpty() && !this.searchField.isFocused()) {
                this.fontRendererObj.drawString(I18n.format("crosstie.packmanager.search_hint"),
                        this.searchField.xPosition + 4, this.searchField.yPosition + 4, 0x707A84);
            }
        }

        // 左ペイン（スクロール領域）
        int listLeft = 10;
        int listTop = getListAreaTop();
        int listRight = getListAreaRight();
        int listBot = getListAreaBottom();
        drawThemedPanel(listLeft, listTop, listRight - listLeft, listBot - listTop, false);

        PackManifestEntry hovered = drawPackListArea(listLeft, listTop, listRight, listBot, mouseX, mouseY);

        // 右ペイン（詳細パネル）
        int detailX = listRight + 8;
        int detailW = this.width - detailX - 10;
        drawThemedPanel(detailX, listTop, detailW, listBot - listTop, true);
        drawDetailPanel(detailX, listTop, detailW, listBot - listTop);

        super.drawScreen(mouseX, mouseY, partialTicks);

        // トースト通知
        if (!this.toastMessage.isEmpty() && System.currentTimeMillis() < this.toastExpireMs) {
            int tw = this.fontRendererObj.getStringWidth(this.toastMessage) + 14;
            int tx = (this.width - tw) / 2;
            int ty = this.height - 24;
            Gui.drawRect(tx, ty, tx + tw, ty + 16, 0xEE182026);
            Gui.drawRect(tx, ty, tx + tw, ty + 1, CrossTieUiTheme.ARGB_ACCENT_PRIMARY);
            this.fontRendererObj.drawStringWithShadow(this.toastMessage, tx + 7, ty + 4,
                    CrossTieUiTheme.RGB_ACCENT_SECONDARY);
        }

        // ホバーツールチップ（メニュー・確認モーダル表示中は出さない）
        if (hovered != null && this.contextItems.isEmpty() && this.confirmAction == null) {
            drawEntryTooltip(hovered, mouseX, mouseY);
        }

        // 右クリックコンテキストメニュー
        if (!this.contextItems.isEmpty()) {
            drawContextMenu(mouseX, mouseY);
        }

        // 確認モーダルダイアログ
        if (this.confirmAction != null) {
            drawConfirmModal(mouseX, mouseY);
        }
    }

    private PackManifestEntry drawPackListArea(int left, int top, int right, int bot, int mouseX, int mouseY) {
        int contentW = (right - left) - SCROLLBAR_W - 8;
        int viewH = bot - top - 8;
        PackManifestEntry hovered = null;

        enableScissor(left + 2, top + 2, right - left - 4, bot - top - 4);
        try {
            if (this.filteredEntries.isEmpty()) {
                String emptyMsg = (this.scopeTab == ScopeTab.SERVER && !PackParityCache.hasServerData())
                        ? I18n.format("crosstie.packmanager.loading_server")
                        : I18n.format("crosstie.packmanager.empty");
                this.fontRendererObj.drawStringWithShadow(emptyMsg, left + 12, top + 14,
                        CrossTieUiTheme.RGB_TEXT_MUTED);
            } else if (this.gridMode) {
                int cols = getGridColumns(contentW);
                int totalRows = (this.filteredEntries.size() + cols - 1) / cols;
                int totalH = totalRows * (GRID_CARD_H + GRID_GAP) - GRID_GAP;
                this.maxScrollPx = Math.max(0, totalH - viewH);
                this.scrollPx = Math.max(0, Math.min(this.maxScrollPx, this.scrollPx));

                for (int i = 0; i < this.filteredEntries.size(); i++) {
                    int row = i / cols;
                    int col = i % cols;
                    int cx = left + 5 + col * (GRID_CARD_W + GRID_GAP);
                    int cy = top + 5 + row * (GRID_CARD_H + GRID_GAP) - this.scrollPx;
                    if (cy + GRID_CARD_H < top || cy > bot) {
                        continue;
                    }
                    PackManifestEntry e = this.filteredEntries.get(i);
                    boolean isSel = (e == this.selectedEntry);
                    boolean isHov = mouseX >= cx && mouseX < cx + GRID_CARD_W
                            && mouseY >= Math.max(top, cy) && mouseY < Math.min(bot, cy + GRID_CARD_H);
                    if (isHov) {
                        hovered = e;
                    }
                    drawGridCard(e, cx, cy, isSel, isHov, i < this.paletteIndices.length ? this.paletteIndices[i] : i);
                }
            } else {
                int totalH = this.filteredEntries.size() * LIST_ROW_H;
                this.maxScrollPx = Math.max(0, totalH - viewH);
                this.scrollPx = Math.max(0, Math.min(this.maxScrollPx, this.scrollPx));

                for (int i = 0; i < this.filteredEntries.size(); i++) {
                    int ry = top + 4 + i * LIST_ROW_H - this.scrollPx;
                    if (ry + LIST_ROW_H < top || ry > bot) {
                        continue;
                    }
                    PackManifestEntry e = this.filteredEntries.get(i);
                    boolean isSel = (e == this.selectedEntry);
                    boolean isHov = mouseX >= left + 4 && mouseX < right - SCROLLBAR_W - 4
                            && mouseY >= Math.max(top, ry) && mouseY < Math.min(bot, ry + LIST_ROW_H - 2);
                    if (isHov) {
                        hovered = e;
                    }
                    drawListRow(e, left + 4, ry, contentW, isSel, isHov,
                            i < this.paletteIndices.length ? this.paletteIndices[i] : i);
                }
            }
        } finally {
            GL11.glDisable(GL11.GL_SCISSOR_TEST);
        }

        // スクロールバー描画
        if (this.maxScrollPx > 0) {
            int sbX = right - SCROLLBAR_W - 2;
            int sbH = Math.max(16, (bot - top - 8) * (bot - top - 8) / (bot - top - 8 + this.maxScrollPx));
            int sbY = top + 4 + Math.round(((float) this.scrollPx / (float) this.maxScrollPx)
                    * ((bot - top - 8) - sbH));
            Gui.drawRect(sbX, top + 4, sbX + SCROLLBAR_W, bot - 4, 0x66101418);
            Gui.drawRect(sbX, sbY, sbX + SCROLLBAR_W, sbY + sbH, CrossTieUiTheme.ARGB_ACCENT_PRIMARY);
        }
        return hovered;
    }

    private void drawGridCard(PackManifestEntry e, int x, int y, boolean selected, boolean hovered, int paletteIdx) {
        int border = selected ? CrossTieUiTheme.ARGB_ACCENT_PRIMARY
                : (hovered ? CrossTieUiTheme.ARGB_ACCENT_PRIMARY_TRANSLUCENT : CrossTieUiTheme.ARGB_BORDER);
        int bg = selected ? 0xFF223038 : (hovered ? 0xFF1F262C : 0xFF1A2026);
        Gui.drawRect(x, y, x + GRID_CARD_W, y + GRID_CARD_H, border);
        Gui.drawRect(x + 1, y + 1, x + GRID_CARD_W - 1, y + GRID_CARD_H - 1, bg);

        int iconSize = 64;
        int ix = x + (GRID_CARD_W - iconSize) / 2;
        int iy = y + 4;
        this.iconCache.drawPackIcon(e, ix, iy, iconSize, paletteIdx);
        if (e.disabled) {
            Gui.drawRect(ix, iy, ix + iconSize, iy + iconSize, 0x77101418);
        }

        // 必要時のみ右上に状態・整合バッジ（未対応パックには一切出さない）
        String badge = getShortBadge(e);
        if (!badge.isEmpty()) {
            int bw = this.fontRendererObj.getStringWidth(badge) + 6;
            int bx = ix + iconSize - bw;
            int by = iy + 2;
            Gui.drawRect(bx, by, bx + bw, by + 11, 0xDD14181C);
            this.fontRendererObj.drawStringWithShadow(badge, bx + 3, by + 2, getBadgeColor(e));
        }

        // パック名（未対応は拡張子抜きファイル名そのまま）
        String label = this.fontRendererObj.trimStringToWidth(e.displayName, GRID_CARD_W - 8);
        this.fontRendererObj.drawStringWithShadow(label, x + 4, iy + iconSize + 4,
                e.disabled ? CrossTieUiTheme.RGB_TEXT_MUTED : CrossTieUiTheme.RGB_TEXT_PRIMARY);

        // サブ行（対応パックはバージョン表示、未対応は空欄でスッキリ）
        if (e.hasManifest && !e.localVersion.isEmpty()) {
            String ver = (e.status == PackManifestEntry.UpdateStatus.UPDATE_AVAILABLE)
                    ? (e.localVersion + "->" + e.latestVersion)
                    : e.localVersion;
            String verTrim = this.fontRendererObj.trimStringToWidth(ver, GRID_CARD_W - 8);
            int vc = (e.status == PackManifestEntry.UpdateStatus.UPDATE_AVAILABLE)
                    ? CrossTieUiTheme.RGB_ACCENT_PRIMARY
                    : CrossTieUiTheme.RGB_TEXT_MUTED;
            this.fontRendererObj.drawString(verTrim, x + 4, iy + iconSize + 16, vc);
        }
    }

    private void drawListRow(PackManifestEntry e, int x, int y, int w, boolean selected, boolean hovered,
            int paletteIdx) {
        int h = LIST_ROW_H - 2;
        int border = selected ? CrossTieUiTheme.ARGB_ACCENT_PRIMARY
                : (hovered ? CrossTieUiTheme.ARGB_ACCENT_PRIMARY_TRANSLUCENT : 0x5536424C);
        int bg = selected ? 0xFF223038 : (hovered ? 0xFF1F262C : 0xCC1A2026);
        Gui.drawRect(x, y, x + w, y + h, border);
        Gui.drawRect(x + 1, y + 1, x + w - 1, y + h - 1, bg);

        this.iconCache.drawPackIcon(e, x + 3, y + 2, 24, paletteIdx);
        if (e.disabled) {
            Gui.drawRect(x + 3, y + 2, x + 27, y + 26, 0x77101418);
        }

        int tx = x + 31;
        String badge = getShortBadge(e);
        if (!badge.isEmpty()) {
            int bw = this.fontRendererObj.getStringWidth(badge) + 6;
            Gui.drawRect(tx, y + 4, tx + bw, y + 15, 0xCC12161A);
            this.fontRendererObj.drawStringWithShadow(badge, tx + 3, y + 6, getBadgeColor(e));
            tx += bw + 4;
        }

        int availW = Math.max(20, (x + w - 6) - tx);
        String name = this.fontRendererObj.trimStringToWidth(e.displayName, availW);
        this.fontRendererObj.drawStringWithShadow(name, tx, y + 5,
                e.disabled ? CrossTieUiTheme.RGB_TEXT_MUTED : CrossTieUiTheme.RGB_TEXT_PRIMARY);

        if (e.hasManifest && !e.localVersion.isEmpty()) {
            String ver = (e.status == PackManifestEntry.UpdateStatus.UPDATE_AVAILABLE)
                    ? (e.localVersion + " -> " + e.latestVersion)
                    : e.localVersion;
            this.fontRendererObj.drawString(this.fontRendererObj.trimStringToWidth(ver, availW),
                    tx, y + 16, CrossTieUiTheme.RGB_TEXT_MUTED);
        }
    }

    private void drawDetailPanel(int x, int y, int w, int h) {
        if (this.selectedEntry == null) {
            this.fontRendererObj.drawStringWithShadow(I18n.format("crosstie.packmanager.select_hint"),
                    x + 10, y + 14, CrossTieUiTheme.RGB_TEXT_MUTED);
            return;
        }
        PackManifestEntry e = this.selectedEntry;
        int iconSz = 44;
        this.iconCache.drawPackIcon(e, x + 8, y + 8, iconSz, 0);

        int tx = x + 8 + iconSz + 8;
        int tw = Math.max(40, w - iconSz - 24);
        this.fontRendererObj.drawStringWithShadow(
                this.fontRendererObj.trimStringToWidth(e.displayName, tw),
                tx, y + 10, CrossTieUiTheme.RGB_TEXT_PRIMARY);

        int curY = y + 22;
        if (!e.author.isEmpty()) {
            this.fontRendererObj.drawString(
                    this.fontRendererObj.trimStringToWidth(I18n.format("crosstie.packmanager.author", e.author), tw),
                    tx, curY, CrossTieUiTheme.RGB_TEXT_MUTED);
            curY += 11;
        }
        if (e.hasManifest && !e.localVersion.isEmpty()) {
            String vLine = (e.status == PackManifestEntry.UpdateStatus.UPDATE_AVAILABLE)
                    ? (e.localVersion + " -> " + e.latestVersion)
                    : e.localVersion;
            int vc = (e.status == PackManifestEntry.UpdateStatus.UPDATE_AVAILABLE)
                    ? CrossTieUiTheme.RGB_ACCENT_PRIMARY
                    : CrossTieUiTheme.RGB_ACCENT_SECONDARY;
            this.fontRendererObj.drawStringWithShadow(
                    this.fontRendererObj.trimStringToWidth(vLine, tw), tx, curY, vc);
        }

        int bodyY = y + 8 + iconSz + 8;
        int bodyW = w - 16;
        Gui.drawRect(x + 8, bodyY - 3, x + w - 8, bodyY - 2, CrossTieUiTheme.ARGB_BORDER);

        // ファイル名 & サイズ
        String fileInfo = e.relativePath + " (" + formatSize(e.fileSizeBytes) + ")";
        this.fontRendererObj.drawString(this.fontRendererObj.trimStringToWidth(fileInfo, bodyW),
                x + 8, bodyY, CrossTieUiTheme.RGB_TEXT_MUTED);
        bodyY += 11;

        this.fontRendererObj.drawString(I18n.format("crosstie.packmanager.model_count", e.modelCount),
                x + 8, bodyY, CrossTieUiTheme.RGB_TEXT_MUTED);
        bodyY += 12;

        // マルチ整合状態
        if (this.isMultiplayer && e.parityStatus != PackManifestEntry.ParityStatus.NONE) {
            String parityText = buildParityLine(e);
            this.fontRendererObj.drawStringWithShadow(
                    this.fontRendererObj.trimStringToWidth(parityText, bodyW),
                    x + 8, bodyY, getParityColor(e.parityStatus));
            bodyY += 12;
        }

        // 依存パック不足警告 (F-A)
        if (e.missingDependencies != null && !e.missingDependencies.isEmpty()) {
            this.fontRendererObj.drawStringWithShadow(I18n.format("crosstie.packmanager.dep_warning"),
                    x + 8, bodyY, 0xFF6B6B);
            bodyY += 11;
            for (int i = 0; i < Math.min(2, e.missingDependencies.size()); i++) {
                PackManifestEntry.MissingDependency m = e.missingDependencies.get(i);
                String line = " - " + m.packId + (m.requiredMinVersion.isEmpty() ? "" : " >= " + m.requiredMinVersion);
                this.fontRendererObj.drawString(this.fontRendererObj.trimStringToWidth(line, bodyW),
                        x + 8, bodyY, 0xFFB0B0);
                bodyY += 10;
            }
            bodyY += 3;
        }

        // Changelog または Description
        int maxBottom = this.height - 54;
        String textBlock = !e.changelog.isEmpty() ? e.changelog : e.description;
        if (!textBlock.isEmpty() && bodyY + 12 < maxBottom) {
            String header = !e.changelog.isEmpty()
                    ? I18n.format("crosstie.packmanager.changelog")
                    : I18n.format("crosstie.packmanager.description");
            this.fontRendererObj.drawStringWithShadow(header, x + 8, bodyY, CrossTieUiTheme.RGB_ACCENT_SECONDARY);
            bodyY += 11;
            @SuppressWarnings("unchecked")
            List<String> wrapped = this.fontRendererObj.listFormattedStringToWidth(textBlock, bodyW);
            for (int i = 0; i < wrapped.size() && bodyY + 10 <= maxBottom; i++) {
                this.fontRendererObj.drawString(wrapped.get(i), x + 8, bodyY, CrossTieUiTheme.RGB_TEXT_PRIMARY);
                bodyY += 10;
            }
        }
    }

    private void drawEntryTooltip(PackManifestEntry e, int mouseX, int mouseY) {
        List<String> lines = new ArrayList<String>();
        lines.add("§f§l" + e.displayName);

        if (e.hasManifest) {
            if (e.status == PackManifestEntry.UpdateStatus.UPDATE_AVAILABLE) {
                lines.add("§b" + e.localVersion + " -> " + e.latestVersion + " ("
                        + I18n.format("crosstie.packmanager.status_update") + ")");
            } else if (e.status == PackManifestEntry.UpdateStatus.UP_TO_DATE) {
                lines.add("§a" + e.localVersion + " (" + I18n.format("crosstie.packmanager.status_latest") + ")");
            } else if (e.status == PackManifestEntry.UpdateStatus.CHECKING) {
                lines.add("§7" + e.localVersion + " (" + I18n.format("crosstie.packmanager.checking") + ")");
            } else if (e.status == PackManifestEntry.UpdateStatus.ERROR) {
                lines.add("§c" + e.localVersion + " (" + I18n.format("crosstie.packmanager.status_error") + ")");
            }
        }

        if (this.isMultiplayer && e.parityStatus != PackManifestEntry.ParityStatus.NONE) {
            lines.add("§e" + buildParityLine(e));
        }
        if (e.hasManifest && !e.author.isEmpty()) {
            lines.add("§7" + I18n.format("crosstie.packmanager.author", e.author));
        }
        lines.add("§8" + e.relativePath + " (" + formatSize(e.fileSizeBytes) + ")");
        if (!e.hasManifest && e.lastModified > 0L) {
            String dateStr = new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.ROOT).format(new Date(e.lastModified));
            lines.add("§8" + I18n.format("crosstie.packmanager.modified", dateStr));
        }
        lines.add("§8" + I18n.format("crosstie.packmanager.model_count", e.modelCount));

        String summary = !e.changelog.isEmpty() ? e.changelog : e.description;
        if (!summary.isEmpty()) {
            String first = summary.split("\\r?\\n")[0].trim();
            if (first.length() > 48) {
                first = first.substring(0, 45) + "...";
            }
            if (!first.isEmpty()) {
                lines.add("§7" + first);
            }
        }
        lines.add("§3" + I18n.format(e.status == PackManifestEntry.UpdateStatus.UPDATE_AVAILABLE
                ? "crosstie.packmanager.tooltip_hint_update"
                : "crosstie.packmanager.tooltip_hint"));

        List<CrossTieTooltipRenderer.Line> tipLines = new ArrayList<CrossTieTooltipRenderer.Line>(lines.size());
        for (int i = 0; i < lines.size(); i++) {
            tipLines.add(new CrossTieTooltipRenderer.Line(lines.get(i),
                    i == 0 ? CrossTieUiTheme.RGB_ACCENT_SECONDARY : CrossTieUiTheme.RGB_TEXT_PRIMARY));
        }
        CrossTieTooltipRenderer.drawTooltip(tipLines, mouseX, mouseY, this.width, this.height, this.fontRendererObj);
    }

    private void drawThemedPanel(int x, int y, int w, int h, boolean accentTop) {
        drawRect(x - 1, y - 1, x + w + 1, y + h + 1, CrossTieUiTheme.ARGB_BORDER);
        drawRect(x, y, x + w, y + h, CrossTieUiTheme.ARGB_BG_PANEL_TRANSLUCENT);
        if (accentTop) {
            drawRect(x, y, x + w, y + 2, CrossTieUiTheme.ARGB_ACCENT_PRIMARY);
        }
    }

    // ---- フィルタ & 補助 ----

    private List<PackManifestEntry> getScopeSourceList() {
        List<PackManifestEntry> local = PackUpdateService.INSTANCE.getEntries();
        if (this.isMultiplayer && PackParityCache.hasServerData()) {
            List<PackManifestEntry> mismatches = PackParityCache.computeParity(local);
            if (this.scopeTab == ScopeTab.SERVER) {
                return PackParityCache.getServerEntries();
            }
            if (this.scopeTab == ScopeTab.MISMATCH) {
                return mismatches;
            }
        }
        return local;
    }

    private void rebuildFilteredList(boolean selectFirst) {
        List<PackManifestEntry> src = getScopeSourceList();
        String kw = this.searchField != null ? this.searchField.getText().trim().toLowerCase(Locale.ROOT) : "";
        List<PackManifestEntry> out = new ArrayList<PackManifestEntry>();

        for (int i = 0; i < src.size(); i++) {
            PackManifestEntry e = src.get(i);
            if (this.filterTab == FilterTab.UPDATES
                    && e.status != PackManifestEntry.UpdateStatus.UPDATE_AVAILABLE) {
                continue;
            }
            if (this.filterTab == FilterTab.MANAGED && !e.hasManifest) {
                continue;
            }
            if (!kw.isEmpty()) {
                boolean hit = e.displayName.toLowerCase(Locale.ROOT).contains(kw)
                        || e.fileName.toLowerCase(Locale.ROOT).contains(kw)
                        || e.author.toLowerCase(Locale.ROOT).contains(kw)
                        || e.packId.toLowerCase(Locale.ROOT).contains(kw);
                if (!hit) {
                    continue;
                }
            }
            out.add(e);
        }

        // 更新あり・整合不一致・依存不足を優先して先頭へソート
        Collections.sort(out, new Comparator<PackManifestEntry>() {
            @Override
            public int compare(PackManifestEntry a, PackManifestEntry b) {
                int pa = sortPriority(a);
                int pb = sortPriority(b);
                if (pa != pb) {
                    return Integer.compare(pa, pb);
                }
                return a.displayName.compareToIgnoreCase(b.displayName);
            }
        });

        this.filteredEntries = out;
        int contentW = (getListAreaRight() - 10) - SCROLLBAR_W - 8;
        int cols = this.gridMode ? getGridColumns(contentW) : 1;
        this.paletteIndices = PackIconCache.assignNonAdjacentPaletteIndices(out.size(), cols);

        if (selectFirst || (this.selectedEntry != null && !out.contains(this.selectedEntry))) {
            this.selectedEntry = out.isEmpty() ? null : out.get(0);
        }
        updateDetailButtons();
    }

    private static int sortPriority(PackManifestEntry e) {
        if (e.disabled) return 5;
        if (e.status == PackManifestEntry.UpdateStatus.UPDATE_AVAILABLE) return 0;
        if (e.parityStatus == PackManifestEntry.ParityStatus.SERVER_ONLY
                || e.parityStatus == PackManifestEntry.ParityStatus.VERSION_MISMATCH) return 1;
        if (e.missingDependencies != null && !e.missingDependencies.isEmpty()) return 2;
        if (e.hasManifest) return 3;
        return 4;
    }

    private void updateDetailButtons() {
        if (this.btnOpenDl == null) {
            return;
        }
        PackManifestEntry e = this.selectedEntry;
        if (e == null) {
            this.btnOpenDl.enabled = false;
            this.btnOpenHome.enabled = false;
            this.btnCopyUrl.enabled = false;
            this.btnMuteOrTemplate.visible = false;
            return;
        }
        String dl = e.getEffectiveDownloadUrl();
        this.btnOpenDl.enabled = !dl.isEmpty();
        this.btnOpenHome.enabled = !e.homepageUrl.isEmpty() || !dl.isEmpty();
        this.btnCopyUrl.enabled = !dl.isEmpty();

        if (e.hasManifest && e.status == PackManifestEntry.UpdateStatus.UPDATE_AVAILABLE) {
            this.btnMuteOrTemplate.visible = true;
            this.btnMuteOrTemplate.enabled = true;
            this.btnMuteOrTemplate.displayString = PackUpdateService.INSTANCE.isUpdateMuted(e)
                    ? I18n.format("crosstie.packmanager.btn_unmute")
                    : I18n.format("crosstie.packmanager.btn_mute");
        } else if (!e.hasManifest) {
            this.btnMuteOrTemplate.visible = true;
            this.btnMuteOrTemplate.enabled = true;
            this.btnMuteOrTemplate.displayString = I18n.format("crosstie.packmanager.btn_copy_template");
        } else {
            this.btnMuteOrTemplate.visible = false;
        }
    }

    private PackManifestEntry findEntryAt(int mouseX, int mouseY) {
        int left = 10;
        int top = getListAreaTop();
        int right = getListAreaRight();
        int bot = getListAreaBottom();
        if (mouseX < left || mouseX > right - SCROLLBAR_W || mouseY < top || mouseY > bot) {
            return null;
        }
        int contentW = (right - left) - SCROLLBAR_W - 8;
        if (this.gridMode) {
            int cols = getGridColumns(contentW);
            for (int i = 0; i < this.filteredEntries.size(); i++) {
                int row = i / cols;
                int col = i % cols;
                int cx = left + 5 + col * (GRID_CARD_W + GRID_GAP);
                int cy = top + 5 + row * (GRID_CARD_H + GRID_GAP) - this.scrollPx;
                if (mouseX >= cx && mouseX < cx + GRID_CARD_W && mouseY >= cy && mouseY < cy + GRID_CARD_H) {
                    return this.filteredEntries.get(i);
                }
            }
        } else {
            for (int i = 0; i < this.filteredEntries.size(); i++) {
                int ry = top + 4 + i * LIST_ROW_H - this.scrollPx;
                if (mouseY >= ry && mouseY < ry + LIST_ROW_H - 2) {
                    return this.filteredEntries.get(i);
                }
            }
        }
        return null;
    }

    private String getShortBadge(PackManifestEntry e) {
        if (e.sourceFile != null && PackFileOperations.getPendingOp(e.sourceFile) != null) {
            return I18n.format("crosstie.packmanager.badge_pending");
        }
        if (e.disabled) {
            return I18n.format("crosstie.packmanager.badge_disabled");
        }
        if (e.status == PackManifestEntry.UpdateStatus.UPDATE_AVAILABLE) {
            return "★" + I18n.format("crosstie.packmanager.badge_update");
        }
        if (this.isMultiplayer) {
            if (e.parityStatus == PackManifestEntry.ParityStatus.SERVER_ONLY) {
                return I18n.format("crosstie.packmanager.badge_missing");
            }
            if (e.parityStatus == PackManifestEntry.ParityStatus.VERSION_MISMATCH) {
                return I18n.format("crosstie.packmanager.badge_mismatch");
            }
        }
        if (e.missingDependencies != null && !e.missingDependencies.isEmpty()) {
            return "!" + I18n.format("crosstie.packmanager.badge_dep");
        }
        if (e.hasManifest && e.status == PackManifestEntry.UpdateStatus.UP_TO_DATE) {
            return I18n.format("crosstie.packmanager.badge_latest");
        }
        if (e.hasManifest && e.status == PackManifestEntry.UpdateStatus.ERROR) {
            return "ERR";
        }
        return "";
    }

    private int getBadgeColor(PackManifestEntry e) {
        if (e.sourceFile != null && PackFileOperations.getPendingOp(e.sourceFile) != null) return COLOR_DISABLE;
        if (e.disabled) return COLOR_DISABLE;
        if (e.status == PackManifestEntry.UpdateStatus.UPDATE_AVAILABLE) return CrossTieUiTheme.RGB_ACCENT_PRIMARY;
        if (e.parityStatus == PackManifestEntry.ParityStatus.SERVER_ONLY) return 0xFF6B6B;
        if (e.parityStatus == PackManifestEntry.ParityStatus.VERSION_MISMATCH) return 0xF2C94C;
        if (e.missingDependencies != null && !e.missingDependencies.isEmpty()) return 0xFF6B6B;
        if (e.status == PackManifestEntry.UpdateStatus.ERROR) return 0xFF6B6B;
        return CrossTieUiTheme.RGB_ACCENT_SECONDARY;
    }

    private String buildParityLine(PackManifestEntry e) {
        switch (e.parityStatus) {
            case MATCH:
                return I18n.format("crosstie.packmanager.parity_match");
            case VERSION_MISMATCH:
                return I18n.format("crosstie.packmanager.parity_mismatch",
                        e.peerVersion.isEmpty() ? e.peerFileName : e.peerVersion);
            case SERVER_ONLY:
                return I18n.format("crosstie.packmanager.parity_server_only");
            case CLIENT_ONLY:
                return I18n.format("crosstie.packmanager.parity_client_only");
            default:
                return "";
        }
    }

    private static int getParityColor(PackManifestEntry.ParityStatus st) {
        switch (st) {
            case MATCH: return 0x3CC878;
            case VERSION_MISMATCH: return 0xF2C94C;
            case SERVER_ONLY: return 0xFF6B6B;
            default: return 0x96A0AA;
        }
    }

    private void drawTabButton(int x, int y, int w, int h, String label, boolean selected, int mouseX, int mouseY) {
        boolean hov = mouseX >= x && mouseX < x + w && mouseY >= y && mouseY < y + h;
        int border = selected ? CrossTieUiTheme.ARGB_ACCENT_PRIMARY
                : (hov ? CrossTieUiTheme.ARGB_ACCENT_PRIMARY_TRANSLUCENT : CrossTieUiTheme.ARGB_BORDER);
        int bg = selected ? CrossTieUiTheme.ARGB_BG_PANEL : CrossTieUiTheme.ARGB_BG_DARK_TRANSLUCENT;
        int col = selected ? CrossTieUiTheme.RGB_ACCENT_SECONDARY : CrossTieUiTheme.RGB_TEXT_MUTED;
        Gui.drawRect(x, y, x + w, y + h, border);
        Gui.drawRect(x + 1, y + 1, x + w - 1, y + h - 1, bg);
        int tw = this.fontRendererObj.getStringWidth(label);
        this.fontRendererObj.drawStringWithShadow(label, x + (w - tw) / 2, y + 4, col);
    }

    private static boolean hitTab(int mouseX, int x, int w) {
        return mouseX >= x && mouseX < x + w;
    }

    private int getListAreaTop() {
        return this.isMultiplayer ? 74 : 56;
    }

    private int getListAreaBottom() {
        return this.height - 10;
    }

    private int getListAreaRight() {
        int detailW = Math.min(210, Math.max(150, this.width * 36 / 100));
        return Math.max(160, this.width - detailW - 18);
    }

    private static int getGridColumns(int contentW) {
        return Math.max(1, (contentW + GRID_GAP) / (GRID_CARD_W + GRID_GAP));
    }

    private String getViewModeLabel() {
        return I18n.format(this.gridMode ? "crosstie.packmanager.view_grid" : "crosstie.packmanager.view_list");
    }

    private static int countUpdates(List<PackManifestEntry> list) {
        int c = 0;
        for (int i = 0; i < list.size(); i++) {
            if (list.get(i).status == PackManifestEntry.UpdateStatus.UPDATE_AVAILABLE) c++;
        }
        return c;
    }

    private static int countManaged(List<PackManifestEntry> list) {
        int c = 0;
        for (int i = 0; i < list.size(); i++) {
            if (list.get(i).hasManifest) c++;
        }
        return c;
    }

    private void enableScissor(int x, int y, int w, int h) {
        ScaledResolution sr = new ScaledResolution(this.mc, this.mc.displayWidth, this.mc.displayHeight);
        int sf = sr.getScaleFactor();
        int sx = x * sf;
        int sy = this.mc.displayHeight - (y + h) * sf;
        int sw = Math.max(0, w * sf);
        int sh = Math.max(0, h * sf);
        GL11.glEnable(GL11.GL_SCISSOR_TEST);
        GL11.glScissor(sx, sy, sw, sh);
    }

    private void showToast(String msg) {
        this.toastMessage = msg != null ? msg : "";
        this.toastExpireMs = System.currentTimeMillis() + 2500L;
    }

    private void openModsFolder() {
        try {
            File mods = new File(PackDiagnosticsScanner.resolveGameRootDirectory(), "mods");
            if (mods.isDirectory() && Desktop.isDesktopSupported()) {
                Desktop.getDesktop().open(mods);
            }
        } catch (Throwable ignored) {
        }
    }

    private void openUrlInBrowser(String url) {
        if (url == null || !url.toLowerCase(Locale.ROOT).startsWith("https://")) {
            return;
        }
        try {
            if (Desktop.isDesktopSupported()) {
                Desktop.getDesktop().browse(new URI(url));
            }
        } catch (Throwable ignored) {
        }
    }

    private static String buildTemplateJson(PackManifestEntry e) {
        return "{\n"
                + "  \"schemaVersion\": 1,\n"
                + "  \"packId\": \"" + e.packId + "\",\n"
                + "  \"name\": \"" + e.displayName + "\",\n"
                + "  \"author\": \"YourName\",\n"
                + "  \"version\": \"1.0.0\",\n"
                + "  \"updateUrl\": \"https://raw.githubusercontent.com/USER/REPO/main/update.json\",\n"
                + "  \"homepageUrl\": \"https://github.com/USER/REPO\",\n"
                + "  \"downloadUrl\": \"https://github.com/USER/REPO/releases\",\n"
                + "  \"description\": \"\"\n"
                + "}";
    }

    // ---- 右クリックコンテキストメニュー & 確認モーダル ----

    private void openContextMenu(PackManifestEntry entry, int mx, int my) {
        List<ContextMenuItem> items = new ArrayList<ContextMenuItem>();
        String dlUrl = entry.getEffectiveDownloadUrl();
        boolean hasDl = !dlUrl.isEmpty();
        boolean hasHome = !entry.homepageUrl.isEmpty();
        boolean hasLocal = (this.scopeTab != ScopeTab.SERVER
                && entry.sourceFile != null && entry.sourceFile.exists());
        String pendingOp = hasLocal ? PackFileOperations.getPendingOp(entry.sourceFile) : null;

        if (hasDl) {
            items.add(new ContextMenuItem(ContextAction.OPEN_DL,
                    I18n.format("crosstie.packmanager.btn_download"),
                    CrossTieUiTheme.RGB_TEXT_PRIMARY, false));
        }
        if (hasHome) {
            items.add(new ContextMenuItem(ContextAction.OPEN_HOME,
                    I18n.format("crosstie.packmanager.btn_homepage"),
                    CrossTieUiTheme.RGB_TEXT_PRIMARY, false));
        }
        if (hasDl) {
            items.add(new ContextMenuItem(ContextAction.COPY_URL,
                    I18n.format("crosstie.packmanager.btn_copy_url"),
                    CrossTieUiTheme.RGB_TEXT_PRIMARY, false));
        }
        if (entry.hasManifest && entry.status == PackManifestEntry.UpdateStatus.UPDATE_AVAILABLE) {
            String muteLabel = PackUpdateService.INSTANCE.isUpdateMuted(entry)
                    ? I18n.format("crosstie.packmanager.btn_unmute")
                    : I18n.format("crosstie.packmanager.btn_mute");
            items.add(new ContextMenuItem(ContextAction.TOGGLE_MUTE, muteLabel,
                    CrossTieUiTheme.RGB_TEXT_PRIMARY, false));
        }
        if (!entry.hasManifest && hasLocal) {
            items.add(new ContextMenuItem(ContextAction.COPY_TEMPLATE,
                    I18n.format("crosstie.packmanager.btn_copy_template"),
                    CrossTieUiTheme.RGB_TEXT_PRIMARY, false));
        }
        if (hasLocal) {
            items.add(new ContextMenuItem(ContextAction.REVEAL_FOLDER,
                    I18n.format("crosstie.packmanager.ctx_reveal"),
                    CrossTieUiTheme.RGB_TEXT_PRIMARY, false));
        }

        boolean hadUpper = !items.isEmpty();
        if (hasLocal) {
            if (!"DELETE".equals(pendingOp)) {
                if (entry.disabled) {
                    items.add(new ContextMenuItem(ContextAction.ENABLE,
                            I18n.format("crosstie.packmanager.ctx_enable"),
                            CrossTieUiTheme.RGB_ACCENT_PRIMARY, hadUpper));
                } else {
                    items.add(new ContextMenuItem(ContextAction.DISABLE,
                            I18n.format("crosstie.packmanager.ctx_disable"),
                            COLOR_DISABLE, hadUpper));
                }
                hadUpper = false;
            }
            items.add(new ContextMenuItem(ContextAction.DELETE,
                    I18n.format("crosstie.packmanager.ctx_delete"),
                    COLOR_DELETE, hadUpper));
        }

        if (items.isEmpty()) {
            closeContextMenu();
            return;
        }

        int maxW = 92;
        int totalH = CTX_PAD * 2;
        for (int i = 0; i < items.size(); i++) {
            ContextMenuItem it = items.get(i);
            int w = this.fontRendererObj.getStringWidth(it.label) + 18;
            if (w > maxW) {
                maxW = w;
            }
            if (it.separatorBefore) {
                totalH += CTX_SEP_H;
            }
            totalH += CTX_ITEM_H;
        }

        int px = mx;
        int py = my;
        if (px + maxW > this.width - 6) {
            px = Math.max(6, this.width - maxW - 6);
        }
        if (py + totalH > this.height - 6) {
            py = Math.max(6, this.height - totalH - 6);
        }

        this.contextTarget = entry;
        this.contextItems = items;
        this.contextX = px;
        this.contextY = py;
        this.contextW = maxW;
        this.contextH = totalH;
    }

    private void closeContextMenu() {
        this.contextTarget = null;
        this.contextItems = Collections.emptyList();
    }

    private void drawContextMenu(int mouseX, int mouseY) {
        int x = this.contextX;
        int y = this.contextY;
        int w = this.contextW;
        int h = this.contextH;
        Gui.drawRect(x - 1, y - 1, x + w + 1, y + h + 1, CrossTieUiTheme.ARGB_BORDER);
        Gui.drawRect(x, y, x + w, y + h, 0xF5161B20);
        Gui.drawRect(x, y, x + w, y + 1, CrossTieUiTheme.ARGB_ACCENT_PRIMARY);

        int cy = y + CTX_PAD;
        for (int i = 0; i < this.contextItems.size(); i++) {
            ContextMenuItem it = this.contextItems.get(i);
            if (it.separatorBefore) {
                Gui.drawRect(x + 5, cy + 2, x + w - 5, cy + 3, 0x6640505A);
                cy += CTX_SEP_H;
            }
            boolean hov = mouseX >= x + 1 && mouseX < x + w - 1 && mouseY >= cy && mouseY < cy + CTX_ITEM_H;
            if (hov) {
                Gui.drawRect(x + 2, cy, x + w - 2, cy + CTX_ITEM_H, 0x5528BAA5);
            }
            this.fontRendererObj.drawStringWithShadow(it.label, x + 8, cy + 4, it.color);
            cy += CTX_ITEM_H;
        }
    }

    private boolean handleContextMenuClick(int mouseX, int mouseY) {
        int x = this.contextX;
        int y = this.contextY;
        int w = this.contextW;
        int h = this.contextH;
        if (mouseX < x || mouseX > x + w || mouseY < y || mouseY > y + h) {
            return false;
        }
        int cy = y + CTX_PAD;
        for (int i = 0; i < this.contextItems.size(); i++) {
            ContextMenuItem it = this.contextItems.get(i);
            if (it.separatorBefore) {
                cy += CTX_SEP_H;
            }
            if (mouseY >= cy && mouseY < cy + CTX_ITEM_H) {
                PackManifestEntry target = this.contextTarget;
                closeContextMenu();
                if (target != null) {
                    requestAction(it.action, target);
                }
                return true;
            }
            cy += CTX_ITEM_H;
        }
        return true;
    }

    private void requestAction(ContextAction action, PackManifestEntry target) {
        if (action == null || target == null) {
            return;
        }
        if (shouldConfirmAction(action)) {
            this.confirmAction = action;
            this.confirmTarget = target;
            this.confirmDontAskAgain = false;
            return;
        }
        executeContextAction(action, target);
    }

    private static boolean shouldConfirmAction(ContextAction action) {
        String mode = CrossTieConfig.packManagerConfirmMode;
        if ("NONE".equalsIgnoreCase(mode)) {
            return false;
        }
        if ("ALL".equalsIgnoreCase(mode)) {
            return true;
        }
        // DESTRUCTIVE_ONLY (デフォルト): 無効化と削除のみ確認
        return action == ContextAction.DISABLE || action == ContextAction.DELETE;
    }

    private void closeConfirmModal() {
        this.confirmAction = null;
        this.confirmTarget = null;
        this.confirmDontAskAgain = false;
    }

    private int[] getConfirmModalBounds() {
        int mw = Math.min(310, Math.max(220, this.width - 40));
        int mh = 132;
        int mx = (this.width - mw) / 2;
        int my = (this.height - mh) / 2;
        return new int[] { mx, my, mw, mh };
    }

    private void drawConfirmModal(int mouseX, int mouseY) {
        Gui.drawRect(0, 0, this.width, this.height, 0xAA0C1014);

        int[] b = getConfirmModalBounds();
        int mx = b[0], my = b[1], mw = b[2], mh = b[3];

        int accentRgb = (this.confirmAction == ContextAction.DELETE) ? COLOR_DELETE
                : (this.confirmAction == ContextAction.DISABLE ? COLOR_DISABLE : CrossTieUiTheme.RGB_ACCENT_PRIMARY);
        int accentArgb = 0xFF000000 | accentRgb;

        Gui.drawRect(mx - 1, my - 1, mx + mw + 1, my + mh + 1, CrossTieUiTheme.ARGB_BORDER);
        Gui.drawRect(mx, my, mx + mw, my + mh, 0xF8181E24);
        Gui.drawRect(mx, my, mx + mw, my + 2, accentArgb);

        // タイトル
        String title = getConfirmTitle(this.confirmAction);
        this.fontRendererObj.drawStringWithShadow(title, mx + 12, my + 11, accentRgb);

        // 対象パック名・パス
        String nameLine = this.confirmTarget != null ? this.confirmTarget.displayName : "";
        String pathLine = this.confirmTarget != null ? this.confirmTarget.relativePath : "";
        this.fontRendererObj.drawStringWithShadow(
                this.fontRendererObj.trimStringToWidth(nameLine, mw - 24),
                mx + 12, my + 28, CrossTieUiTheme.RGB_TEXT_PRIMARY);
        this.fontRendererObj.drawString(
                this.fontRendererObj.trimStringToWidth(pathLine, mw - 24),
                mx + 12, my + 40, CrossTieUiTheme.RGB_TEXT_MUTED);

        // 説明文（最大 2 行）
        String desc = getConfirmDescription(this.confirmAction, this.confirmTarget);
        @SuppressWarnings("unchecked")
        List<String> lines = this.fontRendererObj.listFormattedStringToWidth(desc, mw - 24);
        int dy = my + 56;
        for (int i = 0; i < Math.min(2, lines.size()); i++) {
            this.fontRendererObj.drawString(lines.get(i), mx + 12, dy, CrossTieUiTheme.RGB_TEXT_PRIMARY);
            dy += 11;
        }

        // チェックボックス: 次回から確認しない
        int cbX = mx + 12;
        int cbY = my + mh - 46;
        int cbSz = 10;
        boolean cbHov = mouseX >= cbX && mouseX < mx + mw - 12 && mouseY >= cbY - 2 && mouseY < cbY + cbSz + 2;
        Gui.drawRect(cbX, cbY, cbX + cbSz, cbY + cbSz,
                cbHov ? CrossTieUiTheme.ARGB_ACCENT_PRIMARY : CrossTieUiTheme.ARGB_BORDER);
        Gui.drawRect(cbX + 1, cbY + 1, cbX + cbSz - 1, cbY + cbSz - 1, 0xFF101418);
        if (this.confirmDontAskAgain) {
            Gui.drawRect(cbX + 3, cbY + 3, cbX + cbSz - 3, cbY + cbSz - 3, CrossTieUiTheme.ARGB_ACCENT_PRIMARY);
        }
        this.fontRendererObj.drawString(I18n.format("crosstie.packmanager.confirm_dont_ask"),
                cbX + cbSz + 6, cbY + 1,
                cbHov ? CrossTieUiTheme.RGB_ACCENT_SECONDARY : CrossTieUiTheme.RGB_TEXT_MUTED);

        // 実行 / キャンセルボタン
        int btnW = 86;
        int btnH = 20;
        int btnY = my + mh - 28;
        int cancelX = mx + mw - 12 - btnW;
        int okX = cancelX - 8 - btnW;

        boolean okHov = mouseX >= okX && mouseX < okX + btnW && mouseY >= btnY && mouseY < btnY + btnH;
        Gui.drawRect(okX, btnY, okX + btnW, btnY + btnH, okHov ? accentArgb : (0xAA000000 | accentRgb));
        Gui.drawRect(okX + 1, btnY + 1, okX + btnW - 1, btnY + btnH - 1, okHov ? 0xFF242D34 : 0xFF1B2228);
        String okLabel = getConfirmOkLabel(this.confirmAction);
        int okTw = this.fontRendererObj.getStringWidth(okLabel);
        this.fontRendererObj.drawStringWithShadow(okLabel, okX + (btnW - okTw) / 2, btnY + 6, accentRgb);

        boolean cancelHov = mouseX >= cancelX && mouseX < cancelX + btnW && mouseY >= btnY && mouseY < btnY + btnH;
        Gui.drawRect(cancelX, btnY, cancelX + btnW, btnY + btnH,
                cancelHov ? CrossTieUiTheme.ARGB_ACCENT_PRIMARY : CrossTieUiTheme.ARGB_BORDER);
        Gui.drawRect(cancelX + 1, btnY + 1, cancelX + btnW - 1, btnY + btnH - 1,
                cancelHov ? 0xFF242D34 : 0xFF1B2228);
        String cancelLabel = I18n.format("gui.cancel");
        int cancelTw = this.fontRendererObj.getStringWidth(cancelLabel);
        this.fontRendererObj.drawStringWithShadow(cancelLabel, cancelX + (btnW - cancelTw) / 2, btnY + 6,
                CrossTieUiTheme.RGB_TEXT_PRIMARY);
    }

    private void handleConfirmModalClick(int mouseX, int mouseY) {
        int[] b = getConfirmModalBounds();
        int mx = b[0], my = b[1], mw = b[2], mh = b[3];

        // チェックボックス
        int cbX = mx + 12;
        int cbY = my + mh - 46;
        if (mouseX >= cbX && mouseX < mx + mw - 12 && mouseY >= cbY - 2 && mouseY < cbY + 12) {
            this.confirmDontAskAgain = !this.confirmDontAskAgain;
            return;
        }

        int btnW = 86;
        int btnH = 20;
        int btnY = my + mh - 28;
        int cancelX = mx + mw - 12 - btnW;
        int okX = cancelX - 8 - btnW;

        if (mouseX >= okX && mouseX < okX + btnW && mouseY >= btnY && mouseY < btnY + btnH) {
            ContextAction act = this.confirmAction;
            PackManifestEntry target = this.confirmTarget;
            boolean disableConfirm = this.confirmDontAskAgain;
            closeConfirmModal();
            if (disableConfirm) {
                CrossTieConfig.setPackManagerConfirmMode("NONE");
            }
            if (act != null && target != null) {
                executeContextAction(act, target);
            }
            return;
        }

        if (mouseX >= cancelX && mouseX < cancelX + btnW && mouseY >= btnY && mouseY < btnY + btnH) {
            closeConfirmModal();
            return;
        }

        // モーダル外クリックでキャンセル
        if (mouseX < mx || mouseX > mx + mw || mouseY < my || mouseY > my + mh) {
            closeConfirmModal();
        }
    }

    private String getConfirmTitle(ContextAction action) {
        if (action == ContextAction.DISABLE) return I18n.format("crosstie.packmanager.confirm_disable_title");
        if (action == ContextAction.ENABLE) return I18n.format("crosstie.packmanager.confirm_enable_title");
        if (action == ContextAction.DELETE) return I18n.format("crosstie.packmanager.confirm_delete_title");
        return I18n.format("crosstie.packmanager.confirm_action_title");
    }

    private String getConfirmDescription(ContextAction action, PackManifestEntry target) {
        if (action == ContextAction.DISABLE) {
            return I18n.format(target != null && target.isDirectory
                    ? "crosstie.packmanager.confirm_disable_dir_desc"
                    : "crosstie.packmanager.confirm_disable_zip_desc");
        }
        if (action == ContextAction.ENABLE) {
            return I18n.format("crosstie.packmanager.confirm_enable_desc");
        }
        if (action == ContextAction.DELETE) {
            return I18n.format(PackFileOperations.isTrashSupported()
                    ? "crosstie.packmanager.confirm_delete_trash_desc"
                    : "crosstie.packmanager.confirm_delete_perm_desc");
        }
        return I18n.format("crosstie.packmanager.confirm_generic_desc");
    }

    private String getConfirmOkLabel(ContextAction action) {
        if (action == ContextAction.DISABLE) return I18n.format("crosstie.packmanager.ctx_disable");
        if (action == ContextAction.ENABLE) return I18n.format("crosstie.packmanager.ctx_enable");
        if (action == ContextAction.DELETE) return I18n.format("crosstie.packmanager.ctx_delete");
        return I18n.format("gui.yes");
    }

    private void executeContextAction(ContextAction action, PackManifestEntry target) {
        switch (action) {
            case OPEN_DL:
                openUrlInBrowser(target.getEffectiveDownloadUrl());
                break;
            case OPEN_HOME:
                openUrlInBrowser(!target.homepageUrl.isEmpty() ? target.homepageUrl : target.getEffectiveDownloadUrl());
                break;
            case COPY_URL:
                String u = target.getEffectiveDownloadUrl();
                if (!u.isEmpty()) {
                    setClipboardString(u);
                    showToast(I18n.format("crosstie.gui.imagePreview.copied"));
                }
                break;
            case TOGGLE_MUTE:
                if (PackUpdateService.INSTANCE.isUpdateMuted(target)) {
                    PackUpdateService.INSTANCE.unmuteUpdate(target);
                    showToast(I18n.format("crosstie.packmanager.unmuted"));
                } else {
                    PackUpdateService.INSTANCE.muteUpdate(target);
                    showToast(I18n.format("crosstie.packmanager.muted"));
                }
                updateDetailButtons();
                break;
            case COPY_TEMPLATE:
                setClipboardString(buildTemplateJson(target));
                showToast(I18n.format("crosstie.packmanager.template_copied"));
                break;
            case REVEAL_FOLDER:
                PackFileOperations.revealInFileManager(target.sourceFile);
                break;
            case DISABLE: {
                PackFileOperations.OpResult res = PackFileOperations.disablePack(target);
                handleFileOpResult(res, "crosstie.packmanager.toast_disabled");
                break;
            }
            case ENABLE: {
                PackFileOperations.OpResult res = PackFileOperations.enablePack(target);
                handleFileOpResult(res, "crosstie.packmanager.toast_enabled");
                break;
            }
            case DELETE: {
                PackFileOperations.OpResult res = PackFileOperations.deletePack(target);
                handleFileOpResult(res, res.usedTrash
                        ? "crosstie.packmanager.toast_trashed"
                        : "crosstie.packmanager.toast_deleted");
                break;
            }
            default:
                break;
        }
    }

    private void handleFileOpResult(PackFileOperations.OpResult res, String doneKey) {
        if (res.status == PackFileOperations.OpStatus.DONE) {
            showToast(I18n.format(doneKey));
            PackUpdateService.INSTANCE.refreshAsync(true, false, null);
        } else if (res.status == PackFileOperations.OpStatus.PENDING_RESTART) {
            showToast(I18n.format("crosstie.packmanager.toast_pending_restart"));
        } else if (res.status == PackFileOperations.OpStatus.CONFLICT) {
            showToast(I18n.format("crosstie.packmanager.toast_conflict", res.detail));
        } else {
            showToast(I18n.format("crosstie.packmanager.toast_op_failed"));
        }
    }

    private static String formatSize(long bytes) {
        if (bytes >= 1024L * 1024L) {
            return String.format(Locale.ROOT, "%.1f MB", bytes / (1024.0D * 1024.0D));
        }
        if (bytes >= 1024L) {
            return String.format(Locale.ROOT, "%.1f KB", bytes / 1024.0D);
        }
        return bytes + " B";
    }
}
