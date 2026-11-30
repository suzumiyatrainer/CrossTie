package net.suzumiya.crosstie.mixins.angelica;

import com.prupe.mcpatcher.ctm.CTMTextureGenerator;
import com.prupe.mcpatcher.mal.tile.TileLoader;
import net.minecraft.util.ResourceLocation;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * Angelica の {@link CTMTextureGenerator#generateTextures} における
 * 同一ディレクトリ内の {@code 0.png..4.png} 上書き汚染を防止する Mixin。
 *
 * <p>{@code CTMTextureGenerator} が生成した47枚のテクスチャを {@code 0.png..46.png} という名前で
 * {@code TileLoader} に登録すると、同じディレクトリにある通常のガラスブロック用 {@code glass.properties}
 * ({@code method=compact}) が参照する {@code 0.png..4.png} の画像キャッシュ ({@code tileImages}) を
 * 展開後の47枚用タイルで上書き破壊してしまう。
 * 生成タイル名を {@code ctm_expanded_0..46} に分離することで、{@code 0.png..4.png} の汚染を防ぐ
 * （{@code GeneratedCTMAtlasSprite.getMetaLoc} は同じディレクトリの {@code 0.png} を参照するためアニメーションメタデータも維持される）。
 *
 * <p>※ OptiFine/MCPatcher の {@code ctm_compact} 仕様では {@code 2.png} が垂直接続（左右に枠線）、
 * {@code 3.png} が水平接続（上下に枠線）であり、Angelica 本体の
 * {@code cVert = compactIcons[2]; cHori = compactIcons[3];} が正しいため入れ替えは行わない。
 */
@Mixin(value = CTMTextureGenerator.class, remap = false)
public abstract class AngelicaCtmTextureGeneratorFixMixin {

    @Redirect(
            method = "generateTextures",
            at = @At(
                    value = "INVOKE",
                    target = "Lcom/prupe/mcpatcher/mal/tile/TileLoader;parseTileAddress(Lnet/minecraft/util/ResourceLocation;Ljava/lang/String;Lnet/minecraft/util/ResourceLocation;)Lnet/minecraft/util/ResourceLocation;"),
            remap = false)
    private static ResourceLocation crosstie$useDistinctExpandedTileAddress(
            ResourceLocation propertiesAddress,
            String value,
            ResourceLocation blankResource) {
        return TileLoader.parseTileAddress(propertiesAddress, "ctm_expanded_" + value, blankResource);
    }
}

