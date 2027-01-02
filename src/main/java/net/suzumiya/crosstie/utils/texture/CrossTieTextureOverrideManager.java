package net.suzumiya.crosstie.utils.texture;

import cpw.mods.fml.common.FMLCommonHandler;
import cpw.mods.fml.relauncher.Side;
import java.util.Arrays;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.entity.Entity;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.ResourceLocation;
import net.suzumiya.crosstie.server.MaterialOverrideWorldData;

/**
 * Manages texture overrides for entities. Uses primitive array-based lookup to
 * prevent autoboxing overhead in the render loop without external dependencies
 * (works without GTNHLib/fastutil).
 */
public class CrossTieTextureOverrideManager {

    private static final IntObjectMap<MaterialOverrideTable> OVERRIDES = new IntObjectMap<>(64);
    private static final Map<Long, MaterialOverrideTable> TILE_OVERRIDES = new ConcurrentHashMap<Long, MaterialOverrideTable>();
    private static volatile boolean hasEntityOverrides = false;
    private static volatile boolean hasTileOverrides = false;

    private static boolean isDedicatedServer() {
        return FMLCommonHandler.instance().getSide() == Side.SERVER;
    }

    public static int getObjectId(Object obj) {
        if (obj instanceof Entity) {
            return ((Entity) obj).getEntityId();
        }
        return System.identityHashCode(obj);
    }

    private static Object createTextureEntry(String path) {
        if (path.toLowerCase().endsWith(".gif")) {
            return CrossTieGifTextureManager.getOrCreate(path);
        }
        return path.contains(":") ? new ResourceLocation(path) : new ResourceLocation("minecraft", path);
    }

    private static boolean isSameEntryPath(Object current, String path) {
        if (current instanceof ResourceLocation) {
            ResourceLocation loc = (ResourceLocation) current;
            String full = loc.getResourceDomain() + ":" + loc.getResourcePath();
            return loc.getResourcePath().equals(path) || full.equals(path);
        }
        if (current instanceof GifTextureRecord) {
            return ((GifTextureRecord) current).getPath().equals(path);
        }
        return false;
    }

    private static String extractEntryPath(Object current) {
        if (current instanceof ResourceLocation) {
            ResourceLocation loc = (ResourceLocation) current;
            return "minecraft".equals(loc.getResourceDomain()) ? loc.getResourcePath() : loc.toString();
        }
        if (current instanceof GifTextureRecord) {
            return ((GifTextureRecord) current).getPath();
        }
        return "";
    }

    /**
     * Sets the texture for a specific material on an entity or tile entity. Early
     * returns if the texture path is identical to the current one to prevent
     * overhead.
     *
     * @param entity The target object (Entity or TileEntity).
     * @param matId  The material ID (0-255).
     * @param path   The texture path.
     */
    public static void setTexture(Object entity, int matId, String path) {
        if (entity == null || path == null || isDedicatedServer())
            return;

        if (entity instanceof TileEntity) {
            TileEntity te = (TileEntity) entity;
            setTextureByTilePos(te.xCoord, te.yCoord, te.zCoord, matId, path);
            return;
        }
        setTextureByEntityId(getObjectId(entity), matId, path);
    }

    public static synchronized void setTextureByEntityId(int entityId, int matId, String path) {
        if (path == null || isDedicatedServer()) {
            return;
        }
        int matIndex = matId & 0xFF;
        MaterialOverrideTable entityMap = OVERRIDES.get(entityId);
        if (entityMap != null) {
            if (isSameEntryPath(entityMap.get(matIndex), path)) {
                return;
            }
        } else {
            entityMap = new MaterialOverrideTable();
            OVERRIDES.put(entityId, entityMap);
        }
        entityMap.put(matIndex, createTextureEntry(path));
        hasEntityOverrides = true;
    }

    public static void setTextureByTilePos(int x, int y, int z, int matId, String path) {
        if (path == null || isDedicatedServer()) {
            return;
        }
        int matIndex = matId & 0xFF;
        long key = MaterialOverrideWorldData.packBlockPos(x, y, z);
        MaterialOverrideTable table = TILE_OVERRIDES.get(key);
        if (table != null) {
            if (isSameEntryPath(table.get(matIndex), path)) {
                return;
            }
        } else {
            table = new MaterialOverrideTable();
            TILE_OVERRIDES.put(key, table);
        }
        table.put(matIndex, createTextureEntry(path));
        hasTileOverrides = true;
    }

    /**
     * Resets the texture override for a specific material on an entity, reverting
     * it to the default.
     *
     * @param entity The target object (Entity or TileEntity).
     * @param matId  The material ID (0-255).
     */
    public static void resetTexture(Object entity, int matId) {
        if (entity == null || isDedicatedServer())
            return;

        if (entity instanceof TileEntity) {
            TileEntity te = (TileEntity) entity;
            resetTextureByTilePos(te.xCoord, te.yCoord, te.zCoord, matId);
            return;
        }
        resetTextureByEntityId(getObjectId(entity), matId);
    }

