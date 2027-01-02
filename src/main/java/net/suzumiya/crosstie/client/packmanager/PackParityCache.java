package net.suzumiya.crosstie.client.packmanager;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import net.suzumiya.crosstie.packmanager.PackManifestEntry;
import net.suzumiya.crosstie.version.PackVersionComparator;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * D-9: マルチプレイ時のサーバー側導入パック一覧キャッシュ＆クライアント⇔サーバー整合照合エンジン。
 */
@SideOnly(Side.CLIENT)
public final class PackParityCache {

    private static volatile List<PackManifestEntry> serverEntries = Collections.emptyList();
    private static volatile boolean receivedFromServer = false;
    private static volatile long lastReceivedMs = 0L;

    // 分割チャンク受信用バッファ
    private static int activeTransferId = -1;
    private static byte[][] chunks = null;
    private static int receivedChunkCount = 0;

    private PackParityCache() {
    }

    public static void clear() {
        serverEntries = Collections.emptyList();
        receivedFromServer = false;
        lastReceivedMs = 0L;
        activeTransferId = -1;
        chunks = null;
        receivedChunkCount = 0;
    }

    public static boolean hasServerData() {
        return receivedFromServer;
    }

    public static List<PackManifestEntry> getServerEntries() {
        return serverEntries;
    }

    public static long getLastReceivedMs() {
        return lastReceivedMs;
    }

    public static synchronized byte[] appendChunk(int transferId, int chunkIndex, int totalChunks, byte[] payload) {
        if (totalChunks <= 0 || totalChunks > 64 || chunkIndex < 0 || chunkIndex >= totalChunks || payload == null) {
            return null;
        }
        if (transferId != activeTransferId || chunks == null || chunks.length != totalChunks) {
            activeTransferId = transferId;
            chunks = new byte[totalChunks][];
            receivedChunkCount = 0;
        }
        if (chunks[chunkIndex] == null) {
            receivedChunkCount++;
        }
        chunks[chunkIndex] = payload;
        if (receivedChunkCount < totalChunks) {
            return null;
        }
        int totalLen = 0;
        for (int i = 0; i < totalChunks; i++) {
            if (chunks[i] == null) {
                return null;
            }
            totalLen += chunks[i].length;
        }
        byte[] merged = new byte[totalLen];
        int pos = 0;
        for (int i = 0; i < totalChunks; i++) {
            System.arraycopy(chunks[i], 0, merged, pos, chunks[i].length);
            pos += chunks[i].length;
        }
        chunks = null;
        receivedChunkCount = 0;
        return merged;
    }

    public static void updateServerEntries(List<PackManifestEntry> list) {
        serverEntries = list != null ? Collections.unmodifiableList(list) : Collections.emptyList();
        receivedFromServer = true;
        lastReceivedMs = System.currentTimeMillis();
    }

    /**
     * クライアント一覧とサーバー一覧を突き合わせ、双方の {@code parityStatus} を更新し、
     * 整合不一致一覧（クライアントのみ・サーバーのみ・Ver不一致）を返す。
     */
    public static List<PackManifestEntry> computeParity(List<PackManifestEntry> localList) {
        if (!receivedFromServer) {
            for (int i = 0; i < localList.size(); i++) {
                localList.get(i).parityStatus = PackManifestEntry.ParityStatus.NONE;
            }
            return Collections.emptyList();
        }

        List<PackManifestEntry> srvList = serverEntries;
        Map<String, PackManifestEntry> srvById = new HashMap<String, PackManifestEntry>();
        Map<String, PackManifestEntry> srvByBase = new HashMap<String, PackManifestEntry>();
        for (int i = 0; i < srvList.size(); i++) {
            PackManifestEntry s = srvList.get(i);
            s.parityStatus = PackManifestEntry.ParityStatus.SERVER_ONLY;
            s.peerVersion = "";
            s.peerFileName = "";
            if (s.hasManifest) {
                srvById.put(s.packId.toLowerCase(Locale.ROOT), s);
            }
            srvByBase.put(s.baseName.toLowerCase(Locale.ROOT), s);
        }

        List<PackManifestEntry> mismatches = new ArrayList<PackManifestEntry>();

        for (int i = 0; i < localList.size(); i++) {
            PackManifestEntry c = localList.get(i);
            c.peerVersion = "";
            c.peerFileName = "";
            c.peerDownloadUrl = "";

            PackManifestEntry matched = null;
            if (c.hasManifest) {
                matched = srvById.get(c.packId.toLowerCase(Locale.ROOT));
            }
            if (matched == null) {
                matched = srvByBase.get(c.baseName.toLowerCase(Locale.ROOT));
            }

            if (matched == null) {
                c.parityStatus = PackManifestEntry.ParityStatus.CLIENT_ONLY;
                mismatches.add(c);
                continue;
            }

            boolean same;
            if (c.hasManifest && matched.hasManifest && !c.localVersion.isEmpty() && !matched.localVersion.isEmpty()) {
                same = PackVersionComparator.compare(c.localVersion, matched.localVersion) == 0;
            } else {
                // 未対応パックはファイル名一致かつサイズ一致で同一とみなす
                same = c.fileName.equalsIgnoreCase(matched.fileName) && c.fileSizeBytes == matched.fileSizeBytes;
            }

            c.peerVersion = matched.localVersion;
            c.peerFileName = matched.fileName;
            c.peerDownloadUrl = matched.getEffectiveDownloadUrl();
            matched.peerVersion = c.localVersion;
            matched.peerFileName = c.fileName;

            if (same) {
                c.parityStatus = PackManifestEntry.ParityStatus.MATCH;
                matched.parityStatus = PackManifestEntry.ParityStatus.MATCH;
            } else {
                c.parityStatus = PackManifestEntry.ParityStatus.VERSION_MISMATCH;
                matched.parityStatus = PackManifestEntry.ParityStatus.VERSION_MISMATCH;
                mismatches.add(c);
            }
        }

        for (int i = 0; i < srvList.size(); i++) {
            PackManifestEntry s = srvList.get(i);
            if (s.parityStatus == PackManifestEntry.ParityStatus.SERVER_ONLY) {
                mismatches.add(s);
            }
        }
        return mismatches;
    }
}
