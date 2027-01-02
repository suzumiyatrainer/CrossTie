package net.suzumiya.crosstie.client.gui;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import jp.ngt.rtm.modelpack.IModelSelector;
import jp.ngt.rtm.modelpack.IModelSelectorWithType;
import jp.ngt.rtm.modelpack.texture.TextureManager.TexturePropertyType;
import net.minecraft.client.Minecraft;
import net.suzumiya.crosstie.CrossTie;
import net.suzumiya.crosstie.CrossTieConfig;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.lang.reflect.Type;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * モデル・看板選択 GUI の「お気に入り（ピン留め）」および「最近使った履歴」を
 * クライアントローカル JSON ({@code config/CrossTie/model_gui_favorites.json}) に永続化するストア。
 *
 * <p>専用サーバーでは一切ロードされない {@link Side#CLIENT} 専用クラス。</p>
 */
@SideOnly(Side.CLIENT)
public final class ModelGuiPreferenceStore {

    private static final int SCHEMA_VERSION = 1;
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
    private static final Type PAYLOAD_TYPE = new TypeToken<StoragePayload>() {}.getType();

    private static final ExecutorService IO_EXECUTOR = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "CrossTie-GuiFav-IO");
        t.setDaemon(true);
        return t;
    });

    private static final Object LOCK = new Object();
    private static boolean loaded = false;
    private static final Map<String, LinkedHashSet<String>> FAVORITES = new LinkedHashMap<>();
    private static final Map<String, LinkedList<String>> RECENT = new LinkedHashMap<>();

    private ModelGuiPreferenceStore() {
    }

    public static String categoryFor(IModelSelector selector) {
        if (selector == null) {
            return "model:unknown";
        }
        String modelType = selector.getModelType();
        if (modelType == null || modelType.isEmpty()) {
            modelType = "unknown";
        }
        if (selector instanceof IModelSelectorWithType) {
            String subType = ((IModelSelectorWithType) selector).getSubType();
            if (subType != null && !subType.isEmpty()) {
                return "model:" + modelType + ":" + subType;
            }
        }
        return "model:" + modelType;
    }

    public static String categoryFor(TexturePropertyType type) {
        return "texture:" + (type != null ? type.name() : "unknown");
    }

    public static boolean isFavorite(String category, String id) {
        if (category == null || id == null || id.isEmpty()) {
            return false;
        }
        synchronized (LOCK) {
            ensureLoadedLocked();
            Set<String> set = FAVORITES.get(category);
            return set != null && set.contains(id);
        }
    }

    public static boolean toggleFavorite(String category, String id) {
        if (category == null || id == null || id.isEmpty()) {
            return false;
        }
        final boolean nowFavorite;
        final StoragePayload snapshot;
        synchronized (LOCK) {
            ensureLoadedLocked();
            LinkedHashSet<String> set = FAVORITES.computeIfAbsent(category, k -> new LinkedHashSet<>());
            if (set.contains(id)) {
                set.remove(id);
                nowFavorite = false;
                if (set.isEmpty()) {
                    FAVORITES.remove(category);
                }
            } else {
                set.add(id);
                nowFavorite = true;
            }
            snapshot = createSnapshotLocked();
        }
        saveAsync(snapshot);
        return nowFavorite;
    }

    public static void recordRecent(String category, String id) {
        if (category == null || id == null || id.isEmpty()) {
            return;
        }
        final StoragePayload snapshot;
        synchronized (LOCK) {
            ensureLoadedLocked();
            int limit = Math.max(5, Math.min(100, CrossTieConfig.modelGuiHistoryLimit));
            LinkedList<String> list = RECENT.computeIfAbsent(category, k -> new LinkedList<>());
            list.remove(id);
            list.addFirst(id);
            while (list.size() > limit) {
                list.removeLast();
            }
            snapshot = createSnapshotLocked();
        }
        saveAsync(snapshot);
    }

    public static List<String> getRecentList(String category) {
        if (category == null) {
            return Collections.emptyList();
        }
        synchronized (LOCK) {
            ensureLoadedLocked();
            LinkedList<String> list = RECENT.get(category);
            if (list == null || list.isEmpty()) {
                return Collections.emptyList();
            }
            return new ArrayList<>(list);
        }
    }

    public static int getFavoriteCount(String category) {
        if (category == null) {
            return 0;
        }
        synchronized (LOCK) {
            ensureLoadedLocked();
            Set<String> set = FAVORITES.get(category);
            return set != null ? set.size() : 0;
        }
    }

    public static int getRecentCount(String category) {
        if (category == null) {
            return 0;
        }
        synchronized (LOCK) {
            ensureLoadedLocked();
            LinkedList<String> list = RECENT.get(category);
            return list != null ? list.size() : 0;
        }
    }

    private static File getStorageFile() {
        File baseDir = null;
        try {
            Minecraft mc = Minecraft.getMinecraft();
            if (mc != null) {
                baseDir = mc.mcDataDir;
            }
        } catch (Throwable ignored) {
        }
        if (baseDir == null) {
            baseDir = new File(".");
        }
        return new File(new File(new File(baseDir, "config"), "CrossTie"), "model_gui_favorites.json");
    }

    private static void ensureLoadedLocked() {
        if (loaded) {
            return;
        }
        loaded = true;
        File file = getStorageFile();
        if (!file.isFile()) {
            return;
        }
        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(new FileInputStream(file), StandardCharsets.UTF_8))) {
            StoragePayload payload = GSON.fromJson(reader, PAYLOAD_TYPE);
            if (payload == null) {
                return;
            }
            if (payload.favorites != null) {
                for (Map.Entry<String, List<String>> entry : payload.favorites.entrySet()) {
                    if (entry.getKey() == null || entry.getValue() == null || entry.getValue().isEmpty()) {
                        continue;
                    }
                    LinkedHashSet<String> set = new LinkedHashSet<>();
                    for (String id : entry.getValue()) {
                        if (id != null && !id.isEmpty()) {
                            set.add(id);
                        }
                    }
                    if (!set.isEmpty()) {
                        FAVORITES.put(entry.getKey(), set);
                    }
                }
            }
            if (payload.recent != null) {
                int limit = Math.max(5, Math.min(100, CrossTieConfig.modelGuiHistoryLimit));
                for (Map.Entry<String, List<String>> entry : payload.recent.entrySet()) {
                    if (entry.getKey() == null || entry.getValue() == null || entry.getValue().isEmpty()) {
                        continue;
                    }
                    LinkedList<String> list = new LinkedList<>();
                    for (String id : entry.getValue()) {
                        if (id != null && !id.isEmpty() && !list.contains(id)) {
                            list.add(id);
                            if (list.size() >= limit) {
                                break;
                            }
                        }
                    }
                    if (!list.isEmpty()) {
                        RECENT.put(entry.getKey(), list);
                    }
                }
            }
        } catch (Throwable t) {
            CrossTie.LOGGER.warn("[GuiFavorites] Failed to load {}: {}", file.getAbsolutePath(), t.getMessage());
        }
    }

    private static StoragePayload createSnapshotLocked() {
        StoragePayload payload = new StoragePayload();
        payload.version = SCHEMA_VERSION;
        payload.favorites = new LinkedHashMap<>();
        for (Map.Entry<String, LinkedHashSet<String>> e : FAVORITES.entrySet()) {
            if (!e.getValue().isEmpty()) {
                payload.favorites.put(e.getKey(), new ArrayList<>(e.getValue()));
            }
        }
        payload.recent = new LinkedHashMap<>();
        for (Map.Entry<String, LinkedList<String>> e : RECENT.entrySet()) {
            if (!e.getValue().isEmpty()) {
                payload.recent.put(e.getKey(), new ArrayList<>(e.getValue()));
            }
        }
        return payload;
    }

    private static void saveAsync(final StoragePayload snapshot) {
        IO_EXECUTOR.submit(() -> {
            File target = getStorageFile();
            try {
                File parent = target.getParentFile();
                if (parent != null && !parent.exists()) {
                    parent.mkdirs();
                }
                File tmp = new File(parent, target.getName() + ".tmp");
                try (BufferedWriter writer = new BufferedWriter(
                        new OutputStreamWriter(new FileOutputStream(tmp), StandardCharsets.UTF_8))) {
                    GSON.toJson(snapshot, writer);
                }
                try {
                    Files.move(tmp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING);
                } catch (Throwable moveEx) {
                    if (target.exists()) {
                        target.delete();
                    }
                    tmp.renameTo(target);
                }
            } catch (Throwable t) {
                CrossTie.LOGGER.warn("[GuiFavorites] Failed to save {}: {}", target.getAbsolutePath(), t.getMessage());
            }
        });
    }

    private static final class StoragePayload {
        int version = SCHEMA_VERSION;
        Map<String, List<String>> favorites = new HashMap<>();
        Map<String, List<String>> recent = new HashMap<>();
    }
}