    public static synchronized void resetTextureByEntityId(int entityId, int matId) {
        int matIndex = matId & 0xFF;
        MaterialOverrideTable entityMap = OVERRIDES.get(entityId);
        if (entityMap != null) {
            entityMap.remove(matIndex);
            if (entityMap.isEmpty()) {
                OVERRIDES.remove(entityId);
                hasEntityOverrides = !OVERRIDES.isEmpty();
            }
        }
    }

    public static synchronized void resetAllByEntityId(int entityId) {
        OVERRIDES.remove(entityId);
        hasEntityOverrides = !OVERRIDES.isEmpty();
    }

    public static void resetTextureByTilePos(int x, int y, int z, int matId) {
        long key = MaterialOverrideWorldData.packBlockPos(x, y, z);
        MaterialOverrideTable table = TILE_OVERRIDES.get(key);
        if (table != null) {
            table.remove(matId & 0xFF);
            if (table.isEmpty()) {
                TILE_OVERRIDES.remove(key);
                hasTileOverrides = !TILE_OVERRIDES.isEmpty();
            }
        }
    }

    public static void resetAllByTilePos(int x, int y, int z) {
        TILE_OVERRIDES.remove(MaterialOverrideWorldData.packBlockPos(x, y, z));
        hasTileOverrides = !TILE_OVERRIDES.isEmpty();
    }

    public static void resetAll(Object entity) {
        if (entity == null || isDedicatedServer()) {
            return;
        }
        if (entity instanceof TileEntity) {
            TileEntity te = (TileEntity) entity;
            resetAllByTilePos(te.xCoord, te.yCoord, te.zCoord);
        } else {
            resetAllByEntityId(getObjectId(entity));
        }
    }

    public static String getTexturePath(Object entity, int matId) {
        if (entity == null || isDedicatedServer()) {
            return "";
        }
        Object ov = getOverrideForObject(entity, (byte) matId);
        return extractEntryPath(ov);
    }

    /**
     * Entity / TileEntity（実 TE および DH 遠景シャドウ TE 含む）からオーバーライドを取得する。
     */
    public static Object getOverrideForObject(Object obj, byte materialId) {
        if (obj == null || (!hasTileOverrides && !hasEntityOverrides)) {
            return null;
        }
        if (hasTileOverrides && obj instanceof TileEntity) {
            TileEntity te = (TileEntity) obj;
            MaterialOverrideTable table = TILE_OVERRIDES
                    .get(MaterialOverrideWorldData.packBlockPos(te.xCoord, te.yCoord, te.zCoord));
            if (table != null) {
                Object ov = table.get(materialId & 0xFF);
                if (ov != null) {
                    return ov;
                }
            }
        }
        if (!hasEntityOverrides) {
            return null;
        }
        return getOverride(getObjectId(obj), materialId);
    }

    /**
     * Gets the texture override for a specific entity and material. Returns null if
     * no override exists.
     *
     * @param entityId   The entity ID.
     * @param materialId The material ID.
     * @return The overridden texture (ResourceLocation or GifTextureRecord), or
     *         null.
     */
    public static Object getOverride(int entityId, byte materialId) {
        if (!hasEntityOverrides) {
            return null;
        }
        return getOverrideSynced(entityId, materialId);
    }

    private static synchronized Object getOverrideSynced(int entityId, byte materialId) {
        if (OVERRIDES.isEmpty()) {
            return null;
        }
        MaterialOverrideTable entityMap = OVERRIDES.get(entityId);
        if (entityMap != null) {
            return entityMap.get(materialId & 0xFF);
        }
        return null;
    }

    /**
     * Clears all overrides. Used for garbage collection (e.g. on reload).
     */
    public static synchronized void clearAll() {
        OVERRIDES.clear();
        TILE_OVERRIDES.clear();
        hasEntityOverrides = false;
        hasTileOverrides = false;
        if (!isDedicatedServer()) {
            CrossTieGifTextureManager.clearAll();
        }
    }

    public static void bindTexture(Object entity, int matId, String defaultPath) {
        if (isDedicatedServer()) {
            return;
        }
        Object override = null;
        if (entity != null) {
            override = getOverrideForObject(entity, (byte) matId);
        }

        boolean handled = false;
        if (override instanceof ResourceLocation) {
            ResourceLocation loc = (ResourceLocation) override;
            if (loc.getResourcePath().toLowerCase().endsWith(".gif")) {
                GifTextureRecord record = CrossTieGifTextureManager.getOrCreate(loc);
                if (record != null) {
                    int tex = record.getCurrentTextureId(System.currentTimeMillis());
                    if (tex != 0) {
                        CrossTieGifTextureManager.bindTexture(tex);
                        handled = true;
                    }
                }
            } else {
                CrossTieGifTextureManager.unbindTexture(); // ★追加: GIF→静止画に戻す際のキャッシュリセット
                jp.ngt.ngtlib.util.NGTUtilClient.bindTexture(loc);
                handled = true;
            }
        } else if (override instanceof GifTextureRecord) {
            int tex = ((GifTextureRecord) override).getCurrentTextureId(System.currentTimeMillis());
            if (tex != 0) {
                CrossTieGifTextureManager.bindTexture(tex);
                handled = true;
            }
        }

        if (!handled && defaultPath != null && !defaultPath.isEmpty()) {
            ResourceLocation targetLoc = defaultPath.contains(":") ? new ResourceLocation(defaultPath)
                    : new ResourceLocation("minecraft", defaultPath);
            if (targetLoc.getResourcePath().toLowerCase().endsWith(".gif")) {
                GifTextureRecord record = CrossTieGifTextureManager.getOrCreate(targetLoc);
                if (record != null) {
                    int tex = record.getCurrentTextureId(System.currentTimeMillis());
                    if (tex != 0) {
                        CrossTieGifTextureManager.bindTexture(tex);
                        return;
                    }
                }
            }
            CrossTieGifTextureManager.unbindTexture(); // ★追加: デフォルトへのフォールバック時も同様
            jp.ngt.ngtlib.util.NGTUtilClient.bindTexture(targetLoc);
        }
    }

