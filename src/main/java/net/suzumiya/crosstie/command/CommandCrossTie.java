package net.suzumiya.crosstie.command;

import java.util.Arrays;
import java.util.List;

import cpw.mods.fml.common.Loader;
import net.minecraft.command.CommandBase;
import net.minecraft.command.ICommandSender;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.util.ChatComponentText;
import net.minecraft.util.ChatComponentTranslation;
import net.minecraft.util.ChatStyle;
import net.minecraft.util.EnumChatFormatting;
import net.suzumiya.crosstie.CrossTieConfig;
import net.suzumiya.crosstie.server.McteLastUndoManager;

/**
 * CrossTie のゲーム内コマンド {@code /crosstie}（エイリアス: {@code /ct}）。
 *
 * <p>使用法:
 * <ul>
 *   <li>{@code /crosstie cfgr} — config を再読み込みする</li>
 *   <li>{@code /crosstie undo} — MCTE エディタクリア後の直前操作を Undo する</li>
 * </ul>
 *
 * <p>メッセージは {@code assets/crosstie/lang/} 以下の言語ファイルから
 * {@link StatCollector#translateToLocal(String)} 経由で取得される。
 */
public class CommandCrossTie extends CommandBase {

    @Override
    public String getCommandName() {
        return "crosstie";
    }

    @Override
    public List<String> getCommandAliases() {
        return Arrays.asList("ct");
    }

    @Override
    public String getCommandUsage(ICommandSender sender) {
        return "/crosstie <cfgr|undo>";
    }

    @Override
    public int getRequiredPermissionLevel() {
        return 2; // OP 権限が必要
    }

    @SuppressWarnings("unchecked")
    @Override
    public List<String> addTabCompletionOptions(ICommandSender sender, String[] args) {
        if (args.length == 1) {
            return getListOfStringsMatchingLastWord(args, "cfgr", "undo");
        }
        return null;
    }

    @Override
    public void processCommand(ICommandSender sender, String[] args) {
        if (args.length < 1) {
            sendMessage(sender, "crosstie.command.usage", EnumChatFormatting.RED);
            return;
        }

        String subCommand = args[0].toLowerCase();

        switch (subCommand) {
            case "cfgr":
                handleCfgr(sender);
                break;
            case "undo":
                handleUndo(sender);
                break;
            default:
                sendMessage(sender, "crosstie.command.unknown", EnumChatFormatting.RED);
                sendMessage(sender, "crosstie.command.usage", EnumChatFormatting.RED);
                break;
        }
    }

    /**
     * {@code /crosstie cfgr} サブコマンドの処理。
     * config を再読み込みし、再起動が必要な場合はその旨を通知する。
     */
    private void handleCfgr(ICommandSender sender) {
        CrossTieConfig.reload();

        // 成功メッセージ（緑色）
        sendMessage(sender, "crosstie.command.cfgr.success", EnumChatFormatting.GREEN);

        // 再起動が必要な設定項目が変更された場合、黄色で警告
        if (CrossTieConfig.requiresRestart) {
            sendMessage(sender, "crosstie.command.cfgr.restart_note", EnumChatFormatting.YELLOW);
        }
    }

    /**
     * {@code /crosstie undo} サブコマンドの処理。
     * MCTE エディタクリア後の直前操作を Undo する。
     */
    private void handleUndo(ICommandSender sender) {
        if (!(sender instanceof EntityPlayer)) {
            sendMessage(sender, "crosstie.command.undo.player_only", EnumChatFormatting.RED);
            return;
        }
        if (!Loader.isModLoaded("MCTE")) {
            sendMessage(sender, "crosstie.command.undo.no_mcte", EnumChatFormatting.RED);
            return;
        }
        EntityPlayer player = (EntityPlayer) sender;
        if (!McteLastUndoManager.undoCommand(player)) {
            sendMessage(sender, "crosstie.command.undo.empty", EnumChatFormatting.YELLOW);
        }
    }

    /**
     * プレフィックス付きの翻訳メッセージを送信する。
     *
     * <p>「CrossTie」部分は Dark Aqua 色で表示され、本文は {@link ChatComponentTranslation}
     * としてクライアント側の言語設定に応じて自動翻訳される。
     *
     * @param sender  コマンド送信者
     * @param langKey 翻訳キー
     * @param color   メッセージ本文の色
     */
    private void sendMessage(ICommandSender sender, String langKey, EnumChatFormatting color) {
        ChatComponentText root = new ChatComponentText("[CrossTie] ");
        root.setChatStyle(new ChatStyle().setColor(EnumChatFormatting.DARK_AQUA));
        ChatComponentTranslation body = new ChatComponentTranslation(langKey);
        body.setChatStyle(new ChatStyle().setColor(color));
        root.appendSibling(body);
        sender.addChatMessage(root);
    }
}