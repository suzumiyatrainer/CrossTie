package net.suzumiya.crosstie.client.model;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import jp.ngt.ngtlib.renderer.model.TextureCoordinate;
import jp.ngt.ngtlib.renderer.model.VecAccuracy;
import jp.ngt.ngtlib.renderer.model.Vertex;
import net.minecraft.util.MathHelper;

/**
 * P2-L6: {@code CachedPolygonModel$CachedModel} デシリアライズ時の頂点・法線・UV インターンテーブル。
 *
 * <p>各 {@code CachedModel} インスタンスにつきコンストラクタ内でのみ使用し、{@code <init>} の RETURN で
 * 参照を {@code null} 解放するため、完全ロックレス・スレッドセーフかつ常駐オーバーヘッド 0 バイト。</p>
 *
 * <p>NGTLib 実ソースの量子化式と完全一致させ、負数丸め誤差・{@code -0.0F} 消失を防止している:
 * <ul>
 *   <li>{@code VertexShort}: {@code (short) MathHelper.floor_float(v * 2000.0F)}</li>
 *   <li>{@code TexCoordinateShort}: {@code (short) (v * 2000.0F)}（0方向切り捨て）</li>
 *   <li>{@code MEDIUM}: {@code Float.floatToIntBits(v)}（{@code -0.0F} と {@code +0.0F} を厳密区別）</li>
 * </ul></p>
 */
@SideOnly(Side.CLIENT)
public final class CachedModelInternTables {

    private static final int INITIAL_VERTEX_CAPACITY = 256;
    private static final int INITIAL_UV_CAPACITY = 128;
    private static final int MAX_CAPACITY = 1 << 20;

    private VertexFloatTable vertexFloatTable;
    private VertexShortTable vertexShortTable;
    private UvFloatTable uvFloatTable;
    private UvShortTable uvShortTable;

    public Vertex internVertex(float x, float y, float z, VecAccuracy accuracy) {
        if (accuracy == VecAccuracy.LOW) {
            VertexShortTable table = this.vertexShortTable;
            if (table == null) {
                table = new VertexShortTable(INITIAL_VERTEX_CAPACITY);
                this.vertexShortTable = table;
            }
            return table.intern(x, y, z, accuracy);
        }
        VertexFloatTable table = this.vertexFloatTable;
        if (table == null) {
            table = new VertexFloatTable(INITIAL_VERTEX_CAPACITY);
            this.vertexFloatTable = table;
        }
        return table.intern(x, y, z, accuracy);
    }

    public TextureCoordinate internUv(float u, float v, VecAccuracy accuracy) {
        if (accuracy == VecAccuracy.LOW) {
            UvShortTable table = this.uvShortTable;
            if (table == null) {
                table = new UvShortTable(INITIAL_UV_CAPACITY);
                this.uvShortTable = table;
            }
            return table.intern(u, v, accuracy);
        }
        UvFloatTable table = this.uvFloatTable;
        if (table == null) {
            table = new UvFloatTable(INITIAL_UV_CAPACITY);
            this.uvFloatTable = table;
        }
        return table.intern(u, v, accuracy);
    }

    private static int mix3(int bx, int by, int bz) {
        int h = bx * 0x9E3779B9;
        h ^= by * 0x85EBCA6B;
        h = Integer.rotateLeft(h, 13) * 5 + 0xE6546B64;
        h ^= bz * 0xC2B2AE35;
        h ^= (h >>> 16);
        h *= 0x85EBCA6B;
        h ^= (h >>> 13);
        return h;
    }

    private static int mixLong(long key) {
        long z = key;
        z = (z ^ (z >>> 30)) * 0xBF58476D1CE4E5B9L;
        z = (z ^ (z >>> 27)) * 0x94D049BB133111EBL;
        return (int) (z ^ (z >>> 31));
    }

    private static int mixInt(int key) {
        int h = key;
        h ^= (h >>> 16);
        h *= 0x85EBCA6B;
        h ^= (h >>> 13);
        h *= 0xC2B2AE35;
        h ^= (h >>> 16);
        return h;
    }

    private static final class VertexFloatTable {
        private int[] keys;
        private Vertex[] values;
        private int size;
        private int threshold;

        VertexFloatTable(int capacity) {
            this.keys = new int[capacity * 3];
            this.values = new Vertex[capacity];
            this.threshold = (capacity * 5) >>> 3;
        }

        Vertex intern(float x, float y, float z, VecAccuracy accuracy) {
            int bx = Float.floatToIntBits(x);
            int by = Float.floatToIntBits(y);
            int bz = Float.floatToIntBits(z);
            int mask = this.values.length - 1;
            int slot = mix3(bx, by, bz) & mask;
            Vertex[] vals = this.values;
            int[] ks = this.keys;

            while (true) {
                Vertex existing = vals[slot];
                if (existing == null) {
                    Vertex created = Vertex.create(x, y, z, accuracy);
                    if (this.size >= this.threshold) {
                        if (!rehash()) {
                            return created;
                        }
                        return insertNew(bx, by, bz, created);
                    }
                    int base = slot * 3;
                    ks[base] = bx;
                    ks[base + 1] = by;
                    ks[base + 2] = bz;
                    vals[slot] = created;
                    this.size++;
                    return created;
                }
                int base = slot * 3;
                if (ks[base] == bx && ks[base + 1] == by && ks[base + 2] == bz) {
                    return existing;
                }
                slot = (slot + 1) & mask;
            }
        }

