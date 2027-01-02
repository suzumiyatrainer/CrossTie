package net.suzumiya.crosstie.rail;

import jp.ngt.rtm.rail.util.RailMap;
import jp.ngt.rtm.rail.util.RailMapBasic;
import jp.ngt.rtm.rail.util.RailMapSwitch;

/**
 * P2-T1: スライディング 3 点ウィンドウ＋インプレース精密化による
 * ゼロアロケーション＆0-ULP ビット一致のレール探索ヘルパ（共通・専用サーバー安全）。
 */
public final class RailPosSearchHelper {

    private RailPosSearchHelper() {
    }

    /**
     * 安全に高速座標評価できる {@link RailMap} かどうかを返す。
     * {@code RailMapSlope}（{@code lineHorizontal == null}）や {@code RailMapTurntable}（{@code recreateLine()}）を
     * 確実に除外し、フォールバックさせる。
     */
    public static boolean isDirectFastRailMap(RailMap map) {
        if (map == null) {
            return false;
        }
        Class<?> cls = map.getClass();
        return cls == RailMapBasic.class || cls == RailMapSwitch.class;
    }

    public static void evalRailPos(RailMap map, int split, int index, double[] out) {
        if (map instanceof FastRailPosEvaluator && isDirectFastRailMap(map)) {
            ((FastRailPosEvaluator) map).crosstie$evalRailPos(split, index, out);
            return;
        }
        if (map instanceof FastRailPosEvaluator && !(map instanceof RailMapBasic)) {
            ((FastRailPosEvaluator) map).crosstie$evalRailPos(split, index, out);
            return;
        }
        double[] p = map.getRailPos(split, index);
        out[0] = p[0];
        out[1] = p[1];
    }

    public static int selectStep(int width) {
        if (width <= 48) {
            return 1;
        }
        if (width <= 512) {
            return 16;
        }
        if (width <= 2048) {
            return 24;
        }
        return 32;
    }

    private static boolean hasSignChangeOrZero(double a, double b) {
        return a == 0.0D || b == 0.0D || (a < 0.0D && b > 0.0D) || (a > 0.0D && b < 0.0D);
    }

    /**
     * 追従台車（{@code EntityBogie#updateBogiePos} 等）向けに、基準点からの距離が
     * {@code trainLength} に最も近いインデックスを 0-byte alloc で探索する。
     */
    public static int findTrailingBogieIndex(
            RailMap map,
            int split,
            int indexMin,
            int indexMax,
            double originX,
            double originZ,
            double dySq,
            float trainLength,
            double[] workBuf) {
        if (map == null || split <= 0 || indexMin > indexMax) {
            return Math.max(0, indexMin);
        }
        double tlSq = (double) (trainLength * trainLength);
        int width = indexMax - indexMin;
        int step = selectStep(width);

        if (step <= 1) {
            int bestIdx = indexMin;
            double bestDif = Double.MAX_VALUE;
            for (int j = indexMin; j <= indexMax; j++) {
                evalRailPos(map, split, j, workBuf);
                double dx = workBuf[1] - originX;
                double dz = workBuf[0] - originZ;
                double distSq = ((dx * dx + dySq) + dz * dz);
                double d = Math.abs(distSq - tlSq);
                if (d < bestDif || (d == bestDif && j < bestIdx)) {
                    bestDif = d;
                    bestIdx = j;
                }
            }
            return bestIdx;
        }

        int halfStep = step >>> 1;
        int bestIdx = indexMin;
        double bestDif = Double.MAX_VALUE;
        int refinedUpTo = indexMin - 1;

        int iPrev2 = -1;
        double dPrev2 = Double.MAX_VALUE;

        int iPrev1 = indexMin;
        evalRailPos(map, split, iPrev1, workBuf);
        double dx1 = workBuf[1] - originX;
        double dz1 = workBuf[0] - originZ;
        double hPrev1 = (((dx1 * dx1 + dySq) + dz1 * dz1) - tlSq);
        double dPrev1 = Math.abs(hPrev1);
        if (dPrev1 < bestDif) {
            bestDif = dPrev1;
            bestIdx = iPrev1;
        }

        while (iPrev1 < indexMax) {
            int next = iPrev1 + step;
            int iCurr = (indexMax - next < halfStep) ? indexMax : Math.min(indexMax, next);

            evalRailPos(map, split, iCurr, workBuf);
            double dx = workBuf[1] - originX;
            double dz = workBuf[0] - originZ;
            double hCurr = (((dx * dx + dySq) + dz * dz) - tlSq);
            double dCurr = Math.abs(hCurr);
            if (dCurr < bestDif || (dCurr == bestDif && iCurr < bestIdx)) {
                bestDif = dCurr;
                bestIdx = iCurr;
            }

            boolean signCross = hasSignChangeOrZero(hPrev1, hCurr);
            boolean localMin = (iPrev2 >= 0) && (dPrev1 <= dPrev2) && (dPrev1 <= dCurr);
            if (signCross || localMin) {
                int lo = signCross ? iPrev1 : iPrev2;
                int hi = iCurr;
                if (lo <= refinedUpTo) {
                    lo = refinedUpTo + 1;
                }
                for (int j = lo; j <= hi; j++) {
                    evalRailPos(map, split, j, workBuf);
                    double rdx = workBuf[1] - originX;
                    double rdz = workBuf[0] - originZ;
                    double rd = Math.abs(((rdx * rdx + dySq) + rdz * rdz) - tlSq);
                    if (rd < bestDif || (rd == bestDif && j < bestIdx)) {
                        bestDif = rd;
                        bestIdx = j;
                    }
                }
                if (hi > refinedUpTo) {
                    refinedUpTo = hi;
                }
            }

            iPrev2 = iPrev1;
            dPrev2 = dPrev1;
            iPrev1 = iCurr;
            hPrev1 = hCurr;
            dPrev1 = dCurr;
        }

        // 最終端点近傍の局所極小も取りこぼさず精査
        if (iPrev2 >= 0 && dPrev1 <= dPrev2) {
            int lo = Math.max(iPrev2, refinedUpTo + 1);
            for (int j = lo; j <= indexMax; j++) {
                evalRailPos(map, split, j, workBuf);
                double rdx = workBuf[1] - originX;
                double rdz = workBuf[0] - originZ;
                double rd = Math.abs(((rdx * rdx + dySq) + rdz * rdz) - tlSq);
                if (rd < bestDif || (rd == bestDif && j < bestIdx)) {
                    bestDif = rd;
                    bestIdx = j;
                }
            }
        }

        return bestIdx;
    }

