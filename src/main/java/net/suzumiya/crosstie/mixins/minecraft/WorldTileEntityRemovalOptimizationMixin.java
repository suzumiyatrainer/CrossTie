package net.suzumiya.crosstie.mixins.minecraft;

import net.minecraft.world.World;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

import java.util.Collection;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;

/**
 * P3-6: {@link World#updateEntities()} におけるチャンクアンロード時の
 * {@code loadedTileEntityList.removeAll(field_147483_b)} の O(N×M) 問題を
 * {@link IdentityHashMap} ベース {@link Set} により O(N+M) へ改善する。
 *
 * <p>Hodgepodge または ArchaicFix が導入されている場合は {@code CrossTieMixinPlugin} 側で
 * 自動的にスキップし、重複適用を完全に回避する（共通・専用サーバー非破綻）。</p>
 */
@Mixin(value = World.class, remap = false)
public abstract class WorldTileEntityRemovalOptimizationMixin {

    @Redirect(
            method = { "updateEntities", "func_72939_s" },
            at = @At(
                    value = "INVOKE",
                    target = "Ljava/util/List;removeAll(Ljava/util/Collection;)Z",
                    remap = false
            ),
            require = 0,
            remap = false
    )
    private boolean crosstie$fastRemoveAllTileEntities(List<?> loadedList, Collection<?> toRemove) {
        if (toRemove == null || toRemove.isEmpty() || loadedList == null || loadedList.isEmpty()) {
            return false;
        }
        if (toRemove.size() <= 4) {
            return loadedList.removeAll(toRemove);
        }
        Set<Object> removeSet = Collections.newSetFromMap(new IdentityHashMap<Object, Boolean>(toRemove.size() * 2));
        removeSet.addAll(toRemove);
        return loadedList.removeAll(removeSet);
    }
}