        private Vertex insertNew(int bx, int by, int bz, Vertex created) {
            int mask = this.values.length - 1;
            int slot = mix3(bx, by, bz) & mask;
            Vertex[] vals = this.values;
            int[] ks = this.keys;
            while (vals[slot] != null) {
                slot = (slot + 1) & mask;
            }
            int base = slot * 3;
            ks[base] = bx;
            ks[base + 1] = by;
            ks[base + 2] = bz;
            vals[slot] = created;
            this.size++;
            return created;
        }

        private boolean rehash() {
            int oldCap = this.values.length;
            if (oldCap >= MAX_CAPACITY) {
                return false;
            }
            int newCap = oldCap << 1;
            int newMask = newCap - 1;
            int[] oldKeys = this.keys;
            Vertex[] oldVals = this.values;
            int[] newKeys = new int[newCap * 3];
            Vertex[] newVals = new Vertex[newCap];

            for (int i = 0; i < oldCap; i++) {
                Vertex v = oldVals[i];
                if (v == null) {
                    continue;
                }
                int ob = i * 3;
                int bx = oldKeys[ob];
                int by = oldKeys[ob + 1];
                int bz = oldKeys[ob + 2];
                int slot = mix3(bx, by, bz) & newMask;
                while (newVals[slot] != null) {
                    slot = (slot + 1) & newMask;
                }
                int nb = slot * 3;
                newKeys[nb] = bx;
                newKeys[nb + 1] = by;
                newKeys[nb + 2] = bz;
                newVals[slot] = v;
            }
            this.keys = newKeys;
            this.values = newVals;
            this.threshold = (newCap * 5) >>> 3;
            return true;
        }
    }

    private static final class VertexShortTable {
        private long[] keys;
        private Vertex[] values;
        private int size;
        private int threshold;

        VertexShortTable(int capacity) {
            this.keys = new long[capacity];
            this.values = new Vertex[capacity];
            this.threshold = (capacity * 5) >>> 3;
        }

        Vertex intern(float x, float y, float z, VecAccuracy accuracy) {
            // VertexShort 実ソースと完全一致: floor_float を使用
            short sx = (short) MathHelper.floor_float(x * 2000.0F);
            short sy = (short) MathHelper.floor_float(y * 2000.0F);
            short sz = (short) MathHelper.floor_float(z * 2000.0F);
            long key = ((sx & 0xFFFFL) << 32) | ((sy & 0xFFFFL) << 16) | (sz & 0xFFFFL);

            int mask = this.values.length - 1;
            int slot = mixLong(key) & mask;
            Vertex[] vals = this.values;
            long[] ks = this.keys;

            while (true) {
                Vertex existing = vals[slot];
                if (existing == null) {
                    Vertex created = Vertex.create(x, y, z, accuracy);
                    if (this.size >= this.threshold) {
                        if (!rehash()) {
                            return created;
                        }
                        return insertNew(key, created);
                    }
                    ks[slot] = key;
                    vals[slot] = created;
                    this.size++;
                    return created;
                }
                if (ks[slot] == key) {
                    return existing;
                }
                slot = (slot + 1) & mask;
            }
        }

        private Vertex insertNew(long key, Vertex created) {
            int mask = this.values.length - 1;
            int slot = mixLong(key) & mask;
            Vertex[] vals = this.values;
            long[] ks = this.keys;
            while (vals[slot] != null) {
                slot = (slot + 1) & mask;
            }
            ks[slot] = key;
            vals[slot] = created;
            this.size++;
            return created;
        }

        private boolean rehash() {
            int oldCap = this.values.length;
            if (oldCap >= MAX_CAPACITY) {
                return false;
            }
            int newCap = oldCap << 1;
            int newMask = newCap - 1;
            long[] oldKeys = this.keys;
            Vertex[] oldVals = this.values;
            long[] newKeys = new long[newCap];
            Vertex[] newVals = new Vertex[newCap];

            for (int i = 0; i < oldCap; i++) {
                Vertex v = oldVals[i];
                if (v == null) {
                    continue;
                }
                long k = oldKeys[i];
                int slot = mixLong(k) & newMask;
                while (newVals[slot] != null) {
                    slot = (slot + 1) & newMask;
                }
                newKeys[slot] = k;
                newVals[slot] = v;
            }
            this.keys = newKeys;
            this.values = newVals;
            this.threshold = (newCap * 5) >>> 3;
            return true;
        }
    }

    private static final class UvFloatTable {
        private long[] keys;
        private TextureCoordinate[] values;
        private int size;
        private int threshold;

        UvFloatTable(int capacity) {
            this.keys = new long[capacity];
            this.values = new TextureCoordinate[capacity];
            this.threshold = (capacity * 5) >>> 3;
        }