    /**
     * 対象座標 {@code (targetX, targetZ)} に最も近いレールインデックスを 0-byte alloc で探索する。
     */
    public static int findNearestIndex(
            RailMap map,
            int split,
            int indexMin,
            int indexMax,
            double targetX,
            double targetZ,
            double[] workBuf) {
        if (map == null || split <= 0 || indexMin > indexMax) {
            return -1;
        }
        int width = indexMax - indexMin;
        if (width <= 48) {
            return scanNearestRange(map, split, indexMin, indexMax, targetX, targetZ, workBuf, -1, Double.MAX_VALUE);
        }

        // 超長大区間（> 4096）は 2 階層粗探索（step=64 → 局所精査）
        if (width > 4096) {
            int coarseStep = 64;
            int halfCoarse = coarseStep >>> 1;
            int bestIdx = indexMin;
            double bestDist = Double.MAX_VALUE;
            int refinedUpTo = indexMin - 1;

            int iPrev2 = -1;
            double dPrev2 = Double.MAX_VALUE;
            int iPrev1 = indexMin;
            evalRailPos(map, split, iPrev1, workBuf);
            double dPrev1 = distSqXZ(workBuf, targetX, targetZ);
            if (dPrev1 < bestDist) {
                bestDist = dPrev1;
                bestIdx = iPrev1;
            }

            while (iPrev1 < indexMax) {
                int next = iPrev1 + coarseStep;
                int iCurr = (indexMax - next < halfCoarse) ? indexMax : Math.min(indexMax, next);
                evalRailPos(map, split, iCurr, workBuf);
                double dCurr = distSqXZ(workBuf, targetX, targetZ);
                if (dCurr < bestDist || (dCurr == bestDist && iCurr < bestIdx)) {
                    bestDist = dCurr;
                    bestIdx = iCurr;
                }
                if (iPrev2 >= 0 && dPrev1 <= dPrev2 && dPrev1 <= dCurr) {
                    int lo = Math.max(iPrev2, refinedUpTo + 1);
                    int sub = findNearestSingleLevel(map, split, lo, iCurr, 16, targetX, targetZ, workBuf);
                    if (sub >= 0) {
                        evalRailPos(map, split, sub, workBuf);
                        double sd = distSqXZ(workBuf, targetX, targetZ);
                        if (sd < bestDist || (sd == bestDist && sub < bestIdx)) {
                            bestDist = sd;
                            bestIdx = sub;
                        }
                    }
                    if (iCurr > refinedUpTo) {
                        refinedUpTo = iCurr;
                    }
                }
                iPrev2 = iPrev1;
                dPrev2 = dPrev1;
                iPrev1 = iCurr;
                dPrev1 = dCurr;
            }

            // 始端・終端境界を確実にチェック
            int headEnd = Math.min(indexMax, indexMin + coarseStep);
            int headBest = scanNearestRange(map, split, indexMin, headEnd, targetX, targetZ, workBuf, bestIdx, bestDist);
            if (headBest != bestIdx) {
                evalRailPos(map, split, headBest, workBuf);
                bestDist = distSqXZ(workBuf, targetX, targetZ);
                bestIdx = headBest;
            }
            int tailStart = Math.max(indexMin, indexMax - coarseStep);
            return scanNearestRange(map, split, tailStart, indexMax, targetX, targetZ, workBuf, bestIdx, bestDist);
        }

        return findNearestSingleLevel(map, split, indexMin, indexMax, selectStep(width), targetX, targetZ, workBuf);
    }

