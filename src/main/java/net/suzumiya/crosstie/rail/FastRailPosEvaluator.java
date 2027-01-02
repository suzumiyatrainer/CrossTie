package net.suzumiya.crosstie.rail;

/**
 * P2-T1: {@code RailMap} 向けのゼロアロケーション座標評価インターフェース（分割数＋インデックス指定）。
 * 共通・専用サーバー安全。{@code out[0] = Z}, {@code out[1] = X}。
 */
public interface FastRailPosEvaluator {
    void crosstie$evalRailPos(int split, int index, double[] out);
}
