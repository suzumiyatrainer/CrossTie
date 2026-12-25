package net.suzumiya.crosstie.mixins.angelica;

import it.unimi.dsi.fastutil.ints.Int2ObjectLinkedOpenHashMap;
import it.unimi.dsi.fastutil.ints.Int2ObjectMap;
import it.unimi.dsi.fastutil.objects.Object2IntMap;
import it.unimi.dsi.fastutil.objects.Object2IntOpenHashMap;
import net.coderbot.iris.shaderpack.materialmap.BlockEntry;
import net.coderbot.iris.shaderpack.materialmap.NamespacedId;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

import java.util.List;

@Mixin(targets = "net.coderbot.iris.shaderpack.IdMap", remap = false)
public abstract class IdMapOrderFixMixin {

    @ModifyVariable(method = "parseBlockMap", at = @At(value = "STORE", ordinal = 0))
    private static Int2ObjectMap<List<BlockEntry>> crosstie$useLinkedMapForBlocks(
            Int2ObjectMap<List<BlockEntry>> originalMap) {
        // originalMap is an Int2ObjectOpenHashMap. We throw it away and use a
        // LinkedOpenHashMap
        // to preserve the order of elements from block.properties.
        return new Int2ObjectLinkedOpenHashMap<>();
    }

    @ModifyVariable(method = "parseIdMap", at = @At(value = "STORE", ordinal = 0))
    private static Object2IntMap<NamespacedId> crosstie$useFirstWinsMapForIds(Object2IntMap<NamespacedId> originalMap) {
        // Angelica 2.2.61+ performs idMap.put(...) inside properties.forEach(...)
        // lambda,
        // so redirecting put() on parseIdMap directly fails to match. Wrapping the map
        // instance
        // preserves OptiFine's first-wins semantics across all lambda/loop put() call
        // sites.
        return new Object2IntOpenHashMap<NamespacedId>() {
            private static final long serialVersionUID = 1L;

            @Override
            public int put(NamespacedId key, int value) {
                return super.putIfAbsent(key, value);
            }

            @SuppressWarnings("deprecation")
            @Override
            public Integer put(NamespacedId key, Integer value) {
                return value == null ? super.put(key, (Integer) null) : super.putIfAbsent(key, value);
            }
        };
    }
}
