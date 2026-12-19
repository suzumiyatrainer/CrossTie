package net.suzumiya.crosstie.dh;

import net.minecraft.nbt.CompressedStreamTools;
import net.minecraft.nbt.NBTTagCompound;
import net.suzumiya.crosstie.CrossTie;
import net.suzumiya.crosstie.client.dh.DhWorldReadSetHook;
import net.suzumiya.crosstie.client.dh.DhWorldReadSetHook.BlockSnapshot;
import net.suzumiya.crosstie.network.dh.MessageFarTeSync.FarTeDescriptor;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;
import java.util.zip.CRC32;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

/**
 * DH 遠景 TE プロキシ向けの極限低負荷・低容量永続キャッシュ IO ({@code CTDH} フォーマット + GZIP + CRC32)。
 *
 * <ul>
 * <li>文字列パレット (String Interning) で modelName / ブロック名 / コマブロ文字列を重複排除</li>
 * <li>チャンク内座標は 2 byte ({@code localXZ} + {@code y})、Read-Set は RLE（垂直連続 2B /
 * 直方体 7B / 相対座標）で圧縮</li>
 * <li>デフォルト変換パラメータは 1 byte ビットマスクで完全省略</li>
 * <li>書き込みは単一バックグラウンドスレッドで {@code .tmp} → アトミック置換（プレイ中ディスク I/O ゼロ）</li>
 * <li>破損・バージョン不一致時は無音で破棄し安全にフォールバック</li>
 * </ul>
 */
public final class DhPersistentCacheIO {

    private static final int MAGIC = 0x43544448; // "CTDH"
    private static final byte VERSION = 1;
    private static final byte SECTION_SERVER = 1;
    private static final byte SECTION_CLIENT = 2;

    public static final int CLIENT_TTL_DAYS = 30;
    public static final int CLIENT_MAX_ENTRIES = 4096;

    private static final ExecutorService IO_EXECUTOR = Executors.newSingleThreadExecutor(new ThreadFactory() {
        @Override
        public Thread newThread(Runnable r) {
            Thread t = new Thread(r, "CrossTie-DH-CacheIO");
            t.setDaemon(true);
            t.setPriority(Thread.MIN_PRIORITY);
            return t;
        }
    });

    private DhPersistentCacheIO() {
    }

    // ---- サーバー永続キャッシュモデル ----

    public static final class ServerCacheData {
        public final Map<Long, List<FarTeDescriptor>> chunks = new HashMap<Long, List<FarTeDescriptor>>();
        public final Map<Long, long[]> readSets = new HashMap<Long, long[]>();
    }

    // ---- クライアント永続キャッシュモデル ----

    public static final class ClientTeSnapshotEntry {
        public int lastSeenDay;
        public long[] readSet;
        public List<BlockSnapshot> snapshots;

        public ClientTeSnapshotEntry(int lastSeenDay, long[] readSet, List<BlockSnapshot> snapshots) {
            this.lastSeenDay = lastSeenDay;
            this.readSet = readSet;
            this.snapshots = snapshots;
        }
    }

    public static int currentEpochDay() {
        return (int) (System.currentTimeMillis() / 86_400_000L);
    }

    // ---- 文字列パレット ----

    private static final class StringPaletteWriter {
        final Map<String, Integer> indexByStr = new LinkedHashMap<String, Integer>();
        final List<String> list = new ArrayList<String>();

        int intern(String s) {
            if (s == null) {
                s = "";
            }
            Integer existing = indexByStr.get(s);
            if (existing != null) {
                return existing.intValue();
            }
            int idx = list.size();
            indexByStr.put(s, Integer.valueOf(idx));
            list.add(s);
            return idx;
        }
    }

    // ---- VarInt ユーティリティ ----

    public static void writeVarInt(DataOutputStream out, int value) throws IOException {
        int v = value;
        while ((v & ~0x7F) != 0) {
            out.writeByte((v & 0x7F) | 0x80);
            v >>>= 7;
        }
        out.writeByte(v);
    }

    public static int readVarInt(DataInputStream in) throws IOException {
        int result = 0;
        int shift = 0;
        while (shift < 35) {
            int b = in.readUnsignedByte();
            result |= (b & 0x7F) << shift;
            if ((b & 0x80) == 0) {
                return result;
            }
            shift += 7;
        }
        throw new IOException("Malformed VarInt");
    }

    // ---- Read-Set RLE 圧縮・展開 ----

