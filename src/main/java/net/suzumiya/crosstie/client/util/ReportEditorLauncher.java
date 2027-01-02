package net.suzumiya.crosstie.client.util;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import net.suzumiya.crosstie.CrossTie;

import java.awt.Desktop;
import java.awt.GraphicsEnvironment;
import java.io.File;
import java.util.Locale;

/**
 * 診断レポートファイルをシステム上のテキストエディタで開く共通ランチャー（D-1 / D-5 共用）。
 * VSCode がインストールされている場合は最優先で VSCode を起動し、無ければシステム既定のエディタへフォールバックする。
 */
@SideOnly(Side.CLIENT)
public final class ReportEditorLauncher {

    private ReportEditorLauncher() {
    }

    /**
     * 別スレッド（デーモン）でレポートを開く（チャットクリック時など通常実行用）。
     */
    public static void openAsync(final File file) {
        if (file == null || !file.isFile()) {
            return;
        }
        Thread opener = new Thread(new Runnable() {
            @Override
            public void run() {
                openWithVsCodeOrDefault(file);
            }
        }, "CrossTie-ReportOpener");
        opener.setDaemon(true);
        opener.start();
    }

    /**
     * 現在スレッドから直接プロセス起動を発行する（クラッシュ終了直前の自動オープン用）。
     */
    public static void openWithVsCodeOrDefault(File file) {
        if (file == null || !file.isFile()) {
            return;
        }
        if (GraphicsEnvironment.isHeadless()) {
            return;
        }

        String absPath = file.getAbsolutePath();
        String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        boolean isWindows = os.contains("win");
        boolean isMac = os.contains("mac");

        // 1. VSCode を最優先で検索・起動
        String vsCodeExe = findVsCodeExecutable(isWindows, isMac);
        if (vsCodeExe != null) {
            try {
                ProcessBuilder pb;
                if (isWindows && vsCodeExe.toLowerCase(Locale.ROOT).endsWith(".cmd")) {
                    pb = new ProcessBuilder("cmd", "/c", vsCodeExe, absPath);
                } else {
                    pb = new ProcessBuilder(vsCodeExe, absPath);
                }
                pb.start();
                return;
            } catch (Throwable t) {
                CrossTie.LOGGER.warn("Failed to launch VSCode, falling back to default editor", t);
            }
        }

        // 2. フォールバック: システムデフォルトのテキストエディタ
        try {
            if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.OPEN)) {
                Desktop.getDesktop().open(file);
                return;
            }
        } catch (Throwable t) {
            CrossTie.LOGGER.warn("Desktop.open failed, trying OS shell fallback", t);
        }

        try {
            if (isWindows) {
                new ProcessBuilder("cmd", "/c", "start", "", absPath).start();
            } else if (isMac) {
                new ProcessBuilder("open", absPath).start();
            } else {
                new ProcessBuilder("xdg-open", absPath).start();
            }
        } catch (Throwable t) {
            CrossTie.LOGGER.warn("Failed to open crash report: {}", absPath, t);
        }
    }

    private static String findVsCodeExecutable(boolean isWindows, boolean isMac) {
        if (isWindows) {
            String localAppData = System.getenv("LOCALAPPDATA");
            String programFiles = System.getenv("ProgramFiles");
            String programFilesX86 = System.getenv("ProgramFiles(x86)");
            String[] candidates = {
                    localAppData != null ? localAppData + "\\Programs\\Microsoft VS Code\\Code.exe" : null,
                    localAppData != null ? localAppData + "\\Programs\\Microsoft VS Code\\bin\\code.cmd" : null,
                    programFiles != null ? programFiles + "\\Microsoft VS Code\\Code.exe" : null,
                    programFiles != null ? programFiles + "\\Microsoft VS Code\\bin\\code.cmd" : null,
                    programFilesX86 != null ? programFilesX86 + "\\Microsoft VS Code\\Code.exe" : null,
                    programFilesX86 != null ? programFilesX86 + "\\Microsoft VS Code\\bin\\code.cmd" : null
            };
            for (String c : candidates) {
                if (c != null && new File(c).isFile()) {
                    return c;
                }
            }
            String onPath = findOnPath(new String[] { "code.cmd", "code.exe" });
            if (onPath != null) {
                return onPath;
            }
        } else if (isMac) {
            String[] candidates = {
                    "/Applications/Visual Studio Code.app/Contents/Resources/app/bin/code",
                    "/usr/local/bin/code",
                    "/opt/homebrew/bin/code"
            };
            for (String c : candidates) {
                if (c != null && new File(c).isFile()) {
                    return c;
                }
            }
            return findOnPath(new String[] { "code" });
        } else {
            String[] candidates = {
                    "/usr/bin/code",
                    "/usr/local/bin/code",
                    "/snap/bin/code"
            };
            for (String c : candidates) {
                if (c != null && new File(c).isFile()) {
                    return c;
                }
            }
            return findOnPath(new String[] { "code" });
        }
        return null;
    }

    private static String findOnPath(String[] names) {
        String pathEnv = System.getenv("PATH");
        if (pathEnv == null || pathEnv.isEmpty()) {
            return null;
        }
        String[] dirs = pathEnv.split(java.util.regex.Pattern.quote(File.pathSeparator));
        for (String dir : dirs) {
            if (dir == null || dir.isEmpty()) {
                continue;
            }
            for (String name : names) {
                File f = new File(dir, name);
                if (f.isFile()) {
                    return f.getAbsolutePath();
                }
            }
        }
        return null;
    }
}