        TextureCoordinate intern(float u, float v, VecAccuracy accuracy) {
            long key = (((long) Float.floatToIntBits(u)) << 32) | (Float.floatToIntBits(v) & 0xFFFFFFFFL);
            int mask = this.values.length - 1;
            int slot = mixLong(key) & mask;
            TextureCoordinate[] vals = this.values;
            long[] ks = this.keys;

            while (true) {
                TextureCoordinate existing = vals[slot];
                if (existing == null) {
                    TextureCoordinate created = TextureCoordinate.create(u, v, accuracy);
                    if (this.size >= this.threshold) {
                        if (!rehash()) {
                            return created;
                        }
                        return insertNew(key, created);
                    }
                    ks[slot] = key;
                    vals[slot] = created;
                    this.size++;
                    return created;
                }
                if (ks[slot] == key) {
                    return existing;
                }
                slot = (slot + 1) & mask;
            }
        }

        private TextureCoordinate insertNew(long key, TextureCoordinate created) {
            int mask = this.values.length - 1;
            int slot = mixLong(key) & mask;
            TextureCoordinate[] vals = this.values;
            long[] ks = this.keys;
            while (vals[slot] != null) {
                slot = (slot + 1) & mask;
            }
            ks[slot] = key;
            vals[slot] = created;
            this.size++;
            return created;
        }

        private boolean rehash() {
            int oldCap = this.values.length;
            if (oldCap >= MAX_CAPACITY) {
                return false;
            }
            int newCap = oldCap << 1;
            int newMask = newCap - 1;
            long[] oldKeys = this.keys;
            TextureCoordinate[] oldVals = this.values;
            long[] newKeys = new long[newCap];
            TextureCoordinate[] newVals = new TextureCoordinate[newCap];

            for (int i = 0; i < oldCap; i++) {
                TextureCoordinate tc = oldVals[i];
                if (tc == null) {
                    continue;
                }
                long k = oldKeys[i];
                int slot = mixLong(k) & newMask;
                while (newVals[slot] != null) {
                    slot = (slot + 1) & newMask;
                }
                newKeys[slot] = k;
                newVals[slot] = tc;
            }
            this.keys = newKeys;
            this.values = newVals;
            this.threshold = (newCap * 5) >>> 3;
            return true;
        }
    }

    private static final class UvShortTable {
        private int[] keys;
        private TextureCoordinate[] values;
        private int size;
        private int threshold;

        UvShortTable(int capacity) {
            this.keys = new int[capacity];
            this.values = new TextureCoordinate[capacity];
            this.threshold = (capacity * 5) >>> 3;
        }

        TextureCoordinate intern(float u, float v, VecAccuracy accuracy) {
            // TexCoordinateShort 実ソースと完全一致: floor_float なし（0方向切り捨て）
            short su = (short) (u * 2000.0F);
            short sv = (short) (v * 2000.0F);
            int key = ((su & 0xFFFF) << 16) | (sv & 0xFFFF);

            int mask = this.values.length - 1;
            int slot = mixInt(key) & mask;
            TextureCoordinate[] vals = this.values;
            int[] ks = this.keys;

            while (true) {
                TextureCoordinate existing = vals[slot];
                if (existing == null) {
                    TextureCoordinate created = TextureCoordinate.create(u, v, accuracy);
                    if (this.size >= this.threshold) {
                        if (!rehash()) {
                            return created;
                        }
                        return insertNew(key, created);
                    }
                    ks[slot] = key;
                    vals[slot] = created;
                    this.size++;
                    return created;
                }
                if (ks[slot] == key) {
                    return existing;
                }
                slot = (slot + 1) & mask;
            }
        }

        private TextureCoordinate insertNew(int key, TextureCoordinate created) {
            int mask = this.values.length - 1;
            int slot = mixInt(key) & mask;
            TextureCoordinate[] vals = this.values;
            int[] ks = this.keys;
            while (vals[slot] != null) {
                slot = (slot + 1) & mask;
            }
            ks[slot] = key;
            vals[slot] = created;
            this.size++;
            return created;
        }

        private boolean rehash() {
            int oldCap = this.values.length;
            if (oldCap >= MAX_CAPACITY) {
                return false;
            }
            int newCap = oldCap << 1;
            int newMask = newCap - 1;
            int[] oldKeys = this.keys;
            TextureCoordinate[] oldVals = this.values;
            int[] newKeys = new int[newCap];
            TextureCoordinate[] newVals = new TextureCoordinate[newCap];

            for (int i = 0; i < oldCap; i++) {
                TextureCoordinate tc = oldVals[i];
                if (tc == null) {
                    continue;
                }
                int k = oldKeys[i];
                int slot = mixInt(k) & newMask;
                while (newVals[slot] != null) {
                    slot = (slot + 1) & newMask;
                }
                newKeys[slot] = k;
                newVals[slot] = tc;
            }
            this.keys = newKeys;
            this.values = newVals;
            this.threshold = (newCap * 5) >>> 3;
            return true;
        }
    }
}
