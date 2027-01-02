package net.suzumiya.crosstie.client.packmanager;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import net.suzumiya.crosstie.CrossTie;
import net.suzumiya.crosstie.diagnostics.PackDiagnosticsScanner;
import net.suzumiya.crosstie.packmanager.PackManifestEntry;

import java.awt.Desktop;
import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * D-9: モデルパックのローカルファイル操作（無効化 / 有効化 / 削除 / フォルダ表示）および Windows
 * ファイルロック時の次回起動自動消化キュー（{@code config/CrossTie/packmanager_pending_ops.tsv}）管理。
 */
@SideOnly(Side.CLIENT)
public final class PackFileOperations {

    public enum OpStatus {
        DONE, PENDING_RESTART, CONFLICT, FAILED
    }

    public static final class OpResult {
        public final OpStatus status;
        public final boolean usedTrash;
        public final String detail;

        public OpResult(OpStatus status, boolean usedTrash, String detail) {
            this.status = status;
            this.usedTrash = usedTrash;
            this.detail = detail != null ? detail : "";
        }
    }

    public static final String PENDING_FILE_REL = "config/CrossTie/packmanager_pending_ops.tsv";

    private static final Map<String, String> PENDING_BY_SRC = new LinkedHashMap<String, String>();
    private static boolean pendingLoaded = false;
    private static boolean shutdownHookRegistered = false;
    private static Boolean cachedTrashSupported = null;

    private PackFileOperations() {
    }

    public static synchronized boolean isTrashSupported() {
        if (cachedTrashSupported != null) {
            return cachedTrashSupported.booleanValue();
        }
        boolean ok = false;
        try {
            if (Desktop.isDesktopSupported()) {
                Desktop desktop = Desktop.getDesktop();
                Class<?> actionClass = Desktop.Action.class;
                @SuppressWarnings("unchecked")
                Object moveToTrashAction = Enum.valueOf(actionClass.asSubclass(Enum.class), "MOVE_TO_TRASH");
                Method isSupported = Desktop.class.getMethod("isSupported", Desktop.Action.class);
                Object res = isSupported.invoke(desktop, moveToTrashAction);
                ok = Boolean.TRUE.equals(res);
            }
        } catch (Throwable ignored) {
            ok = false;
        }
        cachedTrashSupported = Boolean.valueOf(ok);
        return ok;
    }

    public static synchronized String getPendingOp(File file) {
        if (file == null) {
            return null;
        }
        ensurePendingLoaded();
        return PENDING_BY_SRC.get(normalizeKey(file));
    }

    public static synchronized OpResult disablePack(PackManifestEntry entry) {
        if (entry == null || entry.sourceFile == null || !entry.sourceFile.exists() || entry.disabled) {
            return new OpResult(OpStatus.FAILED, false, "Target not found");
        }
        File src = entry.sourceFile;
        File dst;
        if (entry.isDirectory) {
            File gameRoot = PackDiagnosticsScanner.resolveGameRootDirectory();
            File disabledRoot = new File(new File(gameRoot, "CrossTie"), "disabled_packs");
            dst = new File(disabledRoot, entry.relativePath);
        } else {
            dst = new File(src.getParentFile(), src.getName() + ".disabled");
        }

        if (dst.exists()) {
            return new OpResult(OpStatus.CONFLICT, false, dst.getName());
        }
        if (tryMove(src, dst)) {
            removePending(src);
            return new OpResult(OpStatus.DONE, false, dst.getName());
        }
        enqueuePending("DISABLE", src, dst);
        return new OpResult(OpStatus.PENDING_RESTART, false, dst.getName());
    }

    public static synchronized OpResult enablePack(PackManifestEntry entry) {
        if (entry == null || entry.sourceFile == null || !entry.sourceFile.exists() || !entry.disabled) {
            return new OpResult(OpStatus.FAILED, false, "Target not found");
        }
        File src = entry.sourceFile;
        File dst;
        if (entry.isDirectory) {
            File gameRoot = PackDiagnosticsScanner.resolveGameRootDirectory();
            File modsRoot = new File(gameRoot, "mods");
            dst = new File(modsRoot, entry.relativePath);
        } else {
            String name = src.getName();
            if (!name.toLowerCase(Locale.ROOT).endsWith(".disabled")) {
                return new OpResult(OpStatus.FAILED, false, name);
            }
            dst = new File(src.getParentFile(), name.substring(0, name.length() - 9));
        }

        if (dst.exists()) {
            return new OpResult(OpStatus.CONFLICT, false, dst.getName());
        }
        if (tryMove(src, dst)) {
            removePending(src);
            return new OpResult(OpStatus.DONE, false, dst.getName());
        }
        enqueuePending("ENABLE", src, dst);
        return new OpResult(OpStatus.PENDING_RESTART, false, dst.getName());
    }

