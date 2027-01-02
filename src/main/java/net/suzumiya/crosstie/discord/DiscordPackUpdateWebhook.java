package net.suzumiya.crosstie.discord;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import net.suzumiya.crosstie.CrossTie;
import net.suzumiya.crosstie.Tags;
import net.suzumiya.crosstie.packmanager.PackManifestEntry;
import net.suzumiya.crosstie.packmanager.PackUpdateService;

import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * D-9: 既存の Discord 連携（{@link DiscordConfig#enabled}）が有効な場合、
 * サーバー側モデルパックの更新検知をチャットとは別指定の Webhook チャンネルへ Embed 送信する。
 */
public final class DiscordPackUpdateWebhook {

    private static final int EMBED_COLOR_CROSSTIE = 0x28BAA5;
    private static final int MAX_LISTED_UPDATES = 15;
    private static final int CONNECT_TIMEOUT_MS = 4000;
    private static final int READ_TIMEOUT_MS = 5000;

    // 同一セッション内の重複通知防止 ("packId@latestVersion")
    private static final Set<String> NOTIFIED_KEYS = Collections
            .newSetFromMap(new ConcurrentHashMap<String, Boolean>());

    private DiscordPackUpdateWebhook() {
    }

    public static void clearSessionHistory() {
        NOTIFIED_KEYS.clear();
    }

    public static void notifyIfUpdatesFound(List<PackManifestEntry> entries) {
        if (!DiscordConfig.enabled || !DiscordConfig.sendPackUpdates) {
            return;
        }
        String webhookUrl = DiscordConfig.resolvedPackUpdateWebhookUrl;
        if (webhookUrl == null || webhookUrl.trim().isEmpty()) {
            return;
        }
        webhookUrl = webhookUrl.trim();
        if (!PackUpdateService.isSafeRemoteHttpsUrl(webhookUrl)) {
            return;
        }

        List<PackManifestEntry> newlyFound = new ArrayList<PackManifestEntry>();
        for (int i = 0; i < entries.size(); i++) {
            PackManifestEntry e = entries.get(i);
            if (e.status != PackManifestEntry.UpdateStatus.UPDATE_AVAILABLE) {
                continue;
            }
            String key = e.packId + "@" + e.latestVersion;
            if (NOTIFIED_KEYS.add(key)) {
                newlyFound.add(e);
            }
        }
        if (newlyFound.isEmpty()) {
            return;
        }

        try {
            JsonObject payload = buildEmbedPayload(newlyFound);
            postJson(webhookUrl, payload.toString());
            CrossTie.LOGGER.info("[CrossTie-PackManager] Sent Discord pack update webhook ({} pack(s)).",
                    newlyFound.size());
        } catch (Throwable t) {
            CrossTie.LOGGER.warn("[CrossTie-PackManager] Failed to send Discord pack update webhook: {}",
                    t.getMessage());
        }
    }

    private static JsonObject buildEmbedPayload(List<PackManifestEntry> updates) {
        StringBuilder desc = new StringBuilder(1024);
        int limit = Math.min(MAX_LISTED_UPDATES, updates.size());
        for (int i = 0; i < limit; i++) {
            PackManifestEntry e = updates.get(i);
            desc.append("**").append(e.displayName).append("**");
            if (!e.author.isEmpty()) {
                desc.append(" (by ").append(e.author).append(")");
            }
            desc.append("\n`").append(e.localVersion).append("` → `").append(e.latestVersion).append("`");
            String dl = e.getEffectiveDownloadUrl();
            if (!dl.isEmpty()) {
                desc.append(" | [Download](").append(dl).append(")");
            }
            if (!e.changelog.isEmpty()) {
                String firstLine = e.changelog.split("\\r?\\n")[0].trim();
                if (firstLine.length() > 90) {
                    firstLine = firstLine.substring(0, 87) + "...";
                }
                if (!firstLine.isEmpty()) {
                    desc.append("\n> ").append(firstLine);
                }
            }
            desc.append("\n\n");
        }
        if (updates.size() > limit) {
            desc.append("...他 ").append(updates.size() - limit).append(" 件");
        }
        String descStr = desc.toString().trim();
        if (descStr.length() > 3800) {
            descStr = descStr.substring(0, 3797) + "...";
        }

        JsonObject embed = new JsonObject();
        embed.addProperty("title", "モデルパック更新通知 (" + updates.size() + "件)");
        embed.addProperty("description", descStr);
        embed.addProperty("color", EMBED_COLOR_CROSSTIE);

        JsonObject footer = new JsonObject();
        footer.addProperty("text", "CrossTie PackManager v" + Tags.VERSION);
        embed.add("footer", footer);

        JsonArray embeds = new JsonArray();
        embeds.add(embed);

        JsonObject root = new JsonObject();
        root.addProperty("username", "CrossTie PackManager");
        root.add("embeds", embeds);
        return root;
    }

    private static void postJson(String webhookUrl, String jsonBody) throws Exception {
        HttpURLConnection conn = (HttpURLConnection) new URL(webhookUrl).openConnection();
        conn.setRequestMethod("POST");
        conn.setDoOutput(true);
        conn.setConnectTimeout(CONNECT_TIMEOUT_MS);
        conn.setReadTimeout(READ_TIMEOUT_MS);
        conn.setRequestProperty("Content-Type", "application/json; charset=UTF-8");
        conn.setRequestProperty("User-Agent", "CrossTie-PackManager/" + Tags.VERSION);

        byte[] bytes = jsonBody.getBytes(StandardCharsets.UTF_8);
        OutputStream os = conn.getOutputStream();
        try {
            os.write(bytes);
            os.flush();
        } finally {
            os.close();
        }
        int code = conn.getResponseCode();
        conn.disconnect();
        if (code < 200 || code >= 300) {
            throw new IllegalStateException("Discord webhook returned HTTP " + code);
        }
    }
}
