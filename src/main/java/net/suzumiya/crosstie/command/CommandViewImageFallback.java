package net.suzumiya.crosstie.command;

import net.minecraft.command.CommandBase;
import net.minecraft.command.ICommandSender;
import net.minecraft.event.ClickEvent;
import net.minecraft.util.ChatComponentText;
import net.minecraft.util.ChatStyle;
import net.minecraft.util.EnumChatFormatting;
import net.suzumiya.crosstie.discord.DiscordImageLinkRegistry;

/**
 * クライアントに CrossTie が導入されていない環境でチャット内のプレビューリンクをクリックした場合の
 * サーバー側フォールバックハンドラ。ブラウザで開くリンクを案内する。
 */
public class CommandViewImageFallback extends CommandBase {

    @Override
    public String getCommandName() {
        return "crosstieview";
    }

    @Override
    public String getCommandUsage(ICommandSender sender) {
        return "/crosstieview <url|#id> [filename]";
    }

    @Override
    public int getRequiredPermissionLevel() {
        return 0; // 一般プレイヤーが実行可能
    }

    @Override
    public boolean canCommandSenderUseCommand(ICommandSender sender) {
        return true;
    }

    @Override
    public void processCommand(ICommandSender sender, String[] args) {
        if (args.length < 1) {
            return;
        }

        String url = args[0];
        if (url.startsWith("#")) {
            DiscordImageLinkRegistry.ImageLinkEntry entry = DiscordImageLinkRegistry.resolve(url);
            if (entry == null || entry.url == null || entry.url.isEmpty()) {
                sender.addChatMessage(new ChatComponentText(
                        EnumChatFormatting.DARK_AQUA + "[CrossTie] " + EnumChatFormatting.YELLOW
                                + "Image preview link expired. / この画像プレビューリンクは期限切れです。"));
                return;
            }
            url = entry.url;
        }

        ChatComponentText msg = new ChatComponentText(
                EnumChatFormatting.DARK_AQUA + "[CrossTie] " + EnumChatFormatting.YELLOW
                        + "In-game preview requires CrossTie on client. Open in browser / ブラウザで開く: ");
        ChatComponentText link = new ChatComponentText(EnumChatFormatting.AQUA + "" + EnumChatFormatting.UNDERLINE + url);
        ChatStyle style = new ChatStyle();
        style.setChatClickEvent(new ClickEvent(ClickEvent.Action.OPEN_URL, url));
        link.setChatStyle(style);
        msg.appendSibling(link);
        sender.addChatMessage(msg);
    }
}
