package net.suzumiya.crosstie.mixins.rtm;

import jp.ngt.ngtlib.io.FileMatcher;
import jp.ngt.ngtlib.io.IProgressWatcher;
import jp.ngt.ngtlib.io.NGTFileLoader;
import jp.ngt.rtm.modelpack.ModelPackLoadThread;
import jp.ngt.rtm.modelpack.texture.TextureManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/**
 * P2-L1: {@link ModelPackLoadThread#loadModelFromConfig} における起動時 {@code mods/} 4 重フルスキャン
 * （{@code Model*.json}, {@code SignBoard*.json}, {@code rrs_*.png}, {@code Flag_*.json}）を
 * 1 パス同時スキャンへ統合し、起動時 ZIP スキャン I/O を約 1/4 に短縮する。
 * 共通クラスのみ使用（専用サーバー非破綻）。
 */
@Mixin(value = ModelPackLoadThread.class, remap = false)
public abstract class ModelPackLoadThreadSingleScanMixin {

    @Unique
    private List<File> crosstie$signBoards;
    @Unique
    private List<File> crosstie$railRoadSigns;
    @Unique
    private List<File> crosstie$flags;

    @Redirect(
            method = "loadModelFromConfig",
            at = @At(
                    value = "INVOKE",
                    target = "Ljp/ngt/ngtlib/io/NGTFileLoader;findFile(Ljp/ngt/ngtlib/io/FileMatcher;)Ljava/util/List;",
                    remap = false
            ),
            require = 0,
            remap = false
    )
    private List<File> crosstie$singlePassScanAllPacks(FileMatcher originalModelMatcher) {
        final List<File> models = new ArrayList<File>(256);
        final List<File> signs = new ArrayList<File>(128);
        final List<File> rrs = new ArrayList<File>(64);
        final List<File> flags = new ArrayList<File>(64);

        NGTFileLoader.findFile(new FileMatcher() {
            @Override
            public boolean match(File file) {
                if (file == null) {
                    return false;
                }
                String name = file.getName();
                if (name.endsWith(".json")) {
                    if (name.startsWith("Model")) {
                        models.add(file);
                        return true;
                    }
                    if (name.startsWith("SignBoard")) {
                        signs.add(file);
                        return true;
                    }
                    if (name.startsWith("Flag_")) {
                        flags.add(file);
                        return true;
                    }
                } else if (name.endsWith(".png") && name.startsWith("rrs_")) {
                    rrs.add(file);
                    return true;
                }
                return false;
            }
        });

        this.crosstie$signBoards = signs;
        this.crosstie$railRoadSigns = rrs;
        this.crosstie$flags = flags;
        return models;
    }

    @Redirect(
            method = "loadModelFromConfig",
            at = @At(
                    value = "INVOKE",
                    target = "Ljp/ngt/rtm/modelpack/texture/TextureManager;loadTextures(Ljp/ngt/ngtlib/io/IProgressWatcher;)Ljava/util/List;",
                    remap = false
            ),
            require = 0,
            remap = false
    )
    private List<File> crosstie$reuseSignBoards(TextureManager mgr, IProgressWatcher watcher) {
        if (this.crosstie$signBoards != null) {
            watcher.setValue(0, 2, "Loading Textures");
            List<File> res = this.crosstie$signBoards;
            this.crosstie$signBoards = null;
            return res;
        }
        return mgr.loadTextures(watcher);
    }

    @Redirect(
            method = "loadModelFromConfig",
            at = @At(
                    value = "INVOKE",
                    target = "Ljp/ngt/rtm/modelpack/texture/TextureManager;loadRailRoadSigns(Ljp/ngt/ngtlib/io/IProgressWatcher;)Ljava/util/List;",
                    remap = false
            ),
            require = 0,
            remap = false
    )
    private List<File> crosstie$reuseRailRoadSigns(TextureManager mgr, IProgressWatcher watcher) {
        if (this.crosstie$railRoadSigns != null) {
            watcher.setValue(0, 3, "Loading RailroadSign");
            List<File> res = this.crosstie$railRoadSigns;
            this.crosstie$railRoadSigns = null;
            return res;
        }
        return mgr.loadRailRoadSigns(watcher);
    }

    @Redirect(
            method = "loadModelFromConfig",
            at = @At(
                    value = "INVOKE",
                    target = "Ljp/ngt/rtm/modelpack/texture/TextureManager;loadFlags(Ljp/ngt/ngtlib/io/IProgressWatcher;)Ljava/util/List;",
                    remap = false
            ),
            require = 0,
            remap = false
    )
    private List<File> crosstie$reuseFlags(TextureManager mgr, IProgressWatcher watcher) {
        if (this.crosstie$flags != null) {
            watcher.setValue(0, 3, "Loading Flag");
            List<File> res = this.crosstie$flags;
            this.crosstie$flags = null;
            return res;
        }
        return mgr.loadFlags(watcher);
    }
}