    public static synchronized OpResult deletePack(PackManifestEntry entry) {
        if (entry == null || entry.sourceFile == null || !entry.sourceFile.exists()) {
            return new OpResult(OpStatus.FAILED, false, "Target not found");
        }
        File src = entry.sourceFile;
        if (isTrashSupported() && tryMoveToTrash(src)) {
            removePending(src);
            return new OpResult(OpStatus.DONE, true, src.getName());
        }
        if (tryDeleteRecursive(src)) {
            removePending(src);
            return new OpResult(OpStatus.DONE, false, src.getName());
        }
        enqueuePending("DELETE", src, null);
        return new OpResult(OpStatus.PENDING_RESTART, false, src.getName());
    }

    public static void revealInFileManager(File file) {
        if (file == null || !file.exists()) {
            return;
        }
        try {
            String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
            if (os.contains("win")) {
                new ProcessBuilder("explorer.exe", "/select,", file.getAbsolutePath()).start();
                return;
            }
            File parent = file.getParentFile();
            if (parent != null && parent.isDirectory() && Desktop.isDesktopSupported()) {
                Desktop.getDesktop().open(parent);
            }
        } catch (Throwable t) {
            CrossTie.LOGGER.warn("[CrossTie-PackManager] Failed to reveal file: {}", file.getAbsolutePath(), t);
        }
    }

    private static boolean tryMove(File src, File dst) {
        try {
            File parent = dst.getParentFile();
            if (parent != null && !parent.exists()) {
                parent.mkdirs();
            }
            Files.move(src.toPath(), dst.toPath());
            return !src.exists() && dst.exists();
        } catch (Throwable t) {
            return false;
        }
    }

    private static boolean tryMoveToTrash(File file) {
        try {
            Method moveToTrash = Desktop.class.getMethod("moveToTrash", File.class);
            Object res = moveToTrash.invoke(Desktop.getDesktop(), file);
            return Boolean.TRUE.equals(res) && !file.exists();
        } catch (Throwable t) {
            return false;
        }
    }

    private static boolean tryDeleteRecursive(File target) {
        if (target == null || !target.exists()) {
            return true;
        }
        if (target.isDirectory()) {
            File[] children = target.listFiles();
            if (children != null) {
                for (int i = 0; i < children.length; i++) {
                    if (!tryDeleteRecursive(children[i])) {
                        return false;
                    }
                }
            }
        }
        try {
            Path p = target.toPath();
            Files.deleteIfExists(p);
            return !target.exists();
        } catch (Throwable t) {
            return false;
        }
    }

    private static File getPendingFile() {
        File gameRoot = PackDiagnosticsScanner.resolveGameRootDirectory();
        return new File(gameRoot, PENDING_FILE_REL);
    }

    private static void ensurePendingLoaded() {
        if (pendingLoaded) {
            return;
        }
        pendingLoaded = true;
        File f = getPendingFile();
        if (!f.isFile()) {
            return;
        }
        BufferedReader br = null;
        try {
            br = new BufferedReader(new InputStreamReader(new FileInputStream(f), StandardCharsets.UTF_8));
            String line;
            while ((line = br.readLine()) != null) {
                String[] parts = line.split("\t", -1);
                if (parts.length >= 2 && !parts[0].isEmpty() && !parts[1].isEmpty()) {
                    File src = new File(parts[1]);
                    if (src.exists()) {
                        PENDING_BY_SRC.put(normalizeKey(src), parts[0]);
                    }
                }
            }
        } catch (Throwable ignored) {
        } finally {
            if (br != null) {
                try {
                    br.close();
                } catch (IOException ignored) {
                }
            }
        }
    }

    private static void enqueuePending(String op, File src, File dst) {
        ensurePendingLoaded();
        PENDING_BY_SRC.put(normalizeKey(src), op);
        List<String> lines = readRawPendingLines();
        String key = normalizeKey(src);
        List<String> updated = new ArrayList<String>(lines.size() + 1);
        for (int i = 0; i < lines.size(); i++) {
            String[] parts = lines.get(i).split("\t", -1);
            if (parts.length >= 2 && normalizeKey(new File(parts[1])).equals(key)) {
                continue;
            }
            updated.add(lines.get(i));
        }
        updated.add(op + "\t" + src.getAbsolutePath() + "\t" + (dst != null ? dst.getAbsolutePath() : ""));
        writeRawPendingLines(updated);
        registerShutdownHookOnce();
    }

