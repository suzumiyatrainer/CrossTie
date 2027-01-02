package net.suzumiya.crosstie.mixins.kaizpatch;

import jp.ngt.ngtlib.renderer.model.TextureCoordinate;
import jp.ngt.ngtlib.renderer.model.VecAccuracy;
import jp.ngt.ngtlib.renderer.model.Vertex;
import net.suzumiya.crosstie.CrossTieConfig;
import net.suzumiya.crosstie.client.model.CachedModelInternTables;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.io.InputStream;

/**
 * P2-L6: {@code CachedPolygonModel$CachedModel} のデシリアライズ時に同一頂点・法線・UV インスタンスを共有し、
 * ヒープ消費量と GC オブジェクト数を削減する。クライアント専用。
 */
@Mixin(targets = "jp.kaiz.kaizpatch.fixrtm.model.CachedPolygonModel$CachedModel", remap = false)
public abstract class CachedModelInternMixin {

    @Unique
    private CachedModelInternTables crosstie$internTables;

    @Redirect(
            method = "readVertex(Ljava/io/DataInput;)Ljp/ngt/ngtlib/renderer/model/Vertex;",
            at = @At(
                    value = "INVOKE",
                    target = "Ljp/ngt/ngtlib/renderer/model/Vertex;create(FFFLjp/ngt/ngtlib/renderer/model/VecAccuracy;)Ljp/ngt/ngtlib/renderer/model/Vertex;"
            ),
            require = 0
    )
    private Vertex crosstie$internVertex(float x, float y, float z, VecAccuracy accuracy) {
        if (!CrossTieConfig.enableCachedModelVertexInterning) {
            return Vertex.create(x, y, z, accuracy);
        }
        CachedModelInternTables tables = this.crosstie$internTables;
        if (tables == null) {
            tables = new CachedModelInternTables();
            this.crosstie$internTables = tables;
        }
        return tables.internVertex(x, y, z, accuracy);
    }

    @Redirect(
            method = "readTextureCoordinate(Ljava/io/DataInput;)Ljp/ngt/ngtlib/renderer/model/TextureCoordinate;",
            at = @At(
                    value = "INVOKE",
                    target = "Ljp/ngt/ngtlib/renderer/model/TextureCoordinate;create(FFLjp/ngt/ngtlib/renderer/model/VecAccuracy;)Ljp/ngt/ngtlib/renderer/model/TextureCoordinate;"
            ),
            require = 0
    )
    private TextureCoordinate crosstie$internUv(float u, float v, VecAccuracy accuracy) {
        if (!CrossTieConfig.enableCachedModelVertexInterning) {
            return TextureCoordinate.create(u, v, accuracy);
        }
        CachedModelInternTables tables = this.crosstie$internTables;
        if (tables == null) {
            tables = new CachedModelInternTables();
            this.crosstie$internTables = tables;
        }
        return tables.internUv(u, v, accuracy);
    }

    @Inject(method = "<init>(Ljava/io/InputStream;)V", at = @At("RETURN"), require = 0)
    private void crosstie$releaseInternTables(InputStream stream, CallbackInfo ci) {
        // コンストラクタ完了時に一時テーブル参照を必ず解放し、常駐メモリゼロを保証
        this.crosstie$internTables = null;
    }
}
