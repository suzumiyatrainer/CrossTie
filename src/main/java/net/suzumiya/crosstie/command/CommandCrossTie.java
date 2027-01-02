package net.suzumiya.crosstie.command;

import java.util.Arrays;
import java.util.List;

import cpw.mods.fml.common.Loader;
import net.minecraft.command.CommandBase;
import net.minecraft.command.ICommandSender;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.util.ChatComponentText;
import net.minecraft.util.ChatComponentTranslation;
import net.minecraft.util.ChatStyle;
import net.minecraft.util.EnumChatFormatting;
import net.suzumiya.crosstie.CrossTieConfig;
import net.suzumiya.crosstie.diagnostics.PackDiagnosticsScanner;
import net.suzumiya.crosstie.diagnostics.RtmPerformanceProfiler;
import net.suzumiya.crosstie.network.CrossTiePacketHandler;
import net.suzumiya.crosstie.network.MessageOpenPackManager;
import net.suzumiya.crosstie.packmanager.PackUpdateService;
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
        return "/crosstie <cfgr|undo|packcheck|profile|packmanager|pm>";
    }

    @Override
    public int getRequiredPermissionLevel() {
        return 2; // OP 権限が必要
    }

    @SuppressWarnings("unchecked")
    @Override
    public List<String> addTabCompletionOptions(ICommandSender sender, String[] args) {
        if (args.length == 1) {
            return getListOfStringsMatchingLastWord(args, "cfgr", "undo", "packcheck", "profile", "packmanager", "pm");
        }
        if (args.length == 2) {
            String sub = args[0].toLowerCase();
            if ("packcheck".equals(sub)) {
                return getListOfStringsMatchingLastWord(args, "duplicates", "memory");
            }
            if ("profile".equals(sub)) {
                return getListOfStringsMatchingLastWord(args, "5", "10", "15", "stop");
            }
            if ("packmanager".equals(sub) || "pm".equals(sub)) {
                return getListOfStringsMatchingLastWord(args, "s", "check");
            }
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
            case "packcheck":
                handlePackCheck(sender, args);
                break;
            case "profile":
                handleProfile(sender, args);
                break;
            case "packmanager":
            case "pm":
                handlePackManager(sender, args);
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
     * {@code /crosstie packcheck [duplicates|memory]} サブコマンドの処理。
     */
    private void handlePackCheck(ICommandSender sender, String[] args) {
        PackDiagnosticsScanner.ScanMode mode = PackDiagnosticsScanner.ScanMode.ALL;
        if (args.length >= 2) {
            String opt = args[1].toLowerCase();
            if ("duplicates".equals(opt)) {
                mode = PackDiagnosticsScanner.ScanMode.DUPLICATES;
            } else if ("memory".equals(opt)) {
                mode = PackDiagnosticsScanner.ScanMode.MEMORY;
            } else {
                sendMessage(sender, "crosstie.command.packcheck.usage", EnumChatFormatting.RED);
                return;
            }
        }
        PackDiagnosticsScanner.startAsyncScan(sender, mode);
    }

    /**
     * {@code /crosstie profile [seconds|stop]} サブコマンドの処理。
     */
    private void handleProfile(ICommandSender sender, String[] args) {
        if (args.length >= 2 && "stop".equalsIgnoreCase(args[1])) {
            RtmPerformanceProfiler.INSTANCE.stop(sender);
            return;
        }
        int seconds = RtmPerformanceProfiler.DEFAULT_DURATION_SECONDS;
        if (args.length >= 2) {
            try {
                seconds = Integer.parseInt(args[1]);
            } catch (NumberFormatException e) {
                sendMessage(sender, "crosstie.command.profile.usage", EnumChatFormatting.RED);
                return;
            }
        }
        RtmPerformanceProfiler.INSTANCE.start(sender, seconds);
    }

    /**
     * {@code /crosstie packmanager [s|check]} / {@code /ct pm [s|check]} サブコマンドの処理。
     */
    private void handlePackManager(final ICommandSender sender, String[] args) {
        String opt = (args.length >= 2 && args[1] != null) ? args[1].trim().toLowerCase() : "";
        if ("check".equals(opt)) {
            sendMessage(sender, "crosstie.packmanager.cmd.check_started", EnumChatFormatting.AQUA);
            PackUpdateService.INSTANCE.refreshAsync(true, true, new Runnable() {
                @Override
                public void run() {
                    int updates = PackUpdateService.INSTANCE.getUnmutedUpdateCount();
                    ChatComponentText root = new ChatComponentText("[CrossTie] ");
                    root.setChatStyle(new ChatStyle().setColor(EnumChatFormatting.DARK_AQUA));
                    ChatComponentTranslation body = new ChatComponentTranslation(
                            "crosstie.packmanager.cmd.check_done",
                            Integer.valueOf(PackUpdateService.INSTANCE.getEntries().size()),
                            Integer.valueOf(updates));
                    body.setChatStyle(new ChatStyle().setColor(
                            updates > 0 ? EnumChatFormatting.GOLD : EnumChatFormatting.GREEN));
                    root.appendSibling(body);
                    sender.addChatMessage(root);
                }
            });
            return;
        }
        boolean serverView = "s".equals(opt) || "server".equals(opt);
        if (sender instanceof EntityPlayerMP) {
            CrossTiePacketHandler.INSTANCE.sendTo(
                    new MessageOpenPackManager(serverView), (EntityPlayerMP) sender);
        } else {
            // コンソール実行時はサーバー側の強制チェックを実行
            sendMessage(sender, "crosstie.packmanager.cmd.check_started", EnumChatFormatting.AQUA);
            PackUpdateService.INSTANCE.refreshAsync(true, true, null);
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