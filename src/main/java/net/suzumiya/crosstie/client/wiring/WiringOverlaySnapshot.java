package net.suzumiya.crosstie.client.wiring;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;

import java.util.Collections;
import java.util.List;

/**
 * 配線・ワイヤレス接続可視化オーバーレイ（B-7）の 1 フレーム描画用キャッシュスナップショット。
 */
@SideOnly(Side.CLIENT)
public final class WiringOverlaySnapshot {

    public enum EdgeType {
        WIRE,
        DIRECT,
        TO_ENTITY,
        WIRELESS
    }

    public enum NodeKind {
        ORIGIN,
        CONNECTOR_IN,
        CONNECTOR_OUT,
        WIRELESS_PEER,
        DEVICE
    }

    public static final class Edge {
        public final EdgeType type;
        public final double x1;
        public final double y1;
        public final double z1;
        public final double x2;
        public final double y2;
        public final double z2;
        public final boolean dashed;

        public Edge(EdgeType type, double x1, double y1, double z1,
                double x2, double y2, double z2, boolean dashed) {
            this.type = type;
            this.x1 = x1;
            this.y1 = y1;
            this.z1 = z1;
            this.x2 = x2;
            this.y2 = y2;
            this.z2 = z2;
            this.dashed = dashed;
        }
    }

    public static final class NodeBox {
        public final NodeKind kind;
        public final int x;
        public final int y;
        public final int z;

        public NodeBox(NodeKind kind, int x, int y, int z) {
            this.kind = kind;
            this.x = x;
            this.y = y;
            this.z = z;
        }
    }

    public final List<Edge> edges;
    public final List<NodeBox> nodes;
    public final String hudSummary;

    public WiringOverlaySnapshot(List<Edge> edges, List<NodeBox> nodes, String hudSummary) {
        this.edges = edges != null ? Collections.unmodifiableList(edges) : Collections.emptyList();
        this.nodes = nodes != null ? Collections.unmodifiableList(nodes) : Collections.emptyList();
        this.hudSummary = hudSummary != null ? hudSummary : "";
    }

    public boolean isEmpty() {
        return this.edges.isEmpty() && this.nodes.isEmpty();
    }
}
