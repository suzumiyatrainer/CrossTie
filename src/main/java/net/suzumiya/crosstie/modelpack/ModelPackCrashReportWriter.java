package net.suzumiya.crosstie.modelpack;

import cpw.mods.fml.common.FMLCommonHandler;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import jp.ngt.rtm.modelpack.ModelPackManager;
import jp.ngt.rtm.modelpack.cfg.ModelConfig;
import jp.ngt.rtm.modelpack.modelset.ModelSetBase;
import jp.ngt.rtm.modelpack.texture.TextureManager;
import jp.ngt.rtm.modelpack.texture.TextureProperty;
import net.minecraft.client.Minecraft;
import net.minecraft.event.ClickEvent;
import net.minecraft.event.HoverEvent;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.ChatComponentText;
import net.minecraft.util.ChatStyle;
import net.minecraft.util.EnumChatFormatting;
import net.minecraft.util.ResourceLocation;
import net.suzumiya.crosstie.CrossTie;
import net.suzumiya.crosstie.CrossTieConfig;
import net.suzumiya.crosstie.client.util.ReportEditorLauncher;
import net.suzumiya.crosstie.script.ScriptCrashReportWriter;

import javax.script.ScriptException;
import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStreamWriter;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * D-5: RTM モデルパックの非 JS エラー（JSON 構文エラー・3D モデル欠落/書式異常・
 * ModelSet/TextureSet 構築失敗・Missing Texture）を
 * {@code (起動構成ルート)/CrossTie/ModelPackCrashReport/} へ UTF-8 出力するライター。
 */
public final class ModelPackCrashReportWriter {

    private static final int MAX_CRASH_REPORTS_PER_SESSION = 50;
    private static final int MAX_MISSING_TEXTURES_PER_SESSION = 200;
    private static final int MAX_MISSING_TEX_CHAT_NOTIFIES = 3;
    private static final long MISSING_TEX_CHAT_COOLDOWN_MS = 60000L;

    private static final String[] RTM_TEXTURE_PREFIXES = {
            "textures/train/", "textures/vehicle/", "textures/rail/", "textures/signal/",
            "textures/machine/", "textures/signboard/", "textures/flag/", "textures/rrs/",
            "textures/container/", "textures/wire/", "textures/ornament/", "textures/connector/",
            "textures/npc/", "textures/firearm/"
    };

    private static final Set<String> REPORTED_FINGERPRINTS = Collections
            .newSetFromMap(new ConcurrentHashMap<String, Boolean>());
    private static final AtomicInteger SESSION_CRASH_COUNT = new AtomicInteger(0);
    private static final AtomicBoolean AUTO_OPENED_ON_CRASH = new AtomicBoolean(false);

    // Missing Texture セッションサマリー管理
    private static final Map<String, MissingTextureEntry> MISSING_TEXTURES = new LinkedHashMap<String, MissingTextureEntry>();
    private static volatile File missingTextureSessionFile = null;
    private static volatile long lastMissingTexChatMs = 0L;
    private static final AtomicInteger MISSING_TEX_CHAT_COUNT = new AtomicInteger(0);

    private static final ExecutorService IO_EXECUTOR = Executors.newSingleThreadExecutor(new ThreadFactory() {
        @Override
        public Thread newThread(Runnable r) {
            Thread t = new Thread(r, "CrossTie-ModelPackReport");
            t.setDaemon(true);
            return t;
        }
    });

    private static final class MissingTextureEntry {
        final String resourceKey;
        final String expectedPackPath;
        final String timestamp;
        final List<String> referencedModels;
        final boolean isAutoLightTexture;

        MissingTextureEntry(String resourceKey, String expectedPackPath, String timestamp,
                List<String> referencedModels, boolean isAutoLightTexture) {
            this.resourceKey = resourceKey;
            this.expectedPackPath = expectedPackPath;
            this.timestamp = timestamp;
            this.referencedModels = referencedModels;
            this.isAutoLightTexture = isAutoLightTexture;
        }
    }

    private ModelPackCrashReportWriter() {
    }

