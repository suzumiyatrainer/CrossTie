package net.suzumiya.crosstie.diagnostics;

import cpw.mods.fml.common.FMLCommonHandler;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import net.minecraft.client.Minecraft;
import net.minecraft.command.ICommandSender;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.event.ClickEvent;
import net.minecraft.event.HoverEvent;
import net.minecraft.util.ChatComponentText;
import net.minecraft.util.ChatStyle;
import net.minecraft.util.EnumChatFormatting;
import net.suzumiya.crosstie.CrossTie;
import net.suzumiya.crosstie.script.ScriptCrashReportWriter;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * D-2 / D-7 統合レポート出力 & チャット要約通知クラス。
 *
 * <p>{@code (起動構成ルート)/CrossTie/PackDiagnostics/} に UTF-8 Markdown レポートを書き出し、
 * 既存 {@link ScriptCrashReportWriter#registerReportToken(File)} と連携して
 * ワンクリック起動（VSCode 最優先）リンクをチャットに送信する。</p>
 */
public final class PackDiagnosticsReportWriter {

    private static final int CHAT_TOP_LIMIT = 10;

    private PackDiagnosticsReportWriter() {
    }

    public static File getDiagnosticsDirectory() {
        File root = PackDiagnosticsScanner.resolveGameRootDirectory();
        File dir = new File(new File(root, "CrossTie"), "PackDiagnostics");
        if (!dir.exists()) {
            dir.mkdirs();
        }
        return dir;
    }

    public static void deliverPackCheckResult(ICommandSender sender, PackDiagnosticsScanner.ScanResult r,
            PackDiagnosticsScanner.ScanMode mode) {
        boolean ja = shouldUseJapanese();
        String tsFile = new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.ROOT).format(new Date());
        String tsDisp = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.ROOT).format(new Date());

        String md = buildPackCheckMarkdown(r, tsDisp, ja);
        File outFile = writeMarkdown("packcheck_" + tsFile + ".md", md);

        if (sender == null) {
            return;
        }

        sendPrefixed(sender,
                ja ? String.format(Locale.ROOT,
                        "パック診断完了 (%dms) | パック:%d / モデル:%d / PNG:%d / 推定VRAM:%.1f MB",
                        r.elapsedMs, r.totalPacks, r.totalModels, r.totalPngs, bytesToMb(r.totalEstimatedVramBytes))
                        : String.format(Locale.ROOT,
                                "Pack check done (%dms) | Packs:%d / Models:%d / PNGs:%d / Est.VRAM:%.1f MB",
                                r.elapsedMs, r.totalPacks, r.totalModels, r.totalPngs,
                                bytesToMb(r.totalEstimatedVramBytes)),
                EnumChatFormatting.GREEN);

        if (mode == PackDiagnosticsScanner.ScanMode.ALL || mode == PackDiagnosticsScanner.ScanMode.DUPLICATES) {
            int dupModels = r.duplicateModels.size();
            int dupTex = r.duplicateTextures.size();
            EnumChatFormatting c = (dupModels > 0 || dupTex > 0) ? EnumChatFormatting.RED : EnumChatFormatting.GRAY;
            sendPlain(sender,
                    ja ? String.format(Locale.ROOT, "  重複モデルID: %d件 / 重複看板・旗テクスチャ: %d件", dupModels, dupTex)
                            : String.format(Locale.ROOT, "  Duplicate Model IDs: %d / Duplicate Sign/Flag Textures: %d",
                                    dupModels, dupTex),
                    c);
            int shown = Math.min(CHAT_TOP_LIMIT, dupModels);
            for (int i = 0; i < shown; i++) {
                PackDiagnosticsScanner.DuplicateModelEntry e = r.duplicateModels.get(i);
                sendPlain(sender, "   - [" + e.modelType + "] " + e.modelName + " <- " + joinPacks(e.packs),
                        EnumChatFormatting.YELLOW);
            }
            if (mode == PackDiagnosticsScanner.ScanMode.DUPLICATES) {
                int texShown = Math.min(CHAT_TOP_LIMIT, dupTex);
                for (int i = 0; i < texShown; i++) {
                    PackDiagnosticsScanner.DuplicateTextureEntry e = r.duplicateTextures.get(i);
                    sendPlain(sender, "   - [Texture] " + e.texturePath + " <- " + joinPacks(e.packs),
                            EnumChatFormatting.YELLOW);
                }
            }
        }

        if (mode == PackDiagnosticsScanner.ScanMode.ALL) {
            EnumChatFormatting errCol = r.jsonErrors.isEmpty() ? EnumChatFormatting.GRAY : EnumChatFormatting.RED;
            EnumChatFormatting texCol = r.largeTextures.isEmpty() ? EnumChatFormatting.GRAY : EnumChatFormatting.YELLOW;
            sendPlain(sender,
                    ja ? String.format(Locale.ROOT, "  JSON構文エラー: %d件 / 巨大テクスチャ(>=2048px): %d件",
                            r.jsonErrors.size(), r.largeTextures.size())
                            : String.format(Locale.ROOT, "  JSON Syntax Errors: %d / Large Textures (>=2048px): %d",
                                    r.jsonErrors.size(), r.largeTextures.size()),
                    r.jsonErrors.isEmpty() ? texCol : errCol);
        }

        if (mode == PackDiagnosticsScanner.ScanMode.ALL || mode == PackDiagnosticsScanner.ScanMode.MEMORY) {
            int limit = Math.min(CHAT_TOP_LIMIT, r.packStats.size());
            if (limit > 0) {
                sendPlain(sender, ja ? "  [推定VRAM TOP " + limit + "]" : "  [Top " + limit + " Est. VRAM Packs]",
                        EnumChatFormatting.AQUA);
                for (int i = 0; i < limit; i++) {
                    PackDiagnosticsScanner.PackStats p = r.packStats.get(i);
                    sendPlain(sender, String.format(Locale.ROOT,
                            "   %2d. %s — VRAM: %.1f MB / Size: %.1f MB (Models:%d, PNG:%d)",
                            i + 1, p.packName, bytesToMb(p.estimatedVramBytes), bytesToMb(p.diskSizeBytes),
                            p.modelCount, p.pngCount), EnumChatFormatting.WHITE);
                }
            }
        }

        sendReportLink(sender, outFile, ja);
    }

    public static void deliverProfileResult(ICommandSender sender, RtmPerformanceProfiler.ProfileSnapshot snap) {
        boolean ja = shouldUseJapanese();
        String tsFile = new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.ROOT).format(new Date());
        String tsDisp = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.ROOT).format(new Date());

        String md = buildProfileMarkdown(snap, tsDisp, ja);
        File outFile = writeMarkdown("profile_" + tsFile + ".md", md);

        if (sender == null) {
            return;
        }

        sendPrefixed(sender,
                ja ? String.format(Locale.ROOT, "負荷プロファイル完了 (計測 %.2f秒) | JS:%d種 / 描画:%d種",
                        snap.getActualSeconds(), snap.scriptEntries.size(), snap.renderEntries.size())
                        : String.format(Locale.ROOT, "Performance profile done (%.2fs) | JS:%d / Render:%d",
                                snap.getActualSeconds(), snap.scriptEntries.size(), snap.renderEntries.size()),
                EnumChatFormatting.GREEN);

        int renderLimit = Math.min(CHAT_TOP_LIMIT, snap.renderEntries.size());
        if (renderLimit > 0) {
            sendPlain(sender, ja ? "  [重い描画モデル TOP " + renderLimit + "]" : "  [Top " + renderLimit + " Render Models]",
                    EnumChatFormatting.AQUA);
            for (int i = 0; i < renderLimit; i++) {
                RtmPerformanceProfiler.ProfileEntry e = snap.renderEntries.get(i);
                sendPlain(sender, String.format(Locale.ROOT,
                        "   %2d. %s — %.2f ms (calls:%d, avg:%.1f us, max:%.2f ms)",
                        i + 1, e.key, e.getTotalMs(), e.calls, e.getAvgUs(), e.getMaxMs()), EnumChatFormatting.WHITE);
            }
        }

        int scriptLimit = Math.min(CHAT_TOP_LIMIT, snap.scriptEntries.size());
        if (scriptLimit > 0) {
            sendPlain(sender, ja ? "  [重い JS スクリプト TOP " + scriptLimit + "]" : "  [Top " + scriptLimit + " JS Scripts]",
                    EnumChatFormatting.GOLD);
            for (int i = 0; i < scriptLimit; i++) {
                RtmPerformanceProfiler.ProfileEntry e = snap.scriptEntries.get(i);
                sendPlain(sender, String.format(Locale.ROOT,
                        "   %2d. %s — %.2f ms (calls:%d, avg:%.1f us, max:%.2f ms)",
                        i + 1, e.key, e.getTotalMs(), e.calls, e.getAvgUs(), e.getMaxMs()), EnumChatFormatting.WHITE);
            }
        }

        if (renderLimit == 0 && scriptLimit == 0) {
            sendPlain(sender, ja ? "  計測期間中に記録された RTM 描画・JS 実行はありませんでした。"
                    : "  No RTM render or JS calls were recorded during the sampling window.", EnumChatFormatting.GRAY);
        }

        sendReportLink(sender, outFile, ja);
    }

    private static String buildPackCheckMarkdown(PackDiagnosticsScanner.ScanResult r, String tsDisp, boolean ja) {
        StringBuilder sb = new StringBuilder(4096);
        if (ja) {
            sb.append("# CrossTie モデルパック静的診断レポート\n\n");
            sb.append("- 生成日時: ").append(tsDisp).append("\n");
            sb.append("- 走査対象: `").append(r.modsDirPath).append("`\n");
            sb.append("- 所要時間: ").append(r.elapsedMs).append(" ms\n");
            sb.append("- パック数: ").append(r.totalPacks).append(" / モデル JSON 数: ").append(r.totalModels)
                    .append(" / PNG 枚数: ").append(r.totalPngs).append("\n");
            sb.append(String.format(Locale.ROOT, "- 合計推定 VRAM: **%.1f MB**\n\n",
                    bytesToMb(r.totalEstimatedVramBytes)));

            sb.append("## 1. モデル名重複 (ERROR: ").append(r.duplicateModels.size()).append("件)\n\n");
            if (r.duplicateModels.isEmpty()) {
                sb.append("重複は検出されませんでした。\n\n");
            } else {
                sb.append("| 種別 | モデル名 | 衝突パック |\n| :--- | :--- | :--- |\n");
                for (PackDiagnosticsScanner.DuplicateModelEntry e : r.duplicateModels) {
                    sb.append("| `").append(e.modelType).append("` | `").append(e.modelName).append("` | ")
                            .append(joinPacks(e.packs)).append(" |\n");
                }
                sb.append("\n");
            }

            sb.append("## 2. 看板・旗テクスチャパス重複 (WARN: ").append(r.duplicateTextures.size()).append("件)\n\n");
            if (r.duplicateTextures.isEmpty()) {
                sb.append("重複は検出されませんでした。\n\n");
            } else {
                sb.append("| テクスチャパス | 衝突パック |\n| :--- | :--- |\n");
                for (PackDiagnosticsScanner.DuplicateTextureEntry e : r.duplicateTextures) {
                    sb.append("| `").append(e.texturePath).append("` | ").append(joinPacks(e.packs)).append(" |\n");
                }
                sb.append("\n");
            }

            sb.append("## 3. JSON 構文エラー (ERROR: ").append(r.jsonErrors.size()).append("件)\n\n");
            if (r.jsonErrors.isEmpty()) {
                sb.append("構文エラーは検出されませんでした。\n\n");
            } else {
                sb.append("| パック | ファイル | エラー内容 |\n| :--- | :--- | :--- |\n");
                for (PackDiagnosticsScanner.JsonErrorEntry e : r.jsonErrors) {
                    sb.append("| `").append(e.packName).append("` | `").append(e.entryPath).append("` | ")
                            .append(sanitizeMd(e.errorMessage)).append(" |\n");
                }
                sb.append("\n");
            }

            sb.append("## 4. 超高解像度テクスチャ (>= 2048px: ").append(r.largeTextures.size()).append("件)\n\n");
            if (r.largeTextures.isEmpty()) {
                sb.append("2048px 以上の巨大テクスチャは検出されませんでした。\n\n");
            } else {
                sb.append("| 重要度 | パック | テクスチャ | 解像度 | 推定 VRAM |\n| :--- | :--- | :--- | ---: | ---: |\n");
                for (PackDiagnosticsScanner.LargeTextureEntry e : r.largeTextures) {
                    sb.append("| ").append(e.severe ? "**SEVERE (>=4096)**" : "WARN (>=2048)")
                            .append(" | `").append(e.packName).append("` | `").append(e.entryPath)
                            .append("` | ").append(e.width).append("x").append(e.height)
                            .append(String.format(Locale.ROOT, " | %.2f MB |\n", bytesToMb(e.estimatedVramBytes)));
                }
                sb.append("\n");
            }

            sb.append("## 5. パック別推定 VRAM / サイズランキング\n\n");
            sb.append("| 順位 | パック名 | モデル数 | PNG 枚数 | 推定 VRAM (MB) | ファイルサイズ (MB) |\n");
            sb.append("| ---: | :--- | ---: | ---: | ---: | ---: |\n");
            for (int i = 0; i < r.packStats.size(); i++) {
                PackDiagnosticsScanner.PackStats p = r.packStats.get(i);
                sb.append(String.format(Locale.ROOT, "| %d | `%s` | %d | %d | %.2f | %.2f |\n",
                        i + 1, p.packName, p.modelCount, p.pngCount,
                        bytesToMb(p.estimatedVramBytes), bytesToMb(p.diskSizeBytes)));
            }
        } else {
            sb.append("# CrossTie Model Pack Static Diagnostics Report\n\n");
            sb.append("- Generated: ").append(tsDisp).append("\n");
            sb.append("- Scanned Directory: `").append(r.modsDirPath).append("`\n");
            sb.append("- Elapsed: ").append(r.elapsedMs).append(" ms\n");
            sb.append("- Packs: ").append(r.totalPacks).append(" / Model JSONs: ").append(r.totalModels)
                    .append(" / PNGs: ").append(r.totalPngs).append("\n");
            sb.append(String.format(Locale.ROOT, "- Total Estimated VRAM: **%.1f MB**\n\n",
                    bytesToMb(r.totalEstimatedVramBytes)));

            sb.append("## 1. Duplicate Model IDs (ERROR: ").append(r.duplicateModels.size()).append(")\n\n");
            if (r.duplicateModels.isEmpty()) {
                sb.append("No duplicate model IDs found.\n\n");
            } else {
                sb.append("| Type | Model Name | Conflicting Packs |\n| :--- | :--- | :--- |\n");
                for (PackDiagnosticsScanner.DuplicateModelEntry e : r.duplicateModels) {
                    sb.append("| `").append(e.modelType).append("` | `").append(e.modelName).append("` | ")
                            .append(joinPacks(e.packs)).append(" |\n");
                }
                sb.append("\n");
            }

            sb.append("## 2. Duplicate SignBoard/Flag Texture Paths (WARN: ").append(r.duplicateTextures.size())
                    .append(")\n\n");
            if (r.duplicateTextures.isEmpty()) {
                sb.append("No duplicate texture paths found.\n\n");
            } else {
                sb.append("| Texture Path | Conflicting Packs |\n| :--- | :--- |\n");
                for (PackDiagnosticsScanner.DuplicateTextureEntry e : r.duplicateTextures) {
                    sb.append("| `").append(e.texturePath).append("` | ").append(joinPacks(e.packs)).append(" |\n");
                }
                sb.append("\n");
            }

            sb.append("## 3. JSON Syntax Errors (ERROR: ").append(r.jsonErrors.size()).append(")\n\n");
            if (r.jsonErrors.isEmpty()) {
                sb.append("No JSON syntax errors found.\n\n");
            } else {
                sb.append("| Pack | Entry | Error |\n| :--- | :--- | :--- |\n");
                for (PackDiagnosticsScanner.JsonErrorEntry e : r.jsonErrors) {
                    sb.append("| `").append(e.packName).append("` | `").append(e.entryPath).append("` | ")
                            .append(sanitizeMd(e.errorMessage)).append(" |\n");
                }
                sb.append("\n");
            }

            sb.append("## 4. High-Resolution Textures (>= 2048px: ").append(r.largeTextures.size()).append(")\n\n");
            if (r.largeTextures.isEmpty()) {
                sb.append("No textures >= 2048px found.\n\n");
            } else {
                sb.append("| Severity | Pack | Texture | Resolution | Est. VRAM |\n| :--- | :--- | :--- | ---: | ---: |\n");
                for (PackDiagnosticsScanner.LargeTextureEntry e : r.largeTextures) {
                    sb.append("| ").append(e.severe ? "**SEVERE (>=4096)**" : "WARN (>=2048)")
                            .append(" | `").append(e.packName).append("` | `").append(e.entryPath)
                            .append("` | ").append(e.width).append("x").append(e.height)
                            .append(String.format(Locale.ROOT, " | %.2f MB |\n", bytesToMb(e.estimatedVramBytes)));
                }
                sb.append("\n");
            }

            sb.append("## 5. Pack Memory / Size Ranking\n\n");
            sb.append("| Rank | Pack | Models | PNGs | Est. VRAM (MB) | Disk Size (MB) |\n");
            sb.append("| ---: | :--- | ---: | ---: | ---: | ---: |\n");
            for (int i = 0; i < r.packStats.size(); i++) {
                PackDiagnosticsScanner.PackStats p = r.packStats.get(i);
                sb.append(String.format(Locale.ROOT, "| %d | `%s` | %d | %d | %.2f | %.2f |\n",
                        i + 1, p.packName, p.modelCount, p.pngCount,
                        bytesToMb(p.estimatedVramBytes), bytesToMb(p.diskSizeBytes)));
            }
        }
        return sb.toString();
    }

    private static String buildProfileMarkdown(RtmPerformanceProfiler.ProfileSnapshot snap, String tsDisp, boolean ja) {
        StringBuilder sb = new StringBuilder(4096);
        if (ja) {
            sb.append("# CrossTie RTM 負荷プロファイルレポート\n\n");
            sb.append("- 生成日時: ").append(tsDisp).append("\n");
            sb.append(String.format(Locale.ROOT, "- 計測時間: %.2f 秒（設定 %d 秒）\n",
                    snap.getActualSeconds(), snap.plannedSeconds));
            sb.append("- 記録された描画モデル数: ").append(snap.renderEntries.size())
                    .append(" / JS スクリプト数: ").append(snap.scriptEntries.size()).append("\n\n");

            sb.append("## 1. 描画負荷ランキング (Vehicle / Machine / Rail)\n\n");
            if (snap.renderEntries.isEmpty()) {
                sb.append("計測データなし（専用サーバー上、または描画対象なし）。\n\n");
            } else {
                sb.append("| 順位 | モデル | 合計 (ms) | 呼出回数 | 平均 (μs) | 最大スパイク (ms) |\n");
                sb.append("| ---: | :--- | ---: | ---: | ---: | ---: |\n");
                for (int i = 0; i < snap.renderEntries.size(); i++) {
                    RtmPerformanceProfiler.ProfileEntry e = snap.renderEntries.get(i);
                    sb.append(String.format(Locale.ROOT, "| %d | `%s` | %.3f | %d | %.2f | %.3f |\n",
                            i + 1, e.key, e.getTotalMs(), e.calls, e.getAvgUs(), e.getMaxMs()));
                }
                sb.append("\n");
            }

            sb.append("## 2. JavaScript 実行負荷ランキング\n\n");
            if (snap.scriptEntries.isEmpty()) {
                sb.append("計測データなし。\n\n");
            } else {
                sb.append("| 順位 | スクリプト / 関数 | 合計 (ms) | 呼出回数 | 平均 (μs) | 最大スパイク (ms) |\n");
                sb.append("| ---: | :--- | ---: | ---: | ---: | ---: |\n");
                for (int i = 0; i < snap.scriptEntries.size(); i++) {
                    RtmPerformanceProfiler.ProfileEntry e = snap.scriptEntries.get(i);
                    sb.append(String.format(Locale.ROOT, "| %d | `%s` | %.3f | %d | %.2f | %.3f |\n",
                            i + 1, e.key, e.getTotalMs(), e.calls, e.getAvgUs(), e.getMaxMs()));
                }
                sb.append("\n");
            }
        } else {
            sb.append("# CrossTie RTM Performance Profile Report\n\n");
            sb.append("- Generated: ").append(tsDisp).append("\n");
            sb.append(String.format(Locale.ROOT, "- Sampling Window: %.2fs (configured %ds)\n",
                    snap.getActualSeconds(), snap.plannedSeconds));
            sb.append("- Recorded Render Models: ").append(snap.renderEntries.size())
                    .append(" / JS Scripts: ").append(snap.scriptEntries.size()).append("\n\n");

            sb.append("## 1. Render Time Ranking (Vehicle / Machine / Rail)\n\n");
            if (snap.renderEntries.isEmpty()) {
                sb.append("No render samples recorded (dedicated server or no rendered targets).\n\n");
            } else {
                sb.append("| Rank | Model | Total (ms) | Calls | Avg (us) | Max Spike (ms) |\n");
                sb.append("| ---: | :--- | ---: | ---: | ---: | ---: |\n");
                for (int i = 0; i < snap.renderEntries.size(); i++) {
                    RtmPerformanceProfiler.ProfileEntry e = snap.renderEntries.get(i);
                    sb.append(String.format(Locale.ROOT, "| %d | `%s` | %.3f | %d | %.2f | %.3f |\n",
                            i + 1, e.key, e.getTotalMs(), e.calls, e.getAvgUs(), e.getMaxMs()));
                }
                sb.append("\n");
            }

            sb.append("## 2. JavaScript Execution Ranking\n\n");
            if (snap.scriptEntries.isEmpty()) {
                sb.append("No JS samples recorded.\n\n");
            } else {
                sb.append("| Rank | Script / Function | Total (ms) | Calls | Avg (us) | Max Spike (ms) |\n");
                sb.append("| ---: | :--- | ---: | ---: | ---: | ---: |\n");
                for (int i = 0; i < snap.scriptEntries.size(); i++) {
                    RtmPerformanceProfiler.ProfileEntry e = snap.scriptEntries.get(i);
                    sb.append(String.format(Locale.ROOT, "| %d | `%s` | %.3f | %d | %.2f | %.3f |\n",
                            i + 1, e.key, e.getTotalMs(), e.calls, e.getAvgUs(), e.getMaxMs()));
                }
                sb.append("\n");
            }
        }
        return sb.toString();
    }

    private static File writeMarkdown(String fileName, String content) {
        try {
            File out = new File(getDiagnosticsDirectory(), fileName);
            OutputStreamWriter writer = new OutputStreamWriter(new FileOutputStream(out), StandardCharsets.UTF_8);
            try {
                writer.write(content);
            } finally {
                writer.close();
            }
            return out;
        } catch (Throwable t) {
            CrossTie.LOGGER.warn("[CrossTie] Failed to write diagnostics report: {}", fileName, t);
            return null;
        }
    }

    private static void sendReportLink(ICommandSender sender, File outFile, boolean ja) {
        if (sender == null || outFile == null) {
            return;
        }
        ChatComponentText root = new ChatComponentText("[CrossTie] ");
        root.setChatStyle(new ChatStyle().setColor(EnumChatFormatting.DARK_AQUA));

        if (sender instanceof EntityPlayer && FMLCommonHandler.instance().getSide() == Side.CLIENT) {
            String token = ScriptCrashReportWriter.registerReportToken(outFile);
            String label = ja ? "詳細レポートを保存しました: " + outFile.getName() + " "
                    : "Saved report: " + outFile.getName() + " ";
            ChatComponentText body = new ChatComponentText(label);
            body.setChatStyle(new ChatStyle().setColor(EnumChatFormatting.GRAY));
            root.appendSibling(body);

            String btnText = ja ? "[レポートを開く]" : "[Open Report]";
            String hover = ja ? "VSCode (最優先) または既定のエディタで開きます"
                    : "Open in VSCode (preferred) or default text editor";
            ChatComponentText btn = new ChatComponentText(btnText);
            btn.setChatStyle(new ChatStyle()
                    .setColor(EnumChatFormatting.AQUA)
                    .setUnderlined(true)
                    .setChatClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND, "/crosstieopenreport " + token))
                    .setChatHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT, new ChatComponentText(hover))));
            root.appendSibling(btn);
        } else {
            String label = ja ? "詳細レポートを保存しました: " + outFile.getAbsolutePath()
                    : "Saved report: " + outFile.getAbsolutePath();
            ChatComponentText body = new ChatComponentText(label);
            body.setChatStyle(new ChatStyle().setColor(EnumChatFormatting.GRAY));
            root.appendSibling(body);
        }
        sender.addChatMessage(root);
    }

    private static boolean shouldUseJapanese() {
        try {
            if (FMLCommonHandler.instance().getSide() == Side.CLIENT) {
                return isClientJapanese();
            }
        } catch (Throwable ignored) {
        }
        return Locale.JAPANESE.getLanguage().equalsIgnoreCase(Locale.getDefault().getLanguage());
    }

    @SideOnly(Side.CLIENT)
    private static boolean isClientJapanese() {
        try {
            Minecraft mc = Minecraft.getMinecraft();
            if (mc != null && mc.gameSettings != null && mc.gameSettings.language != null) {
                return mc.gameSettings.language.toLowerCase(Locale.ROOT).startsWith("ja");
            }
        } catch (Throwable ignored) {
        }
        return Locale.JAPANESE.getLanguage().equalsIgnoreCase(Locale.getDefault().getLanguage());
    }

    private static double bytesToMb(long bytes) {
        return bytes / (1024.0D * 1024.0D);
    }

    private static String joinPacks(List<String> packs) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < packs.size(); i++) {
            if (i > 0) {
                sb.append(", ");
            }
            sb.append(packs.get(i));
        }
        return sb.toString();
    }

    private static String sanitizeMd(String s) {
        if (s == null) {
            return "";
        }
        return s.replace('\r', ' ').replace('\n', ' ').replace("|", "\\|");
    }

    private static void sendPrefixed(ICommandSender sender, String text, EnumChatFormatting color) {
        ChatComponentText root = new ChatComponentText("[CrossTie] ");
        root.setChatStyle(new ChatStyle().setColor(EnumChatFormatting.DARK_AQUA));
        ChatComponentText body = new ChatComponentText(text);
        body.setChatStyle(new ChatStyle().setColor(color));
        root.appendSibling(body);
        sender.addChatMessage(root);
    }

    private static void sendPlain(ICommandSender sender, String text, EnumChatFormatting color) {
        ChatComponentText body = new ChatComponentText(text);
        body.setChatStyle(new ChatStyle().setColor(color));
        sender.addChatMessage(body);
    }
}
