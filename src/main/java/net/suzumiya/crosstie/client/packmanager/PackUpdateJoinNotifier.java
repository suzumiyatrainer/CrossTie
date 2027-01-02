package net.suzumiya.crosstie.client.packmanager;

import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.TickEvent;
import cpw.mods.fml.common.network.FMLNetworkEvent;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.I18n;
import net.minecraft.event.ClickEvent;
import net.minecraft.event.HoverEvent;
import net.minecraft.util.ChatComponentText;
import net.minecraft.util.ChatStyle;
import net.minecraft.util.EnumChatFormatting;
import net.suzumiya.crosstie.CrossTie;
import net.suzumiya.crosstie.CrossTieConfig;
import net.suzumiya.crosstie.client.reload.PackFingerprintIndex;
import net.suzumiya.crosstie.gui.RTMReloadPacksLogic;
import net.suzumiya.crosstie.packmanager.PackUpdateService;

import java.io.File;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.zip.ZipFile;

/**
 * D-9: ワールド／サーバー参加ごとの 1 通限り更新件数通知、
 * および PackManager クローズ時のバックグラウンド自動差分リロード（D-3 連携）を制御するクライアントハンドラ。
 */
@SideOnly(Side.CLIENT)
public final class PackUpdateJoinNotifier {

    public static final PackUpdateJoinNotifier INSTANCE = new PackUpdateJoinNotifier();

    private static final long RELOAD_DEBOUNCE_MS = 500L;

    private boolean pendingJoinNotify = false;
    private int waitTicks = 0;

    // 終了時バックグラウンド差分リロード管理
    private final AtomicBoolean bgReloadScheduled = new AtomicBoolean(false);
    private volatile Thread activeBgReloadThread = null;
    private volatile boolean pendingMainThreadFinish = false;
    private volatile boolean pendingFullReloadHint = false;

    private PackUpdateJoinNotifier() {
    }

    @SubscribeEvent
    public void onClientConnected(FMLNetworkEvent.ClientConnectedToServerEvent event) {
        PackParityCache.clear();
        this.pendingJoinNotify = true;
        this.waitTicks = 0;
        PackUpdateService.INSTANCE.refreshAsync(false, false, null);
    }

    @SubscribeEvent
    public void onClientDisconnected(FMLNetworkEvent.ClientDisconnectionFromServerEvent event) {
        PackParityCache.clear();
        this.pendingJoinNotify = false;
        this.waitTicks = 0;
    }

