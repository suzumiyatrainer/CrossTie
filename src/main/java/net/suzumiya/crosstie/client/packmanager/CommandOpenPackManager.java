package net.suzumiya.crosstie.client.packmanager;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import net.minecraft.client.Minecraft;
import net.minecraft.command.CommandBase;
import net.minecraft.command.ICommandSender;
import net.minecraft.util.ChatComponentText;
import net.minecraft.util.ChatStyle;
import net.minecraft.util.EnumChatFormatting;

import java.util.Arrays;
import java.util.List;

/**
 * D-9: チャット通知のクリックおよび一般プレイヤー向けのクライアントコマンド {@code /ctpm [s]}。
 */
@SideOnly(Side.CLIENT)
public final class CommandOpenPackManager extends CommandBase {

    @Override
    public String getCommandName() {
        return "crosstiepackmanager";
    }

    @Override
    public List<String> getCommandAliases() {
        return Arrays.asList("ctpm");
    }

    @Override
    public String getCommandUsage(ICommandSender sender) {
        return "/ctpm [s]";
    }

    @Override
    public int getRequiredPermissionLevel() {
        return 0;
    }

    @Override
    public boolean canCommandSenderUseCommand(ICommandSender sender) {
        return true;
    }

    @SuppressWarnings("unchecked")
    @Override
    public List<String> addTabCompletionOptions(ICommandSender sender, String[] args) {
        if (args.length == 1) {
            return getListOfStringsMatchingLastWord(args, "s");
        }
        return null;
    }

    @Override
    public void processCommand(ICommandSender sender, String[] args) {
        boolean serverView = args.length >= 1 && "s".equalsIgnoreCase(args[0]);
        Minecraft mc = Minecraft.getMinecraft();
        if (mc == null) {
            return;
        }
        if (serverView && mc.isSingleplayer()) {
            ChatComponentText msg = new ChatComponentText("[CrossTie] Singleplayer: showing local packs.");
            msg.setChatStyle(new ChatStyle().setColor(EnumChatFormatting.GRAY));
            sender.addChatMessage(msg);
            serverView = false;
        }
        mc.displayGuiScreen(new GuiModelPackManager(null, serverView));
    }
}