    public static void writeReadSetRle(DataOutputStream out, int teX, int teY, int teZ, long[] coords)
            throws IOException {
        if (coords == null || coords.length == 0) {
            out.writeByte(2);
            writeVarInt(out, 0);
            return;
        }
        int n = Math.min(coords.length, DhWorldReadSetHook.MAX_READ_SET_COORDS);

        // 種別 0: 真下連続 (dx==0, dz==0, dy==-1..-n) 判定
        boolean verticalDown = (n <= 127);
        if (verticalDown) {
            for (int i = 0; i < n; i++) {
                int x = DhWorldReadSetHook.unpackX(coords[i]);
                int y = DhWorldReadSetHook.unpackY(coords[i]);
                int z = DhWorldReadSetHook.unpackZ(coords[i]);
                if (x != teX || z != teZ || y != teY - (i + 1)) {
                    verticalDown = false;
                    break;
                }
            }
        }
        if (verticalDown) {
            out.writeByte(0);
            out.writeByte(n);
            return;
        }

        // 種別 1: 密な直方体 RLE 判定
        int minDx = Integer.MAX_VALUE, minDy = Integer.MAX_VALUE, minDz = Integer.MAX_VALUE;
        int maxDx = Integer.MIN_VALUE, maxDy = Integer.MIN_VALUE, maxDz = Integer.MIN_VALUE;
        for (int i = 0; i < n; i++) {
            int dx = DhWorldReadSetHook.unpackX(coords[i]) - teX;
            int dy = DhWorldReadSetHook.unpackY(coords[i]) - teY;
            int dz = DhWorldReadSetHook.unpackZ(coords[i]) - teZ;
            if (dx < minDx)
                minDx = dx;
            if (dx > maxDx)
                maxDx = dx;
            if (dy < minDy)
                minDy = dy;
            if (dy > maxDy)
                maxDy = dy;
            if (dz < minDz)
                minDz = dz;
            if (dz > maxDz)
                maxDz = dz;
        }
        long boxVol = (long) (maxDx - minDx + 1) * (long) (maxDy - minDy + 1) * (long) (maxDz - minDz + 1);
        if (boxVol == n && minDx >= -128 && maxDx <= 127 && minDy >= -128 && maxDy <= 127 && minDz >= -128
                && maxDz <= 127) {
            out.writeByte(1);
            out.writeByte(minDx);
            out.writeByte(minDy);
            out.writeByte(minDz);
            out.writeByte(maxDx);
            out.writeByte(maxDy);
            out.writeByte(maxDz);
            return;
        }

        // 種別 2: 相対座標リスト
        boolean allByteRange = (minDx >= -128 && maxDx <= 127 && minDy >= -128 && maxDy <= 127 && minDz >= -128
                && maxDz <= 127);
        out.writeByte(allByteRange ? 2 : 3);
        writeVarInt(out, n);
        for (int i = 0; i < n; i++) {
            int dx = DhWorldReadSetHook.unpackX(coords[i]) - teX;
            int dy = DhWorldReadSetHook.unpackY(coords[i]) - teY;
            int dz = DhWorldReadSetHook.unpackZ(coords[i]) - teZ;
            if (allByteRange) {
                out.writeByte(dx);
                out.writeByte(dy);
                out.writeByte(dz);
            } else {
                out.writeInt(dx);
                out.writeInt(dy);
                out.writeInt(dz);
            }
        }
    }

