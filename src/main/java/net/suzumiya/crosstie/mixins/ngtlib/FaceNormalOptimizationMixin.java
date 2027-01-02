package net.suzumiya.crosstie.mixins.ngtlib;

import jp.ngt.ngtlib.math.PooledVec3;
import jp.ngt.ngtlib.math.Vec3;
import jp.ngt.ngtlib.renderer.model.Face;
import jp.ngt.ngtlib.renderer.model.VecAccuracy;
import jp.ngt.ngtlib.renderer.model.Vertex;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Overwrite;
import org.spongepowered.asm.mixin.Shadow;

import java.util.List;
import java.util.Map;

/**
 * P2-L2: {@link Face#calcVertexNormals} の完全デッドコード {@code v1.getAngle(v2)}（{@code Math.acos}）および
 * ループ内の過剰な {@link PooledVec3} 生成・二重 {@code Math.sqrt} を排除し、プリミティブ内積演算で高速化する。
 * 共通クラスのみ使用（専用サーバー非破綻）。
 */
@Mixin(value = Face.class, remap = false)
public abstract class FaceNormalOptimizationMixin {

    @Shadow
    public Vertex[] vertices;

    @Shadow
    public Vertex[] vertexNormals;

    @Shadow
    public Vertex faceNormal;

    /**
     * @author CrossTie
     * @reason 未使用の Math.acos 呼び出しと PooledVec3 アロケーションを除去し、正規化法線同士の高速内積へ置換する。
     */
    @Overwrite
    public void calcVertexNormals(Map<Vertex, List<Face>> map, float angleCos, VecAccuracy accuracy) {
        int len = this.vertices.length;
        this.vertexNormals = new Vertex[len];

        float fnx = this.faceNormal.getX();
        float fny = this.faceNormal.getY();
        float fnz = this.faceNormal.getZ();
        double selfLenSq = (double) fnx * fnx + (double) fny * fny + (double) fnz * fnz;
        double selfLen = selfLenSq > 0.0D ? Math.sqrt(selfLenSq) : 0.0D;

        for (int i = 0; i < len; ++i) {
            if (i > 2) {
                int i0 = i % 3;
                if (i0 == 0) {
                    this.vertexNormals[i] = this.vertexNormals[0];
                    continue;
                } else if (i0 == 1) {
                    this.vertexNormals[i] = this.vertexNormals[i - 2];
                    continue;
                }
            }

            double sumX = fnx;
            double sumY = fny;
            double sumZ = fnz;
            Vertex vtx = this.vertices[i];
            List<Face> list = map.get(vtx);
            if (list != null && selfLen > 0.0D) {
                for (int j = 0, lSize = list.size(); j < lSize; j++) {
                    Face face = list.get(j);
                    if (face == (Object) this || face == null || face.faceNormal == null) {
                        continue;
                    }
                    float onx = face.faceNormal.getX();
                    float ony = face.faceNormal.getY();
                    float onz = face.faceNormal.getZ();
                    double otherLenSq = (double) onx * onx + (double) ony * ony + (double) onz * onz;
                    if (otherLenSq <= 0.0D) {
                        continue;
                    }
                    double dot = (double) fnx * onx + (double) fny * ony + (double) fnz * onz;
                    double cosVal = dot / (selfLen * Math.sqrt(otherLenSq));
                    if (cosVal >= (double) angleCos) {
                        sumX += onx;
                        sumY += ony;
                        sumZ += onz;
                    }
                }
            }

            double normLen = Math.sqrt(sumX * sumX + sumY * sumY + sumZ * sumZ);
            if (normLen > 0.0D) {
                double inv = 1.0D / normLen;
                this.vertexNormals[i] = Vertex.create((float) (sumX * inv), (float) (sumY * inv), (float) (sumZ * inv), accuracy);
            } else {
                Vec3 zeroVec = PooledVec3.create(0.0D, 0.0D, 0.0D);
                this.vertexNormals[i] = Vertex.create(zeroVec, accuracy);
            }
        }
    }
}