    /**
     * 起動時・リロード時のモデルパッククラッシュを同期でレポート出力する。
     * クライアントかつ {@link CrossTieConfig#modelPackReportAutoOpenOnCrash} 有効時は
     * 1 セッション最大 1 回のみ VSCode（最優先）または既定エディタで自動オープンする。
     */
    public static void reportModelPackCrash(Throwable throwable, String stageHint) {
        if (!CrossTieConfig.enableModelPackCrashReport || throwable == null) {
            return;
        }
        try {
            // D-1（JS クラッシュレポート）で既に処理済み、または ScriptException 起因なら二重出力を防止
            if (ScriptCrashReportWriter.isAlreadyReported(throwable) || isPureScriptException(throwable)) {
                return;
            }

            ModelPackLoadContext.Entry jsonCtx = ModelPackLoadContext.peekRecent();
            ModelPackDiagnosisCatalog.ReportPayload payload = ModelPackDiagnosisCatalog.buildPayload(
                    throwable, jsonCtx, stageHint);

            String fp = payload.diagnosisId + "|" + payload.jsonPath + "|" + payload.modelName + "|"
                    + payload.assetPath + "|" + payload.errorLine;
            if (!REPORTED_FINGERPRINTS.add(fp)) {
                return;
            }
            if (SESSION_CRASH_COUNT.incrementAndGet() > MAX_CRASH_REPORTS_PER_SESSION) {
                return;
            }

            boolean ja = resolveShouldUseJapanese();
            String reportText = ModelPackDiagnosisCatalog.formatReportText(payload, ja);
            File outFile = writeReportFile(payload.suggestedFileName, reportText);
            if (outFile == null) {
                return;
            }

            CrossTie.LOGGER.error("[CrossTie] Saved ModelPack diagnostic report: {}", outFile.getAbsolutePath());

            if (FMLCommonHandler.instance().getSide() == Side.CLIENT
                    && CrossTieConfig.modelPackReportAutoOpenOnCrash
                    && AUTO_OPENED_ON_CRASH.compareAndSet(false, true)) {
                openReportOnClient(outFile);
            }
        } catch (Throwable ignored) {
            // レポート生成自身の例外で本来のクラッシュ処理を妨げない
        }
    }

    /**
     * 実行時の Missing Texture（.png 欠落）を検出し、RTM 関連リソースのみを
     * セッションサマリーレポートへ非同期記録＋控えめにチャット通知する。
     */
    @SideOnly(Side.CLIENT)
    public static void reportMissingTexture(final ResourceLocation location) {
        if (!CrossTieConfig.enableMissingTextureReport || location == null) {
            return;
        }
        try {
            final String domain = location.getResourceDomain() != null ? location.getResourceDomain() : "minecraft";
            final String path = location.getResourcePath() != null ? location.getResourcePath() : "";
            if (!isRtmRelatedTexture(domain, path)) {
                return;
            }
            final String key = domain + ":" + path;
            synchronized (MISSING_TEXTURES) {
                if (MISSING_TEXTURES.containsKey(key) || MISSING_TEXTURES.size() >= MAX_MISSING_TEXTURES_PER_SESSION) {
                    return;
                }
                // 仮登録して同一リソースの連続発火を即ブロック
                MISSING_TEXTURES.put(key, null);
            }

            final String ts = new SimpleDateFormat("HH:mm:ss", Locale.ROOT).format(new Date());
            IO_EXECUTOR.submit(new Runnable() {
                @Override
                public void run() {
                    try {
                        List<String> refs = findReferencingModels(path);
                        boolean isAutoLight = path.endsWith("_light0.png") || path.endsWith("_light1.png")
                                || path.endsWith("_light2.png");
                        String expected = "assets/" + domain + "/" + path;
                        MissingTextureEntry entry = new MissingTextureEntry(key, expected, ts, refs, isAutoLight);

                        List<MissingTextureEntry> snapshot;
                        synchronized (MISSING_TEXTURES) {
                            MISSING_TEXTURES.put(key, entry);
                            snapshot = new ArrayList<MissingTextureEntry>();
                            for (MissingTextureEntry e : MISSING_TEXTURES.values()) {
                                if (e != null) {
                                    snapshot.add(e);
                                }
                            }
                        }

                        boolean ja = resolveShouldUseJapanese();
                        File outFile = writeMissingTextureSummary(snapshot, ja);
                        if (outFile != null) {
                            maybeNotifyMissingTextureChat(outFile, snapshot.size(), ja);
                        }
                    } catch (Throwable t) {
                        CrossTie.LOGGER.warn("Failed to record missing texture report", t);
                    }
                }
            });
        } catch (Throwable ignored) {
        }
    }