    public static long[] readReadSetRle(DataInputStream in, int teX, int teY, int teZ) throws IOException {
        int mode = in.readUnsignedByte();
        if (mode == 0) {
            int depth = in.readUnsignedByte();
            int n = Math.min(depth, DhWorldReadSetHook.MAX_READ_SET_COORDS);
            long[] arr = new long[n];
            for (int i = 0; i < n; i++) {
                arr[i] = DhWorldReadSetHook.packBlockPos(teX, teY - (i + 1), teZ);
            }
            return arr;
        }
        if (mode == 1) {
            int minDx = in.readByte();
            int minDy = in.readByte();
            int minDz = in.readByte();
            int maxDx = in.readByte();
            int maxDy = in.readByte();
            int maxDz = in.readByte();
            List<Long> list = new ArrayList<Long>();
            for (int dx = minDx; dx <= maxDx && list.size() < DhWorldReadSetHook.MAX_READ_SET_COORDS; dx++) {
                for (int dy = minDy; dy <= maxDy && list.size() < DhWorldReadSetHook.MAX_READ_SET_COORDS; dy++) {
                    for (int dz = minDz; dz <= maxDz && list.size() < DhWorldReadSetHook.MAX_READ_SET_COORDS; dz++) {
                        list.add(Long.valueOf(DhWorldReadSetHook.packBlockPos(teX + dx, teY + dy, teZ + dz)));
                    }
                }
            }
            long[] arr = new long[list.size()];
            for (int i = 0; i < arr.length; i++) {
                arr[i] = list.get(i).longValue();
            }
            return arr;
        }
        int n = Math.min(readVarInt(in), DhWorldReadSetHook.MAX_READ_SET_COORDS);
        long[] arr = new long[n];
        for (int i = 0; i < n; i++) {
            int dx = (mode == 2) ? in.readByte() : in.readInt();
            int dy = (mode == 2) ? in.readByte() : in.readInt();
            int dz = (mode == 2) ? in.readByte() : in.readInt();
            arr[i] = DhWorldReadSetHook.packBlockPos(teX + dx, teY + dy, teZ + dz);
        }
        return arr;
    }

    // ---- サーバーキャッシュ保存・読込 ----

    public static void saveServerAsync(final File targetFile, final ServerCacheData snapshot) {
        if (targetFile == null || snapshot == null) {
            return;
        }
        IO_EXECUTOR.submit(new Runnable() {
            @Override
            public void run() {
                try {
                    byte[] payload = encodeServerPayload(snapshot);
                    writeAtomicCompressed(targetFile, payload);
                } catch (Throwable t) {
                    CrossTie.LOGGER.warn("[CrossTie-DH-Cache] Failed to save server cache {}: {}", targetFile.getName(),
                            t.toString());
                }
            }
        });
    }

    public static ServerCacheData loadServer(File file) {
        ServerCacheData data = new ServerCacheData();
        if (file == null || !file.isFile()) {
            return data;
        }
        try {
            byte[] payload = readVerifiedCompressed(file);
            if (payload == null) {
                deleteQuietly(file);
                return data;
            }
            DataInputStream in = new DataInputStream(new ByteArrayInputStream(payload));
            if (in.readByte() != SECTION_SERVER) {
                deleteQuietly(file);
                return data;
            }
            String[] palette = readPalette(in);
            int chunkCount = readVarInt(in);
            for (int c = 0; c < chunkCount; c++) {
                int cx = in.readInt();
                int cz = in.readInt();
                int teCount = readVarInt(in);
                List<FarTeDescriptor> list = new ArrayList<FarTeDescriptor>(teCount);
                for (int i = 0; i < teCount; i++) {
                    byte kind = in.readByte();
                    int localXZ = in.readUnsignedByte();
                    int y = in.readUnsignedByte();
                    int x = (cx << 4) | ((localXZ >>> 4) & 0xF);
                    int z = (cz << 4) | (localXZ & 0xF);
                    int flags = in.readUnsignedByte();
                    String modelName = ((flags & 0x20) != 0) ? palette[readVarInt(in)] : "";
                    int meta = ((flags & 0x10) != 0) ? readVarInt(in) : 0;
                    float ox = 0.0F, oy = 0.0F, oz = 0.0F;
                    if ((flags & 0x01) != 0) {
                        ox = in.readFloat();
                        oy = in.readFloat();
                        oz = in.readFloat();
                    }
                    float yaw = ((flags & 0x02) != 0) ? in.readFloat() : 0.0F;
                    float pitch = 0.0F, roll = 0.0F;
                    if ((flags & 0x04) != 0) {
                        pitch = in.readFloat();
                        roll = in.readFloat();
                    }
                    float scale = ((flags & 0x08) != 0) ? in.readFloat() : 1.0F;
                    NBTTagCompound extraNbt = null;
                    if ((flags & 0x40) != 0) {
                        int nbtLen = readVarInt(in);
                        byte[] nbtBytes = new byte[nbtLen];
                        in.readFully(nbtBytes);
                        extraNbt = CompressedStreamTools.read(new DataInputStream(new ByteArrayInputStream(nbtBytes)));
                    }
                    list.add(new FarTeDescriptor(kind, x, y, z, meta, modelName, ox, oy, oz, yaw, pitch, roll, scale,
                            extraNbt));
                }
                long key = (((long) cx) << 32) | (cz & 0xFFFFFFFFL);
                data.chunks.put(Long.valueOf(key), list);
            }
            int rsCount = readVarInt(in);
            for (int r = 0; r < rsCount; r++) {
                int tx = in.readInt();
                int ty = in.readUnsignedByte();
                int tz = in.readInt();
                long[] coords = readReadSetRle(in, tx, ty, tz);
                if (coords.length > 0) {
                    data.readSets.put(Long.valueOf(DhWorldReadSetHook.packBlockPos(tx, ty, tz)), coords);
                }
            }
        } catch (Throwable t) {
            deleteQuietly(file);
            return new ServerCacheData();
        }
        return data;
    }

