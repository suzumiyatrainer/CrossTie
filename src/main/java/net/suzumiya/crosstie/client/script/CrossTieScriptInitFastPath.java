package net.suzumiya.crosstie.client.script;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import jp.kaiz.kaizpatch.fixrtm.model.CachedModelUtil;
import jp.ngt.ngtlib.renderer.model.IModelNGT;

/**
 * P2-L4②: {@code ModelObject.<init>} から {@code ModelPackManager.loadModel} 経由で
 * {@code CachedModelUtil.prepareSharedUse} のスキップ要求を安全に伝搬する {@link ThreadLocal} ガード。
 */
@SideOnly(Side.CLIENT)
public final class CrossTieScriptInitFastPath {

    private static final ThreadLocal<SkipState> SKIP_STATE = ThreadLocal.withInitial(SkipState::new);

    private CrossTieScriptInitFastPath() {
    }

    public static void beginSkipPrepareSharedUse() {
        SkipState s = SKIP_STATE.get();
        s.depth++;
        s.skipped = false;
    }

    public static boolean tryConsumeSkipPrepareSharedUse(IModelNGT model) {
        SkipState s = SKIP_STATE.get();
        if (s.depth > 0 && model != null && CachedModelUtil.supportsIsolatedInitCopy(model)) {
            s.skipped = true;
            return true;
        }
        return false;
    }

    public static boolean endSkipPrepareSharedUse() {
        SkipState s = SKIP_STATE.get();
        boolean wasSkipped = s.skipped;
        if (s.depth > 0) {
            s.depth--;
        }
        if (s.depth == 0) {
            s.skipped = false;
        }
        return wasSkipped;
    }

    private static final class SkipState {
        int depth;
        boolean skipped;
    }
}
