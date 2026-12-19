package net.suzumiya.crosstie.mixins.dh;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import net.minecraft.block.Block;
import net.suzumiya.crosstie.CrossTie;
import net.suzumiya.crosstie.client.dh.DistantHorizonsCompat;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Collection;

/**
 * Distant Horizons 3.4.x (MC 1.7.10) の {@code BlockStateWrapper#getAllBlockWrappers} にある
 * 1.7.10 固有バグ（{@code ignoredRenderBlockCsv} に対して metadata=0 のみ登録され、
 * metadata=1..15 が無視対象から漏れる問題）をスレッドセーフに修正する Mixin。
 *
 * <p>{@code rendererIgnoredBlocks} フィールドへ公開される前のローカル戻り値セット
 * （{@code getAllBlockWrappers(ConfigEntry, ObjectOpenHashSet, ILevelWrapper)} の RETURN）に対し、
 * {@code ignoredRenderBlockCsv} 呼び出し時のみ RTM の全対象 TE ブロック（大型レール系・マーカー系を除く）の
 * metadata 0〜15 をすべて追加してから返すことで、マルチスレッド競合（他スレッドの未完成セット参照・
 * 非スレッドセーフな ObjectOpenHashSet の破損）を完全に防止する。</p>
 */
@SideOnly(Side.CLIENT)
@Mixin(targets = "com.seibel.distanthorizons.common.wrappers.block.BlockStateWrapper", remap = false)
public abstract class DhBlockStateWrapperIgnoredMetaFixMixin {

    @Unique
    private static volatile boolean crosstie$reflectInit = false;

    @Unique
    private static volatile Object crosstie$ignoredRenderBlockCsvEntry = null;

    @Unique
    private static volatile Method crosstie$mFromBlockAndMeta = null;

    @Unique
    private static volatile boolean crosstie$loggedOnce = false;

    @Unique
    private static void crosstie$ensureReflect() {
        if (crosstie$reflectInit) {
            return;
        }
        synchronized (DhBlockStateWrapperIgnoredMetaFixMixin.class) {
            if (crosstie$reflectInit) {
                return;
            }
            try {
                Class<?> cullingCls = Class.forName(
                        "com.seibel.distanthorizons.core.config.Config$Client$Advanced$Graphics$Culling");
                Field csvField = cullingCls.getField("ignoredRenderBlockCsv");
                crosstie$ignoredRenderBlockCsvEntry = csvField.get(null);

                Class<?> wrapperCls = Class.forName(
                        "com.seibel.distanthorizons.common.wrappers.block.BlockStateWrapper");
                Class<?> levelCls = Class.forName(
                        "com.seibel.distanthorizons.core.wrapperInterfaces.world.ILevelWrapper");
                crosstie$mFromBlockAndMeta = wrapperCls.getMethod("fromBlockState", Block.class, int.class, levelCls);
            } catch (Throwable t) {
                CrossTie.LOGGER.warn("[CrossTie-DH] Failed to initialize ignoredRenderBlockCsv reflection: {}",
                        t.toString());
            } finally {
                crosstie$reflectInit = true;
            }
        }
    }

    @SuppressWarnings({ "rawtypes", "unchecked" })
    @Inject(
            method = "getAllBlockWrappers(Lcom/seibel/distanthorizons/core/config/types/ConfigEntry;LDistantHorizons/libraries/unimi/dsi/fastutil/objects/ObjectOpenHashSet;Lcom/seibel/distanthorizons/core/wrapperInterfaces/world/ILevelWrapper;)LDistantHorizons/libraries/unimi/dsi/fastutil/objects/ObjectOpenHashSet;",
            at = @At("RETURN"),
            require = 0,
            remap = false
    )
    private static void crosstie$addAllRtmMetadataBeforePublish(
            @Coerce Object configEntry,
            @Coerce Object baseResourceLocations,
            @Coerce Object levelWrapper,
            CallbackInfoReturnable cir) {
        crosstie$ensureReflect();
        if (configEntry == null || configEntry != crosstie$ignoredRenderBlockCsvEntry
                || crosstie$mFromBlockAndMeta == null) {
            return;
        }
        Object ret = cir.getReturnValue();
        if (!(ret instanceof Collection)) {
            return;
        }

        Collection ignoredSet = (Collection) ret;
        String[] blockNames = DistantHorizonsCompat.getIgnoredRtmBlockNames();
        int added = 0;
        for (int i = 0; i < blockNames.length; i++) {
            Block block = Block.getBlockFromName(blockNames[i]);
            if (block == null) {
                continue;
            }
            // 拡張メタデータ環境（RTM:scaffold [22] / RTM:scaffold_stairs [21] 等）にも対応するため 0..31 を登録
            for (int meta = 0; meta < 32; meta++) {
                try {
                    Object bsw = crosstie$mFromBlockAndMeta.invoke(null, block, Integer.valueOf(meta), levelWrapper);
                    if (bsw != null && ignoredSet.add(bsw)) {
                        added++;
                    }
                } catch (Throwable ignored) {
                    // 個別メタデータで失敗しても他のメタデータを続行
                }
            }
        }
        if (added > 0 && !crosstie$loggedOnce) {
            crosstie$loggedOnce = true;
            CrossTie.LOGGER.info(
                    "[CrossTie-DH] Added {} RTM block metadata states (0..31) to DH rendererIgnoredBlocks before publish.",
                    added);
        }
    }
}