    private static byte[] encodeServerPayload(ServerCacheData data) throws IOException {
        StringPaletteWriter palette = new StringPaletteWriter();
        ByteArrayOutputStream bodyBaos = new ByteArrayOutputStream(4096);
        DataOutputStream body = new DataOutputStream(bodyBaos);

        // 非空チャンクのみ書き出し
        List<Map.Entry<Long, List<FarTeDescriptor>>> nonEmpty = new ArrayList<Map.Entry<Long, List<FarTeDescriptor>>>();
        for (Map.Entry<Long, List<FarTeDescriptor>> e : data.chunks.entrySet()) {
            if (e.getValue() != null && !e.getValue().isEmpty()) {
                nonEmpty.add(e);
            }
        }
        writeVarInt(body, nonEmpty.size());
        for (Map.Entry<Long, List<FarTeDescriptor>> e : nonEmpty) {
            long key = e.getKey().longValue();
            int cx = (int) (key >> 32);
            int cz = (int) key;
            body.writeInt(cx);
            body.writeInt(cz);
            List<FarTeDescriptor> list = e.getValue();
            writeVarInt(body, list.size());
            for (int i = 0; i < list.size(); i++) {
                FarTeDescriptor d = list.get(i);
                body.writeByte(d.kind);
                body.writeByte(((d.x & 0xF) << 4) | (d.z & 0xF));
                body.writeByte(d.y & 0xFF);
                int flags = 0;
                if (d.offsetX != 0.0F || d.offsetY != 0.0F || d.offsetZ != 0.0F)
                    flags |= 0x01;
                if (d.yaw != 0.0F)
                    flags |= 0x02;
                if (d.pitch != 0.0F || d.roll != 0.0F)
                    flags |= 0x04;
                if (d.scale != 1.0F && d.scale > 0.0F)
                    flags |= 0x08;
                if (d.meta != 0)
                    flags |= 0x10;
                if (d.modelName != null && !d.modelName.isEmpty())
                    flags |= 0x20;
                if (d.railNbt != null)
                    flags |= 0x40;
                body.writeByte(flags);
                if ((flags & 0x20) != 0)
                    writeVarInt(body, palette.intern(d.modelName));
                if ((flags & 0x10) != 0)
                    writeVarInt(body, d.meta);
                if ((flags & 0x01) != 0) {
                    body.writeFloat(d.offsetX);
                    body.writeFloat(d.offsetY);
                    body.writeFloat(d.offsetZ);
                }
                if ((flags & 0x02) != 0)
                    body.writeFloat(d.yaw);
                if ((flags & 0x04) != 0) {
                    body.writeFloat(d.pitch);
                    body.writeFloat(d.roll);
                }
                if ((flags & 0x08) != 0)
                    body.writeFloat(d.scale);
                if ((flags & 0x40) != 0) {
                    ByteArrayOutputStream nbtOut = new ByteArrayOutputStream();
                    CompressedStreamTools.write(d.railNbt, new DataOutputStream(nbtOut));
                    byte[] nb = nbtOut.toByteArray();
                    writeVarInt(body, nb.length);
                    body.write(nb);
                }
            }
        }

        writeVarInt(body, data.readSets.size());
        for (Map.Entry<Long, long[]> e : data.readSets.entrySet()) {
            long tePos = e.getKey().longValue();
            int tx = DhWorldReadSetHook.unpackX(tePos);
            int ty = DhWorldReadSetHook.unpackY(tePos);
            int tz = DhWorldReadSetHook.unpackZ(tePos);
            body.writeInt(tx);
            body.writeByte(ty & 0xFF);
            body.writeInt(tz);
            writeReadSetRle(body, tx, ty, tz, e.getValue());
        }
        body.flush();

        ByteArrayOutputStream finalBaos = new ByteArrayOutputStream(bodyBaos.size() + 256);
        DataOutputStream out = new DataOutputStream(finalBaos);
        out.writeByte(SECTION_SERVER);
        writePalette(out, palette.list);
        out.write(bodyBaos.toByteArray());
        out.flush();
        return finalBaos.toByteArray();
    }

