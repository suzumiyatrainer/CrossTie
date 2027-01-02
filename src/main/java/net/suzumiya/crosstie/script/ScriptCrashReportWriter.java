package net.suzumiya.crosstie.script;

import cpw.mods.fml.common.FMLCommonHandler;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import net.minecraft.client.Minecraft;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.event.ClickEvent;
import net.minecraft.event.HoverEvent;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.ChatComponentText;
import net.minecraft.util.ChatStyle;
import net.minecraft.util.EnumChatFormatting;
import net.suzumiya.crosstie.CrossTie;
import net.suzumiya.crosstie.CrossTieConfig;
import net.suzumiya.crosstie.network.CrossTiePacketHandler;
import net.suzumiya.crosstie.network.MessageScriptCrashReport;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * JS エラーの重複排除・レポートファイル生成（UTF-8）・サーバー→クライアント共有・
 * ワンクリックオープン用トークン管理を担う中核クラス。
 */
public final class ScriptCrashReportWriter {

    private static final int MAX_REPORTS_PER_SESSION = 50;
    private static final int MAX_TOKENS = 128;

    private static final Set<String> REPORTED_FINGERPRINTS = Collections
            .newSetFromMap(new ConcurrentHashMap<String, Boolean>());
    private static final AtomicInteger SESSION_REPORT_COUNT = new AtomicInteger(0);
    private static final Map<String, File> REPORT_TOKENS = new ConcurrentHashMap<String, File>();
    private static final AtomicInteger TOKEN_SEQ = new AtomicInteger(1);
    private static final Map<Throwable, Boolean> REPORTED_THROWABLES = Collections
            .synchronizedMap(new WeakHashMap<Throwable, Boolean>());

    private static final ExecutorService IO_EXECUTOR = Executors.newSingleThreadExecutor(new ThreadFactory() {
        @Override
        public Thread newThread(Runnable r) {
            Thread t = new Thread(r, "CrossTie-ScriptCrashReport");
            t.setDaemon(true);
            return t;
        }
    });

    private ScriptCrashReportWriter() {
    }

