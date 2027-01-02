package net.suzumiya.crosstie.client.gui;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import net.minecraft.command.CommandBase;
import net.minecraft.command.ICommandSender;
import net.minecraft.util.ChatComponentText;
import net.minecraft.util.ChatComponentTranslation;
import net.minecraft.util.ChatStyle;
import net.minecraft.util.EnumChatFormatting;
import net.suzumiya.crosstie.client.util.ReportEditorLauncher;
import net.suzumiya.crosstie.script.ScriptCrashReportWriter;

import java.io.File;

/**
 * チャットのワンクリック通知から診断レポート（D-1 / D-5 共通）を開くクライアント専用コマンド。
 * システムに VSCode が存在する場合は最優先で VSCode を起動し、無ければ既定のテキストエディタで開く。
 */
@SideOnly(Side.CLIENT)
public class CommandOpenScriptReport extends CommandBase {

    @Override
    public String getCommandName() {
        return "crosstieopenreport";
    }

    @Override
    public String getCommandUsage(ICommandSender sender) {
        return "/crosstieopenreport <token>";
    }

    @Override
    public int getRequiredPermissionLevel() {
        return 0;
    }

    @Override
    public boolean canCommandSenderUseCommand(ICommandSender sender) {
        return true;
    }

    @Override
    public void processCommand(ICommandSender sender, String[] args) {
        if (args == null || args.length < 1) {
            return;
        }
        final File target = ScriptCrashReportWriter.resolveReportByToken(args[0]);
        if (target == null || !target.isFile()) {
            ChatComponentText root = new ChatComponentText("[CrossTie] ");
            root.setChatStyle(new ChatStyle().setColor(EnumChatFormatting.DARK_AQUA));
            ChatComponentTranslation body = new ChatComponentTranslation("crosstie.script_report.not_found");
            body.setChatStyle(new ChatStyle().setColor(EnumChatFormatting.RED));
            root.appendSibling(body);
            sender.addChatMessage(root);
            return;
        }

        ReportEditorLauncher.openAsync(target);
    }
}