    // ---- クライアントキャッシュ保存・読込 ----

    public static void saveClientAsync(final File targetFile, final Map<Long, ClientTeSnapshotEntry> snapshotCopy) {
        if (targetFile == null || snapshotCopy == null) {
            return;
        }
        IO_EXECUTOR.submit(new Runnable() {
            @Override
            public void run() {
                try {
                    byte[] payload = encodeClientPayload(snapshotCopy);
                    writeAtomicCompressed(targetFile, payload);
                } catch (Throwable t) {
                    CrossTie.LOGGER.warn("[CrossTie-DH-Cache] Failed to save client cache {}: {}", targetFile.getName(),
                            t.toString());
                }
            }
        });
    }

    public static Map<Long, ClientTeSnapshotEntry> loadClient(File file) {
        Map<Long, ClientTeSnapshotEntry> result = new LinkedHashMap<Long, ClientTeSnapshotEntry>();
        if (file == null || !file.isFile()) {
            return result;
        }
        int today = currentEpochDay();
        try {
            byte[] payload = readVerifiedCompressed(file);
            if (payload == null) {
                deleteQuietly(file);
                return result;
            }
            DataInputStream in = new DataInputStream(new ByteArrayInputStream(payload));
            if (in.readByte() != SECTION_CLIENT) {
                deleteQuietly(file);
                return result;
            }
            String[] palette = readPalette(in);
            int count = Math.min(readVarInt(in), CLIENT_MAX_ENTRIES);
            for (int i = 0; i < count; i++) {
                int tx = in.readInt();
                int ty = in.readUnsignedByte();
                int tz = in.readInt();
                int lastDay = in.readUnsignedShort();
                long[] readSet = readReadSetRle(in, tx, ty, tz);
                int snapCount = readVarInt(in);
                List<BlockSnapshot> snaps = new ArrayList<BlockSnapshot>(snapCount);
                for (int s = 0; s < snapCount; s++) {
                    int bx = in.readInt();
                    int by = in.readUnsignedByte();
                    int bz = in.readInt();
                    String bName = palette[readVarInt(in)];
                    int meta = readVarInt(in);
                    byte teKind = in.readByte();
                    String cmd = (teKind == DhWorldReadSetHook.TE_KIND_COMMAND_BLOCK) ? palette[readVarInt(in)] : "";
                    boolean act = (teKind == DhWorldReadSetHook.TE_KIND_INSULATOR) && in.readBoolean();
                    int wSig = (teKind == DhWorldReadSetHook.TE_KIND_INSULATOR) ? readVarInt(in) : 0;
                    snaps.add(new BlockSnapshot(bx, by, bz, bName, meta, teKind, cmd, act, wSig));
                }
                // TTL 30 日超過エントリは読み込み時に自動破棄
                if (today - lastDay <= CLIENT_TTL_DAYS) {
                    result.put(Long.valueOf(DhWorldReadSetHook.packBlockPos(tx, ty, tz)),
                            new ClientTeSnapshotEntry(lastDay, readSet, snaps));
                }
            }
        } catch (Throwable t) {
            deleteQuietly(file);
            return new LinkedHashMap<Long, ClientTeSnapshotEntry>();
        }
        return result;
    }

