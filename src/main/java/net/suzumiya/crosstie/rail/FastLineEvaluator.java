package net.suzumiya.crosstie.rail;

/**
 * P2-T1: {@code ILine}（{@code BezierCurve} / {@code StraightLine}）向けの
 * ゼロアロケーション座標評価インターフェース（共通・専用サーバー安全）。
 *
 * <p>{@code out[0] = Z}, {@code out[1] = X} の規約に従う。</p>
 */
public interface FastLineEvaluator {
    void crosstie$evalPoint(double ratio, double[] out);
}
