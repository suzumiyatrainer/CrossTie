package net.suzumiya.crosstie.client;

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
import net.suzumiya.crosstie.CrossTieConfig;
import net.suzumiya.crosstie.version.CrossTieModUpdateChecker;

/**
 * 番外編: CrossTie 本体の新しい GitHub リリースが検出された際、
 * ワールド／サーバー参加ごとに 1 通限り（RTM モデルパック通知とは独立して）チャット通知するクライアントハンドラ。
 */
@SideOnly(Side.CLIENT)
public final class CrossTieModUpdateNotifier {

    public static final CrossTieModUpdateNotifier INSTANCE = new CrossTieModUpdateNotifier();

    private boolean pendingNotifyForSession = false;
    private int waitTicks = 0;

    private CrossTieModUpdateNotifier() {
    }

    @SubscribeEvent
    public void onClientConnected(FMLNetworkEvent.ClientConnectedToServerEvent event) {
        this.pendingNotifyForSession = true;
        this.waitTicks = 0;
    }

    @SubscribeEvent
    public void onClientDisconnected(FMLNetworkEvent.ClientDisconnectionFromServerEvent event) {
        this.pendingNotifyForSession = false;
        this.waitTicks = 0;
    }

    @SubscribeEvent
    public void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !this.pendingNotifyForSession) {
            return;
        }
        if (!CrossTieConfig.enableModUpdateChecker) {
            this.pendingNotifyForSession = false;
            return;
        }
        Minecraft mc = Minecraft.getMinecraft();
        if (mc == null || mc.thePlayer == null || mc.ingameGUI == null || mc.ingameGUI.getChatGUI() == null) {
            return;
        }
        // 参加直後のログ流れに埋もれないよう約 1.5 秒待機
        if (this.waitTicks < 30) {
            this.waitTicks++;
            return;
        }
        if (!CrossTieModUpdateChecker.isCheckCompleted()) {
            return;
        }
        this.pendingNotifyForSession = false;

        CrossTieModUpdateChecker.ReleaseInfo info = CrossTieModUpdateChecker.getLatestNewerRelease();
        if (info == null) {
            return;
        }

        ChatComponentText root = new ChatComponentText("[CrossTie] ");
        root.setChatStyle(new ChatStyle().setColor(EnumChatFormatting.DARK_AQUA));

        String msgText = I18n.format("crosstie.update.mod.available", info.currentVersion, info.latestTag) + " ";
        ChatComponentText body = new ChatComponentText(msgText);
        body.setChatStyle(new ChatStyle().setColor(EnumChatFormatting.GREEN));
        root.appendSibling(body);

        String btnLabel = I18n.format("crosstie.update.mod.open_releases");
        String hoverText = info.publishedAt != null && !info.publishedAt.isEmpty()
                ? info.releaseName + " (" + info.publishedAt + ")"
                : info.releaseName;
        ChatComponentText linkBtn = new ChatComponentText(btnLabel);
        linkBtn.setChatStyle(new ChatStyle()
                .setColor(EnumChatFormatting.AQUA)
                .setUnderlined(true)
                .setChatClickEvent(new ClickEvent(ClickEvent.Action.OPEN_URL, info.htmlUrl))
                .setChatHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT, new ChatComponentText(hoverText))));
        root.appendSibling(linkBtn);

        mc.ingameGUI.getChatGUI().printChatMessage(root);
    }
}
