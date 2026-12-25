package net.suzumiya.crosstie.mixins.angelica;

import net.coderbot.iris.shaderpack.materialmap.BlockEntry;
import net.coderbot.iris.shaderpack.materialmap.NamespacedId;
import net.minecraft.block.Block;
import net.minecraft.init.Blocks;
import net.minecraft.util.RegistryNamespaced;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(targets = "net.coderbot.iris.block_rendering.BlockMaterialMapping", remap = false)
public abstract class AngelicaBlockMaterialMappingCaseFixMixin {

    /**
     * Minecraft 1.7.10 の FML では、MODのブロックID（ドメイン部分）が大文字小文字を区別（維持）して登録される場合があります。
     * 例：`BambooMod:spaWater` Angelica は標準で ResourceLocation
     * を経由してドメインを小文字に変換してしまうため（例：`bamboomod:spaWater`）、 FMLのレジストリからの検索に失敗し、shaderの
     * properties 指定が無視されるバグがあります。 ここでは ResourceLocation
     * の小文字変換をバイパスし、そのままの文字列で検索するように修正します。
     */
    @Inject(method = "resolveBlockOrNull", at = @At("HEAD"), cancellable = true)
    private static void crosstie$resolveBlockCaseSensitive(NamespacedId id, CallbackInfoReturnable<Block> cir) {
        Block found = crosstie$lookupBlockCaseInsensitive(id);
        if (found != null) {
            cir.setReturnValue(found);
        }
    }

    /**
     * Angelica 2.2.61+ の addTileEntityEntry は resolveBlockOrNull を通さずに
     * ResourceLocation 経由で Block.blockRegistry.getObject(...) を呼ぶため、
     * 未ヒット時のみ大文字小文字を無視した検索にフォールバックします。
     */
    @Redirect(
            method = "addTileEntityEntry",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/util/RegistryNamespaced;getObject(Ljava/lang/Object;)Ljava/lang/Object;"
            ),
            require = 0
    )
    private static Object crosstie$resolveTileEntityBlockCaseSensitive(RegistryNamespaced registry, Object key,
            BlockEntry entry) {
        Object blockObj = registry.getObject(key);
        if (blockObj instanceof Block && blockObj != Blocks.air) {
            return blockObj;
        }
        if (entry != null && entry.id() != null) {
            Block found = crosstie$lookupBlockCaseInsensitive(entry.id());
            if (found != null) {
                return found;
            }
        }
        return blockObj;
    }

    private static Block crosstie$lookupBlockCaseInsensitive(NamespacedId id) {
        String queryNamespace = id.getNamespace();
        String queryName = id.getName();

        for (Object keyObj : Block.blockRegistry.getKeys()) {
            if (keyObj instanceof String) {
                String key = (String) keyObj;
                int colonIdx = key.indexOf(':');
                if (colonIdx != -1) {
                    String regNamespace = key.substring(0, colonIdx);
                    String regName = key.substring(colonIdx + 1);
                    if (regNamespace.equalsIgnoreCase(queryNamespace) && regName.equalsIgnoreCase(queryName)) {
                        Object blockObj = Block.blockRegistry.getObject(key);
                        if (blockObj instanceof Block && blockObj != Blocks.air) {
                            return (Block) blockObj;
                        }
                    }
                } else {
                    if (key.equalsIgnoreCase(queryName)) {
                        Object blockObj = Block.blockRegistry.getObject(key);
                        if (blockObj instanceof Block && blockObj != Blocks.air) {
                            return (Block) blockObj;
                        }
                    }
                }
            }
        }
        return null;
    }
}