    /**
     * JS エラーをレポート化する。
     *
     * @param meta        発生元メタ情報（null 可）
     * @param funcName    実行中関数名（eval 時は null/空）
     * @param throwable   捕捉した例外
     * @param synchronous true の場合は同期書き出し（致命クラッシュ直前用）、false は非同期
     */
    public static void report(ScriptOriginMeta meta, String funcName, Throwable throwable, boolean synchronous) {
        if (!CrossTieConfig.enableScriptCrashReport || throwable == null) {
            return;
        }
        markReportedThrowable(throwable);
        try {
            if (meta == null) {
                meta = ScriptOriginContext.peek();
            }
            String timestamp = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.ROOT).format(new Date());
            final ScriptCrashDiagnosisCatalog.ReportPayload payload = ScriptCrashDiagnosisCatalog.buildPayload(meta,
                    funcName, throwable, timestamp);

            String fingerprint = payload.sourceMod + "|" + payload.scriptPath + "|" + payload.functionName + "|"
                    + payload.evalLine + "|" + payload.diagnosisId + "|" + payload.detailToken;
            if (!REPORTED_FINGERPRINTS.add(fingerprint)) {
                return;
            }
            if (SESSION_REPORT_COUNT.incrementAndGet() > MAX_REPORTS_PER_SESSION) {
                return;
            }

            final boolean isServerSideContext = isRunningOnServerThread();
            final ScriptOriginMeta finalMeta = meta;

            Runnable writeTask = new Runnable() {
                @Override
                public void run() {
                    try {
                        boolean ja = resolveShouldUseJapanese(isServerSideContext);
                        String text = ScriptCrashDiagnosisCatalog.formatReportText(payload, ja);
                        File outFile = writeReportFile(payload.suggestedFileName, text);

                        if (isServerSideContext) {
                            shareToClientsFromServer(payload, finalMeta, outFile);
                        } else if (FMLCommonHandler.instance().getSide() == Side.CLIENT) {
                            notifyClientChat(outFile, ja);
                        }
                    } catch (Throwable t) {
                        CrossTie.LOGGER.warn("Failed to write script crash report", t);
                    }
                }
            };

            if (synchronous) {
                writeTask.run();
            } else {
                IO_EXECUTOR.submit(writeTask);
            }
        } catch (Throwable ignored) {
            // レポート生成失敗でゲーム本体の動作を阻害しない
        }
    }

    /**
     * サーバーから共有された JS エラーをクライアント側で保存・通知する。
     */
    @SideOnly(Side.CLIENT)
    public static void handleSharedReportOnClient(final ScriptCrashDiagnosisCatalog.ReportPayload payload,
            final String serverFileName) {
        if (!CrossTieConfig.enableScriptCrashReport || payload == null) {
            return;
        }
        IO_EXECUTOR.submit(new Runnable() {
            @Override
            public void run() {
                try {
                    boolean ja = isClientJapanese();
                    Minecraft mc = Minecraft.getMinecraft();
                    File outFile = null;

                    // 統合サーバー（シングルプレイ）で同一ディレクトリに既に保存済みなら二重保存しない
                    if (mc != null && mc.isSingleplayer() && serverFileName != null && !serverFileName.isEmpty()) {
                        File existing = new File(getReportDirectory(), serverFileName);
                        if (existing.isFile()) {
                            outFile = existing;
                        }
                    }
                    if (outFile == null) {
                        String text = ScriptCrashDiagnosisCatalog.formatReportText(payload, ja);
                        outFile = writeReportFile(payload.suggestedFileName, text);
                    }
                    notifyClientChat(outFile, ja);
                } catch (Throwable t) {
                    CrossTie.LOGGER.warn("Failed to save shared script crash report on client", t);
                }
            }
        });
    }

    public static File resolveReportByToken(String token) {
        if (token == null || token.isEmpty()) {
            return null;
        }
        File file = REPORT_TOKENS.get(token);
        if (file == null || !file.isFile()) {
            return null;
        }
        try {
            File scriptDirCanonical = getReportDirectory().getCanonicalFile();
            File crossTieRootCanonical = scriptDirCanonical.getParentFile();
            File modelPackDirCanonical = crossTieRootCanonical != null
                    ? new File(crossTieRootCanonical, "ModelPackCrashReport").getCanonicalFile()
                    : null;
            File diagnosticsDirCanonical = crossTieRootCanonical != null
                    ? new File(crossTieRootCanonical, "PackDiagnostics").getCanonicalFile()
                    : null;
            File fileCanonical = file.getCanonicalFile();
            boolean inScriptDir = fileCanonical.getPath().startsWith(scriptDirCanonical.getPath());
            boolean inModelPackDir = modelPackDirCanonical != null
                    && fileCanonical.getPath().startsWith(modelPackDirCanonical.getPath());
            boolean inDiagnosticsDir = diagnosticsDirCanonical != null
                    && fileCanonical.getPath().startsWith(diagnosticsDirCanonical.getPath());
            if (!inScriptDir && !inModelPackDir && !inDiagnosticsDir) {
                return null;
            }
            return fileCanonical;
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * D-5 等の他レポート機能から共通ワンクリックコマンド用トークンを登録する。
     */
    public static String registerReportToken(File file) {
        return registerToken(file);
    }

    private static void markReportedThrowable(Throwable throwable) {
        Throwable cur = throwable;
        int depth = 0;
        while (cur != null && depth < 12) {
            REPORTED_THROWABLES.put(cur, Boolean.TRUE);
            cur = cur.getCause();
            depth++;
        }
    }

    /**
     * 例外またはその原因チェーンが既に D-1 でレポート出力済みかを判定する（D-5 二重出力防止用）。
     */
    public static boolean isAlreadyReported(Throwable throwable) {
        Throwable cur = throwable;
        int depth = 0;
        while (cur != null && depth < 16) {
            if (Boolean.TRUE.equals(REPORTED_THROWABLES.get(cur))) {
                return true;
            }
            cur = cur.getCause();
            depth++;
        }
        return false;
    }

    private static String registerToken(File file) {
        if (REPORT_TOKENS.size() >= MAX_TOKENS) {
            REPORT_TOKENS.clear();
        }
        String token = "r" + TOKEN_SEQ.getAndIncrement();
        REPORT_TOKENS.put(token, file);
        return token;
    }

    private static File writeReportFile(String fileName, String content) throws Exception {
        File dir = getReportDirectory();
        if (!dir.exists()) {
            dir.mkdirs();
        }
        String safeName = (fileName != null && !fileName.isEmpty()) ? fileName : "script_crash.txt";
        File outFile = new File(dir, safeName);
        int suffix = 1;
        while (outFile.exists() && suffix < 100) {
            String base = safeName.endsWith(".txt") ? safeName.substring(0, safeName.length() - 4) : safeName;
            outFile = new File(dir, base + "_" + suffix + ".txt");
            suffix++;
        }
        try (OutputStreamWriter writer = new OutputStreamWriter(new FileOutputStream(outFile),
                StandardCharsets.UTF_8)) {
            writer.write(content);
        }
        CrossTie.LOGGER.info("Saved JS crash report: {}", outFile.getAbsolutePath());
        return outFile;
    }

    public static File getReportDirectory() {
        File root = null;
        if (FMLCommonHandler.instance().getSide() == Side.CLIENT) {
            root = getClientRootDir();
        }
        if (root == null) {
            MinecraftServer server = MinecraftServer.getServer();
            if (server != null) {
                root = server.getFile(".");
            }
        }
        if (root == null) {
            root = new File(".");
        }
        return new File(new File(root, "CrossTie"), "ScriptCrashReport");
    }

    @SideOnly(Side.CLIENT)
    private static File getClientRootDir() {
        Minecraft mc = Minecraft.getMinecraft();
        return mc != null ? mc.mcDataDir : null;
    }

    private static boolean isRunningOnServerThread() {
        MinecraftServer server = MinecraftServer.getServer();
        if (server == null) {
            return false;
        }
        if (FMLCommonHandler.instance().getSide() == Side.SERVER) {
            return true;
        }
        String threadName = Thread.currentThread().getName();
        return threadName != null && threadName.contains("Server thread");
    }

    private static boolean resolveShouldUseJapanese(boolean isServerContext) {
        if (!isServerContext && FMLCommonHandler.instance().getSide() == Side.CLIENT) {
            return isClientJapanese();
        }
        // 統合サーバー（シングルプレイ）でクライアント言語が取れる場合はそれを優先
        if (FMLCommonHandler.instance().getSide() == Side.CLIENT) {
            return isClientJapanese();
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

    @SuppressWarnings("unchecked")
    private static void shareToClientsFromServer(ScriptCrashDiagnosisCatalog.ReportPayload payload,
            ScriptOriginMeta meta, File serverFile) {
        MinecraftServer server = MinecraftServer.getServer();
        if (server == null || server.getConfigurationManager() == null) {
            return;
        }
        String scope = CrossTieConfig.scriptCrashReportShareScope != null
                ? CrossTieConfig.scriptCrashReportShareScope.trim().toLowerCase(Locale.ROOT)
                : "author_and_op";
        if ("none".equals(scope) || "off".equals(scope)) {
            return;
        }

        UUID authorUuid = meta != null ? meta.authorUuid : null;
        String serverFileName = serverFile != null ? serverFile.getName() : "";
        MessageScriptCrashReport pkt = new MessageScriptCrashReport(payload, serverFileName);

        List<EntityPlayerMP> players = server.getConfigurationManager().playerEntityList;
        for (int i = 0; i < players.size(); i++) {
            EntityPlayerMP player = players.get(i);
            if (player == null) {
                continue;
            }
            boolean isAuthor = authorUuid != null && authorUuid.equals(player.getUniqueID());
            boolean isOp = player.canCommandSenderUseCommand(2, "crosstie");
            boolean shouldSend;
            if ("all".equals(scope)) {
                shouldSend = true;
            } else if ("op_only".equals(scope)) {
                shouldSend = isOp;
            } else {
                // author_and_op (default)
                shouldSend = isAuthor || isOp;
            }
            if (shouldSend) {
                try {
                    CrossTiePacketHandler.INSTANCE.sendTo(pkt, player);
                } catch (Throwable ignored) {
                }
            }
        }
    }

    @SideOnly(Side.CLIENT)
    private static void notifyClientChat(File outFile, boolean ja) {
        if (!CrossTieConfig.scriptCrashReportChatNotify || outFile == null) {
            return;
        }
        Minecraft mc = Minecraft.getMinecraft();
        if (mc == null || mc.thePlayer == null || mc.ingameGUI == null || mc.ingameGUI.getChatGUI() == null) {
            return;
        }

        String token = registerToken(outFile);
        ChatComponentText root = new ChatComponentText("[CrossTie] ");
        root.setChatStyle(new ChatStyle().setColor(EnumChatFormatting.DARK_AQUA));

        String msgText = ja
                ? "JSエラーレポートを保存しました: " + outFile.getName() + " "
                : "Saved JS crash report: " + outFile.getName() + " ";
        ChatComponentText body = new ChatComponentText(msgText);
        body.setChatStyle(new ChatStyle().setColor(EnumChatFormatting.YELLOW));
        root.appendSibling(body);

        String btnLabel = ja ? "[クリックで開く]" : "[Click to open]";
        String hoverLabel = ja
                ? "VSCode (最優先) または既定のテキストエディタで開きます"
                : "Open in VSCode (preferred) or default text editor";
        ChatComponentText openBtn = new ChatComponentText(btnLabel);
        openBtn.setChatStyle(new ChatStyle()
                .setColor(EnumChatFormatting.AQUA)
                .setUnderlined(true)
                .setChatClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND, "/crosstieopenreport " + token))
                .setChatHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT, new ChatComponentText(hoverLabel))));
        root.appendSibling(openBtn);

        mc.ingameGUI.getChatGUI().printChatMessage(root);
    }
}
