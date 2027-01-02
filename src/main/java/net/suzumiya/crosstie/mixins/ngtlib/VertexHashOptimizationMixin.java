package net.suzumiya.crosstie.mixins.ngtlib;

import jp.ngt.ngtlib.renderer.model.Vertex;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Overwrite;
import org.spongepowered.asm.mixin.Shadow;

/**
 * P2-L2: {@link Vertex#hashCode()} の極端なバケット衝突（0.1m 以内や左右対称頂点が全衝突して
 * {@code HashMap<Vertex, List<Face>>} が O(N²) 化する問題）を {@code Float.floatToIntBits} で根治する。
 * 共通クラスのみ使用（専用サーバー非破綻）。
 */
@Mixin(value = Vertex.class, remap = false)
public abstract class VertexHashOptimizationMixin {

    @Shadow
    public abstract float getX();

    @Shadow
    public abstract float getY();

    @Shadow
    public abstract float getZ();

    /**
     * @author CrossTie
     * @reason equals() と整合する高分散ハッシュ（-0.0F を +0.0F に正規化）で HashMap 衝突を解消する。
     */
    @Overwrite
    public int hashCode() {
        float x = this.getX();
        float y = this.getY();
        float z = this.getZ();
        int h = Float.floatToIntBits(x == 0.0F ? 0.0F : x);
        h = 31 * h + Float.floatToIntBits(y == 0.0F ? 0.0F : y);
        h = 31 * h + Float.floatToIntBits(z == 0.0F ? 0.0F : z);
        return h;
    }
}