    /**
     * Direct array-indexed table for material IDs (0..255).
     */
    private static final class MaterialOverrideTable {
        private Object[] slots = new Object[16];
        private int count = 0;

        Object get(int matIndex) {
            return matIndex < slots.length ? slots[matIndex] : null;
        }

        void put(int matIndex, Object value) {
            if (matIndex >= slots.length) {
                int newLen = Math.min(256, Math.max(slots.length << 1, Integer.highestOneBit(matIndex) << 1));
                slots = Arrays.copyOf(slots, newLen);
            }
            if (slots[matIndex] == null && value != null) {
                count++;
            } else if (slots[matIndex] != null && value == null) {
                count--;
            }
            slots[matIndex] = value;
        }

        void remove(int matIndex) {
            if (matIndex < slots.length && slots[matIndex] != null) {
                slots[matIndex] = null;
                count--;
            }
        }

        boolean isEmpty() {
            return count == 0;
        }
    }

    /**
     * Lightweight open-addressing int-to-object map (no autoboxing, no external
     * library dependencies).
     */
    private static final class IntObjectMap<V> {
        private int[] keys;
        private Object[] values;
        private boolean[] used;
        private int mask;
        private int size;
        private int maxFill;

        IntObjectMap(int expected) {
            int cap = 16;
            while (cap < expected * 2) {
                cap <<= 1;
            }
            this.keys = new int[cap];
            this.values = new Object[cap];
            this.used = new boolean[cap];
            this.mask = cap - 1;
            this.maxFill = (cap * 3) >>> 2;
        }

        boolean isEmpty() {
            return size == 0;
        }

        @SuppressWarnings("unchecked")
        V get(int key) {
            if (size == 0) {
                return null;
            }
            int idx = mix(key) & mask;
            while (used[idx]) {
                if (keys[idx] == key) {
                    return (V) values[idx];
                }
                idx = (idx + 1) & mask;
            }
            return null;
        }

        void put(int key, V value) {
            int idx = mix(key) & mask;
            while (used[idx]) {
                if (keys[idx] == key) {
                    values[idx] = value;
                    return;
                }
                idx = (idx + 1) & mask;
            }
            used[idx] = true;
            keys[idx] = key;
            values[idx] = value;
            if (++size >= maxFill) {
                rehash(keys.length << 1);
            }
        }

        void remove(int key) {
            if (size == 0) {
                return;
            }
            int idx = mix(key) & mask;
            while (used[idx]) {
                if (keys[idx] == key) {
                    size--;
                    shiftKeys(idx);
                    return;
                }
                idx = (idx + 1) & mask;
            }
        }

        private void shiftKeys(int pos) {
            int last;
            int slot;
            for (;;) {
                pos = ((last = pos) + 1) & mask;
                for (;;) {
                    if (!used[pos]) {
                        used[last] = false;
                        values[last] = null;
                        return;
                    }
                    slot = mix(keys[pos]) & mask;
                    if (last <= pos ? (last >= slot || slot > pos) : (last >= slot && slot > pos)) {
                        break;
                    }
                    pos = (pos + 1) & mask;
                }
                keys[last] = keys[pos];
                values[last] = values[pos];
            }
        }

        void clear() {
            if (size == 0) {
                return;
            }
            Arrays.fill(used, false);
            Arrays.fill(values, null);
            size = 0;
        }

        private void rehash(int newCap) {
            int[] oldKeys = this.keys;
            Object[] oldValues = this.values;
            boolean[] oldUsed = this.used;

            this.keys = new int[newCap];
            this.values = new Object[newCap];
            this.used = new boolean[newCap];
            this.mask = newCap - 1;
            this.maxFill = (newCap * 3) >>> 2;

            for (int i = 0; i < oldKeys.length; i++) {
                if (oldUsed[i]) {
                    int idx = mix(oldKeys[i]) & mask;
                    while (used[idx]) {
                        idx = (idx + 1) & mask;
                    }
                    used[idx] = true;
                    keys[idx] = oldKeys[i];
                    values[idx] = oldValues[i];
                }
            }
        }

        private static int mix(int x) {
            int h = x * -1640531527;
            return h ^ (h >>> 16);
        }
    }
}
