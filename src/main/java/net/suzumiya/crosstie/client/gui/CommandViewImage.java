package net.suzumiya.crosstie.client.gui;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import net.minecraft.client.Minecraft;
import net.minecraft.command.CommandBase;
import net.minecraft.command.ICommandSender;
import net.suzumiya.crosstie.network.CrossTiePacketHandler;
import net.suzumiya.crosstie.network.MessageRequestImagePreview;

/**
 * チャット内の画像クリックイベント等から呼び出され、
 * クライアント側で即座に画像プレビュー画面を表示するクライアント専用コマンド。
 */
@SideOnly(Side.CLIENT)
public class CommandViewImage extends CommandBase {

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
        return 0; // 一般プレイヤーがクライアント側で実行可能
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

        String target = args[0];
        if (target.startsWith("#")) {
            // 短縮トークン ID はサーバー側レジストリへ問い合わせて完全な URL を取得する
            CrossTiePacketHandler.INSTANCE.sendToServer(new MessageRequestImagePreview(target));
            return;
        }

        // スペースを含むファイル名にも対応して args[1..] を結合
        String filename = "image.png";
        if (args.length > 1) {
            StringBuilder sb = new StringBuilder();
            for (int i = 1; i < args.length; i++) {
                if (i > 1) {
                    sb.append(' ');
                }
                sb.append(args[i]);
            }
            filename = sb.toString();
        }

        final String finalFilename = filename;
        // メインスレッドで GUI を開く
        Minecraft.getMinecraft().func_152344_a(() -> {
            Minecraft.getMinecraft().displayGuiScreen(new GuiImagePreview(target, finalFilename));
        });
    }
}
