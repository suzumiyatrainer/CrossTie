package net.suzumiya.crosstie.mixins.ngtlib;

import jp.ngt.ngtlib.math.NGTMath;
import jp.ngt.ngtlib.renderer.model.Face;
import jp.ngt.ngtlib.renderer.model.GroupObject;
import jp.ngt.ngtlib.renderer.model.VecAccuracy;
import jp.ngt.ngtlib.renderer.model.Vertex;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Overwrite;
import org.spongepowered.asm.mixin.Shadow;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * P2-L2: {@link GroupObject#calcVertexNormals} の {@code IntStream}・Lambda 生成を排除し、
 * 通常ループと末尾要素重複チェックで高速化する。共通クラスのみ使用（専用サーバー非破綻）。
 */
@Mixin(value = GroupObject.class, remap = false)
public abstract class GroupObjectNormalOptimizationMixin {

    @Shadow
    public List<Face> faces;

    @Shadow
    public float smoothingAngle;

    /**
     * @author CrossTie
     * @reason IntStream と Lambda アロケーションを廃止し、モデル読み込み時の法線計算を高速化する。
     */
    @Overwrite
    public void calcVertexNormals(VecAccuracy accuracy) {
        int faceCount = this.faces.size();
        if (faceCount == 0) {
            return;
        }
        Map<Vertex, List<Face>> faceMap = new HashMap<Vertex, List<Face>>(faceCount * 4);

        for (int f = 0; f < faceCount; f++) {
            Face face = this.faces.get(f);
            if (face == null) {
                continue;
            }
            if (face.faceNormal == null) {
                face.calculateFaceNormal(accuracy);
            }
            Vertex[] verts = face.vertices;
            if (verts == null) {
                continue;
            }
            for (int i = 0; i < verts.length; i++) {
                if (i == 0 || i == 1 || (i % 3) == 2) {
                    Vertex vtx = verts[i];
                    List<Face> list = faceMap.get(vtx);
                    if (list == null) {
                        list = new ArrayList<Face>(6);
                        faceMap.put(vtx, list);
                        list.add(face);
                    } else if (list.get(list.size() - 1) != face && !list.contains(face)) {
                        list.add(face);
                    }
                }
            }
        }

        float angleCos = NGTMath.cos(this.smoothingAngle);
        for (int f = 0; f < faceCount; f++) {
            Face face = this.faces.get(f);
            if (face != null) {
                face.calcVertexNormals(faceMap, angleCos, accuracy);
            }
        }
    }
}
