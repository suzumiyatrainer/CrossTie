package net.suzumiya.crosstie.mixins.ngtlib;

import jp.ngt.ngtlib.io.NGTFileLoader;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Overwrite;
import org.spongepowered.asm.mixin.Shadow;

import java.io.BufferedInputStream;
import java.io.File;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.util.Enumeration;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * P2-L5: {@link NGTFileLoader#getStreamFromArchive} が {@link ZipFile} をクローズせず返し続けていた
 * ファイルディスクリプタ＆ネイティブメモリリークを修正し、{@code zip.getEntry()} による O(1) 探索を優先する。
 * 共通クラスのみ使用（専用サーバー非破綻）。
 */
@Mixin(value = NGTFileLoader.class, remap = false)
public abstract class NGTFileLoaderArchiveCacheMixin {

    @Shadow
    public static String getArchivePath(String absPath, String suffix) {
        return null;
    }

    @Shadow
    public static ZipFile getArchive(File file, String encoding) throws IOException {
        return null;
    }

    /**
     * P3-5: {@code isExeptFolder} 内の毎フォルダ {@code Arrays.stream(EXCEPT_WORD)} を廃止。
     * @author CrossTie
     * @reason 大量フォルダ型モデルパックスキャン時の Stream アロケーションを排除する。
     */
    @Overwrite
    private static boolean isExeptFolder(File folder) {
        if (folder == null) {
            return false;
        }
        String absPath = folder.getAbsolutePath();
        if (absPath.contains("sounds")) {
            return false;
        }
        String name = folder.getName();
        return "lang".equals(name) || "block".equals(name) || "item".equals(name) || "gui".equals(name);
    }

    /**
     * @author CrossTie
     * @reason ZipEntry の O(1) 解決＋close() 時に ZipFile も確実にクローズして FD リークを根治する。
     */
    @Overwrite
    public static InputStream getStreamFromArchive(File file, String suffix) throws IOException {
        String absPath = file.getAbsolutePath();
        String zipPath = getArchivePath(absPath, suffix);
        final ZipFile zip = getArchive(new File(zipPath), "");
        if (zip == null) {
            throw new FileNotFoundException("On get stream (archive null) : " + file.getName());
        }

        try {
            // 1. 相対パスが構築できる場合は zip.getEntry() で O(1) 取得を試みる
            if (absPath.length() > zipPath.length() + 1) {
                String rel = absPath.substring(zipPath.length() + 1).replace('\\', '/');
                ZipEntry direct = zip.getEntry(rel);
                if (direct != null && !direct.isDirectory()) {
                    return new ZipClosingBufferedInputStream(zip.getInputStream(direct), zip);
                }
            }

            // 2. フォールバック：ファイル名一致で線形探索（new File を生成せず高速比較）
            String targetName = file.getName();
            Enumeration<? extends ZipEntry> enu = zip.entries();
            while (enu.hasMoreElements()) {
                ZipEntry ze = enu.nextElement();
                if (!ze.isDirectory()) {
                    String zeName = ze.getName();
                    int slash = Math.max(zeName.lastIndexOf('/'), zeName.lastIndexOf('\\'));
                    String baseName = (slash >= 0) ? zeName.substring(slash + 1) : zeName;
                    if (targetName.equals(baseName)) {
                        return new ZipClosingBufferedInputStream(zip.getInputStream(ze), zip);
                    }
                }
            }
        } catch (IOException e) {
            try {
                zip.close();
            } catch (IOException ignored) {
            }
            throw e;
        }

        zip.close();
        throw new FileNotFoundException("On get stream : " + file.getName());
    }

    private static final class ZipClosingBufferedInputStream extends BufferedInputStream {
        private final ZipFile ownerZip;
        private boolean closed = false;

        ZipClosingBufferedInputStream(InputStream in, ZipFile ownerZip) {
            super(in);
            this.ownerZip = ownerZip;
        }

        @Override
        public void close() throws IOException {
            if (this.closed) {
                return;
            }
            this.closed = true;
            IOException first = null;
            try {
                super.close();
            } catch (IOException e) {
                first = e;
            }
            try {
                this.ownerZip.close();
            } catch (IOException e) {
                if (first == null) {
                    first = e;
                }
            }
            if (first != null) {
                throw first;
            }
        }
    }
}
