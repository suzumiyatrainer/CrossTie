package net.suzumiya.crosstie.client;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import jp.ngt.ngtlib.renderer.DisplayList;
import jp.ngt.ngtlib.renderer.GLHelper;
import jp.ngt.rtm.modelpack.modelset.ModelSetRailClient;
import jp.ngt.rtm.rail.TileEntityLargeRailCore;
import jp.ngt.rtm.rail.util.RailProperty;
import jp.ngt.rtm.render.PartsRenderer;
import jp.ngt.rtm.render.RailPartsRenderer;
import net.suzumiya.crosstie.utils.CrossTieDiagnostics;

import javax.script.ScriptEngine;
import java.util.List;
import java.util.Map;

/**
 * サードパーティ製レールスクリプトがグローバル {@link Map}（{@code staticPartsGLList},
 * {@code crossIndexData} 等）に {@link TileEntityLargeRailCore} を強参照保持したまま
 * 破棄時に解放しないリークを、TE 破棄（{@code invalidate} / {@code onChunkUnload}）時に
 * CrossTie 側から安全に解放するユーティリティ。
 *
 * <p>Nashorn の内部パッケージ（{@code org.openjdk.nashorn.*} 等）には一切依存せず、
 * {@code ScriptObjectMirror} が実装する標準 {@link Map} インタフェース経由で走査する。</p>
 */
@SideOnly(Side.CLIENT)
public final class CrossTieRailScriptLeakCleaner {

    private static final int MAX_TRAVERSE_DEPTH = 4;

    private CrossTieRailScriptLeakCleaner() {
    }

    public static void cleanupRailTileEntity(TileEntityLargeRailCore tileEntity) {
        if (tileEntity == null) {
            return;
        }
        try {
            RailProperty prop = tileEntity.getProperty();
            if (prop != null) {
                cleanupPropertyRenderer(tileEntity, prop);
            }
            List<RailProperty> subRails = tileEntity.subRails;
            if (subRails != null && !subRails.isEmpty()) {
                for (int i = 0; i < subRails.size(); i++) {
                    RailProperty subProp = subRails.get(i);
                    if (subProp != null) {
                        cleanupPropertyRenderer(tileEntity, subProp);
                    }
                }
            }
        } catch (Throwable ignored) {
            // クリーンアップ失敗で TE 破棄を中断させない
        }
    }

    private static void cleanupPropertyRenderer(TileEntityLargeRailCore tileEntity, RailProperty prop) {
        Object modelSetObj = prop.getModelSet();
        if (!(modelSetObj instanceof ModelSetRailClient)) {
            return;
        }
        ModelSetRailClient modelSet = (ModelSetRailClient) modelSetObj;
        if (modelSet.model == null || !(modelSet.model.renderer instanceof RailPartsRenderer)) {
            return;
        }
        ScriptEngine script = ((PartsRenderer<?, ?>) modelSet.model.renderer).getScript();
        if (script == null) {
            return;
        }

        int deletedLists = 0;
        Object staticMapObj = script.get("staticPartsGLList");
        if (staticMapObj instanceof Map) {
            Object removed = ((Map<?, ?>) staticMapObj).remove(tileEntity);
            if (removed != null) {
                deletedLists += deleteDisplayListsRecursive(removed, 0);
            }
        }

        Object crossMapObj = script.get("crossIndexData");
        if (crossMapObj instanceof Map) {
            ((Map<?, ?>) crossMapObj).remove(tileEntity);
        }

        if (deletedLists > 0 && CrossTieDiagnostics.isRailCompileDiagEnabled()) {
            CrossTieDiagnostics.railScriptLeakCleaned.addAndGet(deletedLists);
        }
    }

    private static int deleteDisplayListsRecursive(Object obj, int depth) {
        if (obj == null || depth > MAX_TRAVERSE_DEPTH) {
            return 0;
        }
        if (obj instanceof DisplayList) {
            DisplayList dl = (DisplayList) obj;
            if (GLHelper.isValid(dl)) {
                GLHelper.deleteGLList(dl);
                return 1;
            }
            return 0;
        }
        int count = 0;
        if (obj instanceof Map) {
            Map<?, ?> map = (Map<?, ?>) obj;
            // CompiledObject 相当（glList プロパティを持つオブジェクト）
            Object glList = map.get("glList");
            if (glList instanceof DisplayList) {
                DisplayList dl = (DisplayList) glList;
                if (GLHelper.isValid(dl)) {
                    GLHelper.deleteGLList(dl);
                    return 1;
                }
                return 0;
            }
            // JS 配列（ScriptObjectMirror）またはネスト Map の要素を走査
            for (Object val : map.values()) {
                if (val != null && val != obj) {
                    count += deleteDisplayListsRecursive(val, depth + 1);
                }
            }
            return count;
        }
        if (obj instanceof Object[]) {
            Object[] arr = (Object[]) obj;
            for (int i = 0; i < arr.length; i++) {
                count += deleteDisplayListsRecursive(arr[i], depth + 1);
            }
            return count;
        }
        if (obj instanceof Iterable) {
            for (Object item : (Iterable<?>) obj) {
                count += deleteDisplayListsRecursive(item, depth + 1);
            }
            return count;
        }
        return 0;
    }
}
