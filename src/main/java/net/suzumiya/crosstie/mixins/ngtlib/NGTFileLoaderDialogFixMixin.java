package net.suzumiya.crosstie.mixins.ngtlib;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import jp.ngt.ngtlib.io.FileType;
import jp.ngt.ngtlib.io.NGTFileLoader;
import net.suzumiya.crosstie.CrossTie;
import org.lwjgl.input.Keyboard;
import org.lwjgl.input.Mouse;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import javax.swing.JDialog;
import javax.swing.JFileChooser;
import javax.swing.JFrame;
import javax.swing.SwingUtilities;
import javax.swing.filechooser.FileNameExtensionFilter;
import java.awt.Component;
import java.awt.EventQueue;
import java.awt.HeadlessException;
import java.io.File;
import java.util.concurrent.atomic.AtomicReference;

/**
 * {@link NGTFileLoader#selectFile(FileType...)} / {@link NGTFileLoader#saveFile(FileType...)} を
 * AWT Event Dispatch Thread (EDT) 上で安全に実行し、最前面オーナーフレームでフォーカス喪失・
 * 初回キャンセル（2回操作が必要になる現象）を防ぐクライアント専用 Mixin。
 */
@SideOnly(Side.CLIENT)
@Mixin(value = NGTFileLoader.class, remap = false)
public abstract class NGTFileLoaderDialogFixMixin {

    @Shadow
    private static File PREV_OPENED_FOLDER;

    @Inject(method = "selectFile([Ljp/ngt/ngtlib/io/FileType;)Ljava/io/File;", at = @At("HEAD"), cancellable = true, remap = false)
    private static void crosstie$selectFileOnEdt(FileType[] types, CallbackInfoReturnable<File> cir) {
        cir.setReturnValue(crosstie$showFileDialogOnEdt("Select File", types, false));
    }

    @Inject(method = "saveFile([Ljp/ngt/ngtlib/io/FileType;)Ljava/io/File;", at = @At("HEAD"), cancellable = true, remap = false)
    private static void crosstie$saveFileOnEdt(FileType[] types, CallbackInfoReturnable<File> cir) {
        cir.setReturnValue(crosstie$showFileDialogOnEdt("Save File", types, true));
    }

    @Unique
    private static File crosstie$showFileDialogOnEdt(final String title, final FileType[] types, final boolean save) {
        final AtomicReference<File> resultRef = new AtomicReference<File>(null);
        Runnable task = new Runnable() {
            @Override
            public void run() {
                JFrame owner = null;
                try {
                    owner = new JFrame();
                    owner.setUndecorated(true);
                    owner.setAlwaysOnTop(true);
                    owner.setLocationRelativeTo(null);
                    owner.setVisible(true);
                    owner.toFront();
                    owner.requestFocus();

                    JFileChooser chooser = new JFileChooser(PREV_OPENED_FOLDER) {
                        @Override
                        protected JDialog createDialog(Component parent) throws HeadlessException {
                            JDialog dialog = super.createDialog(parent);
                            dialog.setAlwaysOnTop(true);
                            dialog.toFront();
                            return dialog;
                        }
                    };
                    chooser.setDialogTitle(title);
                    chooser.setAcceptAllFileFilterUsed(false);

                    FileNameExtensionFilter firstFilter = null;
                    if (types != null) {
                        for (int i = 0; i < types.length; i++) {
                            FileType type = types[i];
                            if (type != null) {
                                FileNameExtensionFilter filter = new FileNameExtensionFilter(
                                        type.getDescription(), type.getExtension());
                                chooser.addChoosableFileFilter(filter);
                                if (firstFilter == null) {
                                    firstFilter = filter;
                                }
                            }
                        }
                    }
                    if (firstFilter != null) {
                        chooser.setFileFilter(firstFilter);
                    }

                    int state = save ? chooser.showSaveDialog(owner) : chooser.showOpenDialog(owner);
                    if (state == JFileChooser.APPROVE_OPTION) {
                        File file = chooser.getSelectedFile();
                        if (file != null) {
                            File parentDir = file.getParentFile();
                            if (parentDir != null && parentDir.isDirectory()) {
                                PREV_OPENED_FOLDER = parentDir;
                            }
                            if (save && !file.getName().contains(".")) {
                                javax.swing.filechooser.FileFilter activeFilter = chooser.getFileFilter();
                                if (activeFilter instanceof FileNameExtensionFilter) {
                                    String[] exts = ((FileNameExtensionFilter) activeFilter).getExtensions();
                                    if (exts != null && exts.length > 0 && exts[0] != null && !exts[0].isEmpty()) {
                                        file = new File(file.getAbsolutePath() + "." + exts[0]);
                                    }
                                } else if (firstFilter != null && firstFilter.getExtensions().length > 0) {
                                    file = new File(file.getAbsolutePath() + "." + firstFilter.getExtensions()[0]);
                                }
                            }
                            resultRef.set(file);
                        }
                    }
                } catch (Throwable t) {
                    CrossTie.LOGGER.warn("[CrossTie] Failed to open file dialog on EDT", t);
                } finally {
                    if (owner != null) {
                        owner.setVisible(false);
                        owner.dispose();
                    }
                }
            }
        };

        try {
            if (SwingUtilities.isEventDispatchThread()) {
                task.run();
            } else {
                EventQueue.invokeAndWait(task);
            }
        } catch (Throwable t) {
            CrossTie.LOGGER.warn("[CrossTie] EDT file dialog invocation interrupted", t);
        }

        // ダイアログ終了直後の残留入力イベントによる誤クリック・二重発火を防止
        try {
            while (Mouse.next()) {
                // drain
            }
            while (Keyboard.next()) {
                // drain
            }
        } catch (Throwable ignored) {
        }

        return resultRef.get();
    }
}
