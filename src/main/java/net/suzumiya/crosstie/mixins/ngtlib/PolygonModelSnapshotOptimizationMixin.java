package net.suzumiya.crosstie.mixins.ngtlib;

import jp.ngt.ngtlib.renderer.model.Face;
import jp.ngt.ngtlib.renderer.model.GroupObject;
import jp.ngt.ngtlib.renderer.model.VecAccuracy;
import jp.ngt.ngtlib.renderer.model.Vertex;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Overwrite;

import java.util.List;

/**
 * P2-L4(①): {@code PolygonModel$PolygonModelSnapshot#deepCopyGroup} において、
 * 既に計算済みの {@code faceNormal} と {@code vertexNormals} を破棄して
 * {@code copiedGroup.calcVertexNormals(accuracy)} で全法線を一から再計算していた無駄を廃止し、
 * 既存法線を直接コピーする。共通クラスのみ使用（専用サーバー非破綻）。
 */
@Mixin(targets = "jp.ngt.ngtlib.renderer.model.PolygonModel$PolygonModelSnapshot", remap = false)
public abstract class PolygonModelSnapshotOptimizationMixin {

    /**
     * @author CrossTie
     * @reason 計算済み法線をそのまま引き継ぐことで、スクリプト付きモデルの初期化時法線全再計算を廃止する。
     */
    @Overwrite
    private static GroupObject deepCopyGroup(GroupObject sourceGroup, VecAccuracy accuracy) {
        GroupObject copiedGroup = new GroupObject(sourceGroup.name, sourceGroup.drawMode);
        copiedGroup.smoothingAngle = sourceGroup.smoothingAngle;
        List<Face> srcFaces = sourceGroup.faces;
        boolean needsNormalCalc = false;
        for (int i = 0, size = srcFaces.size(); i < size; i++) {
            Face src = srcFaces.get(i);
            Face dst = new Face(src.vertices.length, src.materialId);
            for (int v = 0; v < src.vertices.length; v++) {
                dst.addVertex(v, src.vertices[v].copy(accuracy),
                        src.textureCoordinates != null && src.textureCoordinates[v] != null
                                ? src.textureCoordinates[v].copy()
                                : null);
            }
            if (src.faceNormal != null) {
                dst.faceNormal = src.faceNormal.copy(accuracy);
            } else {
                needsNormalCalc = true;
            }
            if (src.vertexNormals != null && src.vertexNormals.length == src.vertices.length) {
                Vertex[] vns = new Vertex[src.vertexNormals.length];
                for (int v = 0; v < vns.length; v++) {
                    Vertex vn = src.vertexNormals[v];
                    if (vn != null) {
                        vns[v] = vn.copy(accuracy);
                    } else {
                        needsNormalCalc = true;
                    }
                }
                dst.vertexNormals = vns;
            } else {
                needsNormalCalc = true;
            }
            copiedGroup.faces.add(dst);
        }
        if (needsNormalCalc) {
            copiedGroup.calcVertexNormals(accuracy);
        }
        return copiedGroup;
    }
}