    private static boolean isPureScriptException(Throwable throwable) {
        Throwable cur = throwable;
        int depth = 0;
        while (cur != null && depth < 16) {
            if (cur instanceof ScriptException) {
                return true;
            }
            String msg = cur.getMessage();
            if (cur.getClass().getName().endsWith("ModelPackException")
                    && msg != null && msg.startsWith("Failed to load script")) {
                return true;
            }
            cur = cur.getCause();
            depth++;
        }
        return false;
    }

    private static boolean isRtmRelatedTexture(String domain, String path) {
        if (path == null || path.isEmpty()) {
            return false;
        }
        String lowerDomain = domain.toLowerCase(Locale.ROOT);
        if ("rtm".equals(lowerDomain) || "ngtlib".equals(lowerDomain) || "kaizpatch".equals(lowerDomain)) {
            return true;
        }
        String lowerPath = path.toLowerCase(Locale.ROOT);
        for (int i = 0; i < RTM_TEXTURE_PREFIXES.length; i++) {
            if (lowerPath.startsWith(RTM_TEXTURE_PREFIXES[i])) {
                return true;
            }
        }
        // ModelPackManager.resourceMap に登録済みのリソースかチェック
        return isRegisteredInModelPackManager(domain, path);
    }

    @SuppressWarnings("unchecked")
    private static boolean isRegisteredInModelPackManager(String domain, String path) {
        try {
            Field f = ModelPackManager.class.getDeclaredField("resourceMap");
            f.setAccessible(true);
            Map<String, Map<String, ResourceLocation>> resourceMap = (Map<String, Map<String, ResourceLocation>>) f
                    .get(ModelPackManager.INSTANCE);
            if (resourceMap != null) {
                Map<String, ResourceLocation> domainMap = resourceMap.get(domain);
                if (domainMap != null && domainMap.containsKey(path)) {
                    return true;
                }
            }
        } catch (Throwable ignored) {
        }
        return false;
    }