    private static int findNearestSingleLevel(
            RailMap map,
            int split,
            int indexMin,
            int indexMax,
            int step,
            double targetX,
            double targetZ,
            double[] workBuf) {
        if (step <= 1 || indexMax - indexMin <= 48) {
            return scanNearestRange(map, split, indexMin, indexMax, targetX, targetZ, workBuf, -1, Double.MAX_VALUE);
        }
        int halfStep = step >>> 1;
        int bestIdx = indexMin;
        double bestDist = Double.MAX_VALUE;
        int refinedUpTo = indexMin - 1;

        int iPrev2 = -1;
        double dPrev2 = Double.MAX_VALUE;
        int iPrev1 = indexMin;
        evalRailPos(map, split, iPrev1, workBuf);
        double dPrev1 = distSqXZ(workBuf, targetX, targetZ);
        if (dPrev1 < bestDist) {
            bestDist = dPrev1;
            bestIdx = iPrev1;
        }

        while (iPrev1 < indexMax) {
            int next = iPrev1 + step;
            int iCurr = (indexMax - next < halfStep) ? indexMax : Math.min(indexMax, next);
            evalRailPos(map, split, iCurr, workBuf);
            double dCurr = distSqXZ(workBuf, targetX, targetZ);
            if (dCurr < bestDist || (dCurr == bestDist && iCurr < bestIdx)) {
                bestDist = dCurr;
                bestIdx = iCurr;
            }

            if (iPrev2 >= 0 && dPrev1 <= dPrev2 && dPrev1 <= dCurr) {
                int lo = Math.max(iPrev2, refinedUpTo + 1);
                for (int j = lo; j <= iCurr; j++) {
                    evalRailPos(map, split, j, workBuf);
                    double rd = distSqXZ(workBuf, targetX, targetZ);
                    if (rd < bestDist || (rd == bestDist && j < bestIdx)) {
                        bestDist = rd;
                        bestIdx = j;
                    }
                }
                if (iCurr > refinedUpTo) {
                    refinedUpTo = iCurr;
                }
            }

            iPrev2 = iPrev1;
            dPrev2 = dPrev1;
            iPrev1 = iCurr;
            dPrev1 = dCurr;
        }

        // 始端・終端の境界付近も必ず精密確認
        int headEnd = Math.min(indexMax, indexMin + step);
        bestIdx = scanNearestRange(map, split, indexMin, headEnd, targetX, targetZ, workBuf, bestIdx, bestDist);
        evalRailPos(map, split, bestIdx, workBuf);
        bestDist = distSqXZ(workBuf, targetX, targetZ);
        int tailStart = Math.max(indexMin, indexMax - step);
        return scanNearestRange(map, split, tailStart, indexMax, targetX, targetZ, workBuf, bestIdx, bestDist);
    }

    private static int scanNearestRange(
            RailMap map,
            int split,
            int lo,
            int hi,
            double targetX,
            double targetZ,
            double[] workBuf,
            int bestIdx,
            double bestDist) {
        int curBest = bestIdx;
        double curDist = bestDist;
        for (int j = lo; j <= hi; j++) {
            evalRailPos(map, split, j, workBuf);
            double d = distSqXZ(workBuf, targetX, targetZ);
            if (d < curDist || (d == curDist && (curBest < 0 || j < curBest))) {
                curDist = d;
                curBest = j;
            }
        }
        return curBest;
    }

    private static double distSqXZ(double[] pos, double targetX, double targetZ) {
        double dx = targetX - pos[1];
        double dz = targetZ - pos[0];
        return dx * dx + dz * dz;
    }
}