    @SuppressWarnings("null")
    private static byte[] encodeClientPayload(Map<Long, ClientTeSnapshotEntry> entries) throws IOException {
        int today = currentEpochDay();
        StringPaletteWriter palette = new StringPaletteWriter();
        ByteArrayOutputStream bodyBaos = new ByteArrayOutputStream(4096);
        DataOutputStream body = new DataOutputStream(bodyBaos);

        List<Map.Entry<Long, ClientTeSnapshotEntry>> valid = new ArrayList<Map.Entry<Long, ClientTeSnapshotEntry>>();
        for (Map.Entry<Long, ClientTeSnapshotEntry> e : entries.entrySet()) {
            ClientTeSnapshotEntry val = e.getValue();
            if (val != null && (today - val.lastSeenDay) <= CLIENT_TTL_DAYS) {
                valid.add(e);
                if (valid.size() >= CLIENT_MAX_ENTRIES) {
                    break;
                }
            }
        }
        writeVarInt(body, valid.size());
        for (Map.Entry<Long, ClientTeSnapshotEntry> e : valid) {
            long tePos = e.getKey().longValue();
            int tx = DhWorldReadSetHook.unpackX(tePos);
            int ty = DhWorldReadSetHook.unpackY(tePos);
            int tz = DhWorldReadSetHook.unpackZ(tePos);
            ClientTeSnapshotEntry val = e.getValue();
            body.writeInt(tx);
            body.writeByte(ty & 0xFF);
            body.writeInt(tz);
            body.writeShort(val.lastSeenDay & 0xFFFF);
            writeReadSetRle(body, tx, ty, tz, val.readSet);
            List<BlockSnapshot> snaps = val.snapshots;
            int sc = (snaps != null) ? snaps.size() : 0;
            writeVarInt(body, sc);
            for (int s = 0; s < sc; s++) {
                BlockSnapshot bs = snaps.get(s);
                body.writeInt(bs.x);
                body.writeByte(bs.y & 0xFF);
                body.writeInt(bs.z);
                writeVarInt(body, palette.intern(bs.blockName));
                writeVarInt(body, bs.meta);
                body.writeByte(bs.teKind);
                if (bs.teKind == DhWorldReadSetHook.TE_KIND_COMMAND_BLOCK) {
                    writeVarInt(body, palette.intern(bs.commandText));
                } else if (bs.teKind == DhWorldReadSetHook.TE_KIND_INSULATOR) {
                    body.writeBoolean(bs.activated);
                    writeVarInt(body, bs.wiringSignal);
                }
            }
        }
        body.flush();

        ByteArrayOutputStream finalBaos = new ByteArrayOutputStream(bodyBaos.size() + 256);
        DataOutputStream out = new DataOutputStream(finalBaos);
        out.writeByte(SECTION_CLIENT);
        writePalette(out, palette.list);
        out.write(bodyBaos.toByteArray());
        out.flush();
        return finalBaos.toByteArray();
    }

    // ---- 共通低レベル IO ----

    private static void writePalette(DataOutputStream out, List<String> palette) throws IOException {
        writeVarInt(out, palette.size());
        for (int i = 0; i < palette.size(); i++) {
            out.writeUTF(palette.get(i));
        }
    }

    private static String[] readPalette(DataInputStream in) throws IOException {
        int size = readVarInt(in);
        String[] arr = new String[size];
        for (int i = 0; i < size; i++) {
            arr[i] = in.readUTF();
        }
        return arr;
    }

    private static void writeAtomicCompressed(File target, byte[] payload) throws IOException {
        File parent = target.getParentFile();
        if (parent != null && !parent.exists()) {
            parent.mkdirs();
        }
        CRC32 crc = new CRC32();
        crc.update(payload);
        File tmp = new File(parent, target.getName() + ".tmp");
        try (DataOutputStream out = new DataOutputStream(new BufferedOutputStream(new FileOutputStream(tmp)))) {
            out.writeInt(MAGIC);
            out.writeByte(VERSION);
            out.writeInt((int) crc.getValue());
            try (GZIPOutputStream gz = new GZIPOutputStream(out)) {
                gz.write(payload);
            }
        }
        try {
            Files.move(tmp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING,
                    StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException e) {
            Files.move(tmp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING);
        }
    }

    private static byte[] readVerifiedCompressed(File file) throws IOException {
        try (DataInputStream in = new DataInputStream(new BufferedInputStream(new FileInputStream(file)))) {
            if (in.readInt() != MAGIC)
                return null;
            if (in.readByte() != VERSION)
                return null;
            int expectedCrc = in.readInt();
            ByteArrayOutputStream baos = new ByteArrayOutputStream(4096);
            byte[] buf = new byte[4096];
            try (GZIPInputStream gz = new GZIPInputStream(in)) {
                int len;
                while ((len = gz.read(buf)) > 0) {
                    baos.write(buf, 0, len);
                }
            }
            byte[] payload = baos.toByteArray();
            CRC32 crc = new CRC32();
            crc.update(payload);
            if ((int) crc.getValue() != expectedCrc) {
                return null;
            }
            return payload;
        }
    }

    private static void deleteQuietly(File file) {
        try {
            if (file != null && file.exists()) {
                file.delete();
            }
        } catch (Throwable ignored) {
        }
    }
}