    private static void removePending(File src) {
        ensurePendingLoaded();
        String key = normalizeKey(src);
        if (PENDING_BY_SRC.remove(key) == null) {
            return;
        }
        List<String> lines = readRawPendingLines();
        List<String> updated = new ArrayList<String>(lines.size());
        for (int i = 0; i < lines.size(); i++) {
            String[] parts = lines.get(i).split("\t", -1);
            if (parts.length >= 2 && normalizeKey(new File(parts[1])).equals(key)) {
                continue;
            }
            updated.add(lines.get(i));
        }
        writeRawPendingLines(updated);
    }

    private static List<String> readRawPendingLines() {
        List<String> out = new ArrayList<String>();
        File f = getPendingFile();
        if (!f.isFile()) {
            return out;
        }
        BufferedReader br = null;
        try {
            br = new BufferedReader(new InputStreamReader(new FileInputStream(f), StandardCharsets.UTF_8));
            String line;
            while ((line = br.readLine()) != null) {
                if (!line.trim().isEmpty()) {
                    out.add(line);
                }
            }
        } catch (Throwable ignored) {
        } finally {
            if (br != null) {
                try {
                    br.close();
                } catch (IOException ignored) {
                }
            }
        }
        return out;
    }

    private static void writeRawPendingLines(List<String> lines) {
        File f = getPendingFile();
        if (lines.isEmpty()) {
            if (f.exists()) {
                f.delete();
            }
            return;
        }
        File parent = f.getParentFile();
        if (parent != null && !parent.exists()) {
            parent.mkdirs();
        }
        BufferedWriter bw = null;
        try {
            bw = new BufferedWriter(new OutputStreamWriter(new FileOutputStream(f), StandardCharsets.UTF_8));
            for (int i = 0; i < lines.size(); i++) {
                bw.write(lines.get(i));
                bw.newLine();
            }
        } catch (Throwable t) {
            CrossTie.LOGGER.warn("[CrossTie-PackManager] Failed to write pending ops", t);
        } finally {
            if (bw != null) {
                try {
                    bw.close();
                } catch (IOException ignored) {
                }
            }
        }
    }

    private static void registerShutdownHookOnce() {
        if (shutdownHookRegistered) {
            return;
        }
        shutdownHookRegistered = true;
        try {
            Runtime.getRuntime().addShutdownHook(new Thread(new Runnable() {
                @Override
                public void run() {
                    processPendingFileQuietly(getPendingFile());
                }
            }, "CrossTie-PackPendingOps"));
        } catch (Throwable ignored) {
        }
    }

    private static void processPendingFileQuietly(File pendingFile) {
        if (pendingFile == null || !pendingFile.isFile()) {
            return;
        }
        List<String> remaining = new ArrayList<String>();
        BufferedReader br = null;
        try {
            br = new BufferedReader(new InputStreamReader(new FileInputStream(pendingFile), StandardCharsets.UTF_8));
            String line;
            while ((line = br.readLine()) != null) {
                String[] parts = line.split("\t", -1);
                if (parts.length < 2) {
                    continue;
                }
                String op = parts[0];
                File src = new File(parts[1]);
                File dst = (parts.length >= 3 && !parts[2].isEmpty()) ? new File(parts[2]) : null;
                if (!src.exists()) {
                    continue;
                }
                boolean ok = false;
                if ("DELETE".equals(op)) {
                    ok = (isTrashSupported() && tryMoveToTrash(src)) || tryDeleteRecursive(src);
                } else if (("DISABLE".equals(op) || "ENABLE".equals(op)) && dst != null && !dst.exists()) {
                    ok = tryMove(src, dst);
                }
                if (!ok) {
                    remaining.add(line);
                }
            }
        } catch (Throwable ignored) {
        } finally {
            if (br != null) {
                try {
                    br.close();
                } catch (IOException ignored) {
                }
            }
        }
        writeRawPendingLines(remaining);
    }

    private static String normalizeKey(File f) {
        try {
            return f.getCanonicalPath().toLowerCase(Locale.ROOT);
        } catch (IOException e) {
            return f.getAbsolutePath().toLowerCase(Locale.ROOT);
        }
    }
}
