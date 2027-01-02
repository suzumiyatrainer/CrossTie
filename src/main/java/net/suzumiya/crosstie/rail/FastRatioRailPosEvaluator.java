package net.suzumiya.crosstie.rail;

/**
 * P2-T1: {@code RailMap} 向けのゼロアロケーション座標評価インターフェース（正規化比率指定）。
 * 共通・専用サーバー安全。{@code out[0] = Z}, {@code out[1] = X}。
 */
public interface FastRatioRailPosEvaluator {
    void crosstie$evalRailPosRatio(double ratio, double[] out);
}