    /**
     * PackManager GUI を閉じた際に 500ms デバウンス付きでバックグラウンド差分リロードを予約する。
     */
    public void scheduleBackgroundDiffReloadOnClose() {
        if (!CrossTieConfig.packManagerAutoDiffReloadOnClose) {
            return;
        }
        if (this.activeBgReloadThread != null && this.activeBgReloadThread.isAlive()) {
            return;
        }
        if (!this.bgReloadScheduled.compareAndSet(false, true)) {
            return;
        }

        Thread watcher = new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    Thread.sleep(RELOAD_DEBOUNCE_MS);
                    PackFingerprintIndex.DiffResult diff = PackFingerprintIndex.computeDiff();
                    if (!diff.hasBaseline || !diff.hasAnyChanges()) {
                        return;
                    }
                    // I-4: 追加・変更された ZIP がまだ書き込みロック中なら安全スキップ
                    for (File f : diff.getChangedFiles()) {
                        if (f != null && f.isFile() && f.getName().toLowerCase().endsWith(".zip")) {
                            if (!isZipReadable(f)) {
                                CrossTie.LOGGER.info("[CrossTie-PackManager] Skipped auto diff reload (file busy): {}",
                                        f.getName());
                                return;
                            }
                        }
                    }

                    // ワールド参加中にパック削除などフルリロード必須の変更があった場合は安全案内のみ
                    Minecraft mc = Minecraft.getMinecraft();
                    boolean inWorld = (mc != null && mc.theWorld != null);
                    if (inWorld && !diff.removed.isEmpty()) {
                        pendingFullReloadHint = true;
                        return;
                    }

                    Thread reloadThread = RTMReloadPacksLogic.reloadPacks(false);
                    activeBgReloadThread = reloadThread;
                    reloadThread.join();
                    pendingMainThreadFinish = true;
                } catch (Throwable t) {
                    CrossTie.LOGGER.warn("[CrossTie-PackManager] Background diff reload failed", t);
                } finally {
                    bgReloadScheduled.set(false);
                }
            }
        }, "CrossTie-PackManager-AutoDiffReload");
        watcher.setDaemon(true);
        watcher.start();
    }

    @SubscribeEvent
    public void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        Minecraft mc = Minecraft.getMinecraft();

        // 1. バックグラウンド差分リロードのメインスレッド完遂処理
        if (this.pendingMainThreadFinish) {
            this.pendingMainThreadFinish = false;
            this.activeBgReloadThread = null;
            try {
                RTMReloadPacksLogic.finishReloadOnMainThread();
                if (!RTMReloadPacksLogic.lastReloadFailed
                        && RTMReloadPacksLogic.lastReloadMode != RTMReloadPacksLogic.ReloadMode.NO_CHANGES) {
                    double sec = RTMReloadPacksLogic.lastElapsedMs / 1000.0D;
                    if (mc != null && mc.thePlayer != null && mc.ingameGUI != null) {
                        sendChatInfo(mc, I18n.format("crosstie.packmanager.bg_reload_done",
                                RTMReloadPacksLogic.lastChangedPackCount,
                                RTMReloadPacksLogic.lastReloadedModelCount,
                                String.format(java.util.Locale.ROOT, "%.1f", sec)), EnumChatFormatting.GREEN);
                    }
                }
            } catch (Throwable t) {
                CrossTie.LOGGER.warn("[CrossTie-PackManager] Failed to finish background diff reload", t);
            }
        }

        if (this.pendingFullReloadHint) {
            this.pendingFullReloadHint = false;
            if (mc != null && mc.thePlayer != null && mc.ingameGUI != null) {
                sendChatInfo(mc, I18n.format("crosstie.packmanager.bg_reload_need_title"), EnumChatFormatting.YELLOW);
            }
        }

        // 2. 参加時 1 通限りの更新件数通知
        if (!this.pendingJoinNotify) {
            return;
        }
        if (!CrossTieConfig.enablePackUpdateChecker || !CrossTieConfig.packUpdateNotifyOnJoin) {
            this.pendingJoinNotify = false;
            return;
        }
        if (mc == null || mc.thePlayer == null || mc.ingameGUI == null || mc.ingameGUI.getChatGUI() == null) {
            return;
        }
        // 本体更新通知（30 tick）の少し後に表示して重なりを避ける
        if (this.waitTicks < 45) {
            this.waitTicks++;
            return;
        }
        if (!PackUpdateService.INSTANCE.isInitialCheckDone()) {
            return;
        }
        this.pendingJoinNotify = false;

        int updateCount = PackUpdateService.INSTANCE.getUnmutedUpdateCount();
        if (updateCount <= 0) {
            return;
        }

        ChatComponentText root = new ChatComponentText("[CrossTie] ");
        root.setChatStyle(new ChatStyle().setColor(EnumChatFormatting.DARK_AQUA));

        ChatComponentText body = new ChatComponentText(
                I18n.format("crosstie.packmanager.join_notify", updateCount) + " ");
        body.setChatStyle(new ChatStyle().setColor(EnumChatFormatting.YELLOW));
        root.appendSibling(body);

        ChatComponentText openBtn = new ChatComponentText(I18n.format("crosstie.packmanager.open_gui_btn"));
        openBtn.setChatStyle(new ChatStyle()
                .setColor(EnumChatFormatting.AQUA)
                .setUnderlined(true)
                .setChatClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND, "/ctpm"))
                .setChatHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT,
                        new ChatComponentText(I18n.format("crosstie.packmanager.open_gui_hover")))));
        root.appendSibling(openBtn);

        mc.ingameGUI.getChatGUI().printChatMessage(root);
    }

    private static boolean isZipReadable(File f) {
        ZipFile z = null;
        try {
            z = new ZipFile(f);
            return true;
        } catch (Throwable t) {
            return false;
        } finally {
            if (z != null) {
                try {
                    z.close();
                } catch (Exception ignored) {
                }
            }
        }
    }

    private static void sendChatInfo(Minecraft mc, String msg, EnumChatFormatting color) {
        ChatComponentText root = new ChatComponentText("[CrossTie] ");
        root.setChatStyle(new ChatStyle().setColor(EnumChatFormatting.DARK_AQUA));
        ChatComponentText body = new ChatComponentText(msg);
        body.setChatStyle(new ChatStyle().setColor(color));
        root.appendSibling(body);
        mc.ingameGUI.getChatGUI().printChatMessage(root);
    }
}