    /**
     * 欠落テクスチャのパスから参照元モデル名・看板/旗名を最大 5 件まで逆引きする（非同期スレッド実行）。
     */
    @SuppressWarnings("unchecked")
    private static List<String> findReferencingModels(String texPath) {
        List<String> result = new ArrayList<String>();
        if (texPath == null || texPath.isEmpty()) {
            return result;
        }
        String baseLightPath = texPath.replaceFirst("_light[0-9]+\\.png$", ".png");
        try {
            // 1. ModelPackManager の全 ModelSet から検索
            Field f = ModelPackManager.class.getDeclaredField("allModelSetMap");
            f.setAccessible(true);
            Map<String, Map<String, ModelSetBase>> allMap = (Map<String, Map<String, ModelSetBase>>) f
                    .get(ModelPackManager.INSTANCE);
            if (allMap != null) {
                for (Map<String, ModelSetBase> typeMap : allMap.values()) {
                    if (typeMap == null) {
                        continue;
                    }
                    for (ModelSetBase set : typeMap.values()) {
                        if (set == null || set.getConfig() == null) {
                            continue;
                        }
                        ModelConfig cfg = set.getConfig();
                        if (modelConfigReferencesTexture(cfg, texPath, baseLightPath)) {
                            result.add(cfg.getName());
                            if (result.size() >= 6) {
                                return result;
                            }
                        }
                    }
                }
            }

            // 2. TextureManager の看板・旗・RRS から検索
            Field tf = TextureManager.class.getDeclaredField("allTextureMap");
            tf.setAccessible(true);
            Map<TextureManager.TexturePropertyType, Map<String, TextureProperty>> texMap = (Map<TextureManager.TexturePropertyType, Map<String, TextureProperty>>) tf
                    .get(TextureManager.INSTANCE);
            if (texMap != null) {
                for (Map.Entry<TextureManager.TexturePropertyType, Map<String, TextureProperty>> entry : texMap
                        .entrySet()) {
                    if (entry.getValue() == null) {
                        continue;
                    }
                    for (TextureProperty prop : entry.getValue().values()) {
                        if (prop != null && prop.texture != null
                                && (texPath.endsWith(prop.texture) || prop.texture.equals(texPath))) {
                            result.add(entry.getKey().name() + ":" + prop.texture);
                            if (result.size() >= 6) {
                                return result;
                            }
                        }
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        return result;
    }

    private static boolean modelConfigReferencesTexture(ModelConfig cfg, String texPath, String baseLightPath) {
        try {
            // 代表的な文字列・ModelSource フィールドを簡易走査
            Class<?> c = cfg.getClass();
            while (c != null && c != Object.class) {
                Field[] fields = c.getDeclaredFields();
                for (int i = 0; i < fields.length; i++) {
                    Field f = fields[i];
                    if (java.lang.reflect.Modifier.isStatic(f.getModifiers())) {
                        continue;
                    }
                    Class<?> ft = f.getType();
                    if (ft == String.class) {
                        f.setAccessible(true);
                        Object v = f.get(cfg);
                        if (v instanceof String && matchesPath((String) v, texPath, baseLightPath)) {
                            return true;
                        }
                    } else if (ft == ModelConfig.ModelSource.class) {
                        f.setAccessible(true);
                        ModelConfig.ModelSource ms = (ModelConfig.ModelSource) f.get(cfg);
                        if (modelSourceMatches(ms, texPath, baseLightPath)) {
                            return true;
                        }
                    } else if (ft == ModelConfig.ModelSource[].class) {
                        f.setAccessible(true);
                        ModelConfig.ModelSource[] arr = (ModelConfig.ModelSource[]) f.get(cfg);
                        if (arr != null) {
                            for (int j = 0; j < arr.length; j++) {
                                if (modelSourceMatches(arr[j], texPath, baseLightPath)) {
                                    return true;
                                }
                            }
                        }
                    }
                }
                c = c.getSuperclass();
            }
        } catch (Throwable ignored) {
        }
        return false;
    }

    private static boolean modelSourceMatches(ModelConfig.ModelSource ms, String texPath, String baseLightPath) {
        if (ms == null || ms.textures == null) {
            return false;
        }
        for (int i = 0; i < ms.textures.length; i++) {
            String[] row = ms.textures[i];
            if (row == null) {
                continue;
            }
            for (int j = 1; j < row.length; j++) {
                if (matchesPath(row[j], texPath, baseLightPath)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean matchesPath(String candidate, String texPath, String baseLightPath) {
        if (candidate == null || candidate.isEmpty()) {
            return false;
        }
        return candidate.equals(texPath) || candidate.equals(baseLightPath)
                || texPath.endsWith("/" + candidate) || baseLightPath.endsWith("/" + candidate);
    }

    private static File writeMissingTextureSummary(List<MissingTextureEntry> entries, boolean ja) {
        File dir = getReportDirectory();
        if (dir == null) {
            return null;
        }
        if (missingTextureSessionFile == null) {
            String ts = new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.ROOT).format(new Date());
            missingTextureSessionFile = new File(dir, ts + "_MissingTexture_session.txt");
        }

        StringBuilder sb = new StringBuilder(2048);
        if (ja) {
            sb.append("======================================================================\n");
            sb.append("  CrossTie Missing Texture (.png 欠落) セッション診断レポート\n");
            sb.append("======================================================================\n");
            sb.append("最終更新 : ").append(new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.ROOT).format(new Date()))
                    .append('\n');
            sb.append("検出件数 : ").append(entries.size()).append(" 件 (RTM関連リソースのみ抽出)\n\n");
            for (int i = 0; i < entries.size(); i++) {
                MissingTextureEntry e = entries.get(i);
                sb.append('[').append(i + 1).append("] ").append(e.resourceKey)
                        .append(" (検出: ").append(e.timestamp).append(")\n");
                sb.append("    期待パス     : ").append(e.expectedPackPath).append('\n');
                if (!e.referencedModels.isEmpty()) {
                    sb.append("    参照元モデル : ");
                    int show = Math.min(5, e.referencedModels.size());
                    for (int j = 0; j < show; j++) {
                        if (j > 0) sb.append(", ");
                        sb.append(e.referencedModels.get(j));
                    }
                    if (e.referencedModels.size() > 5) {
                        sb.append(" (ほか)");
                    }
                    sb.append('\n');
                }
                if (e.isAutoLightTexture) {
                    sb.append("    補足         : \"_light0.png\" 等は textures 配列で \"Light\" 指定時に自動参照されます。\n");
                }
                sb.append('\n');
            }
        } else {
            sb.append("======================================================================\n");
            sb.append("  CrossTie Missing Texture (.png) Session Diagnostic Report\n");
            sb.append("======================================================================\n");
            sb.append("Last Updated : ").append(new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.ROOT).format(new Date()))
                    .append('\n');
            sb.append("Detected     : ").append(entries.size()).append(" (RTM-related resources only)\n\n");
            for (int i = 0; i < entries.size(); i++) {
                MissingTextureEntry e = entries.get(i);
                sb.append('[').append(i + 1).append("] ").append(e.resourceKey)
                        .append(" (at ").append(e.timestamp).append(")\n");
                sb.append("    Expected Path : ").append(e.expectedPackPath).append('\n');
                if (!e.referencedModels.isEmpty()) {
                    sb.append("    Referenced By : ");
                    int show = Math.min(5, e.referencedModels.size());
                    for (int j = 0; j < show; j++) {
                        if (j > 0) sb.append(", ");
                        sb.append(e.referencedModels.get(j));
                    }
                    if (e.referencedModels.size() > 5) {
                        sb.append(" (+ more)");
                    }
                    sb.append('\n');
                }
                if (e.isAutoLightTexture) {
                    sb.append("    Note          : \"_light0.png\" etc. are auto-referenced when \"Light\" is enabled in textures.\n");
                }
                sb.append('\n');
            }
        }

        return writeRawFile(missingTextureSessionFile, sb.toString());
    }

    @SideOnly(Side.CLIENT)
    private static void maybeNotifyMissingTextureChat(File outFile, int count, boolean ja) {
        if (!CrossTieConfig.scriptCrashReportChatNotify) {
            return;
        }
        long now = System.currentTimeMillis();
        if (MISSING_TEX_CHAT_COUNT.get() >= MAX_MISSING_TEX_CHAT_NOTIFIES) {
            return;
        }
        if (lastMissingTexChatMs > 0 && (now - lastMissingTexChatMs) < MISSING_TEX_CHAT_COOLDOWN_MS) {
            return;
        }
        Minecraft mc = Minecraft.getMinecraft();
        if (mc == null || mc.thePlayer == null || mc.ingameGUI == null || mc.ingameGUI.getChatGUI() == null) {
            return;
        }

        lastMissingTexChatMs = now;
        MISSING_TEX_CHAT_COUNT.incrementAndGet();

        String token = ScriptCrashReportWriter.registerReportToken(outFile);
        ChatComponentText root = new ChatComponentText("[CrossTie] ");
        root.setChatStyle(new ChatStyle().setColor(EnumChatFormatting.DARK_AQUA));

        String msgText = ja
                ? "RTMテクスチャ欠落(" + count + "件)を検出しました: " + outFile.getName() + " "
                : "Detected missing RTM textures (" + count + "): " + outFile.getName() + " ";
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

    @SideOnly(Side.CLIENT)
    private static void openReportOnClient(File outFile) {
        ReportEditorLauncher.openWithVsCodeOrDefault(outFile);
    }

    private static File writeReportFile(String fileName, String content) {
        File dir = getReportDirectory();
        if (dir == null) {
            return null;
        }
        return writeRawFile(new File(dir, fileName), content);
    }

    private static File writeRawFile(File file, String content) {
        try {
            File parent = file.getParentFile();
            if (parent != null && !parent.exists()) {
                parent.mkdirs();
            }
            try (OutputStreamWriter writer = new OutputStreamWriter(new FileOutputStream(file, false),
                    StandardCharsets.UTF_8)) {
                writer.write(content);
                writer.flush();
            }
            return file;
        } catch (Throwable t) {
            CrossTie.LOGGER.warn("Failed to write ModelPack diagnostic report: {}", file, t);
            return null;
        }
    }

    private static File getReportDirectory() {
        File root = resolveRunRootDir();
        if (root == null) {
            root = new File(".");
        }
        File dir = new File(new File(root, "CrossTie"), "ModelPackCrashReport");
        if (!dir.exists()) {
            dir.mkdirs();
        }
        return dir;
    }

    private static File resolveRunRootDir() {
        if (FMLCommonHandler.instance().getSide() == Side.CLIENT) {
            File clientDir = getClientDataDir();
            if (clientDir != null) {
                return clientDir;
            }
        }
        MinecraftServer server = MinecraftServer.getServer();
        if (server != null) {
            File dir = server.getFile(".");
            if (dir != null) {
                return dir;
            }
        }
        return new File(".");
    }

    @SideOnly(Side.CLIENT)
    private static File getClientDataDir() {
        try {
            Minecraft mc = Minecraft.getMinecraft();
            return mc != null ? mc.mcDataDir : null;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static boolean resolveShouldUseJapanese() {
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
}
