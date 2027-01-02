package net.suzumiya.crosstie.client.hud;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import jp.ngt.rtm.rail.TileEntityLargeRailBase;
import jp.ngt.rtm.rail.TileEntityLargeRailCore;
import jp.ngt.rtm.rail.TileEntityLargeRailSwitchCore;
import jp.ngt.rtm.rail.util.RailMap;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.MathHelper;
import net.minecraft.util.MovingObjectPosition;
import net.minecraft.world.World;

/**
 * SRBX（SuperRailBuilderX）とほぼ同一の取得・算出ルートでレール指標を計算する純粋ヘルパー。
 * 読み取り専用であり、ワールドや TileEntity の状態を一切変更しない。
 */
@SideOnly(Side.CLIENT)
public final class RailMetricsCalculator {

    /** SRB3 / SRBX 準拠の直線判定半径しきい値 (m) */
    public static final double MAX_CURVE_RADIUS = 9999.0D;

    private RailMetricsCalculator() {
    }

    public static final class RailTarget {
        public final TileEntityLargeRailCore core;
        public final RailMap railMap;
        public final int railMapIndex;
        public final int totalRailMaps;
        public final boolean isSwitch;
        public final int split;
        public final int nearestIndex;

        public RailTarget(TileEntityLargeRailCore core, RailMap railMap, int railMapIndex, int totalRailMaps,
                boolean isSwitch, int split, int nearestIndex) {
            this.core = core;
            this.railMap = railMap;
            this.railMapIndex = railMapIndex;
            this.totalRailMaps = totalRailMaps;
            this.isSwitch = isSwitch;
            this.split = split;
            this.nearestIndex = nearestIndex;
        }
    }

    public static final class RailMetrics {
        public final double length;
        public final double radius;
        public final double gradientPermille;
        public final double cantDegrees;
        public final long cantMm;
        public final double height;
        public final boolean isSwitch;
        public final int railMapIndex;
        public final int totalRailMaps;

        public RailMetrics(double length, double radius, double gradientPermille, double cantDegrees, long cantMm,
                double height, boolean isSwitch, int railMapIndex, int totalRailMaps) {
            this.length = length;
            this.radius = radius;
            this.gradientPermille = gradientPermille;
            this.cantDegrees = cantDegrees;
            this.cantMm = cantMm;
            this.height = height;
            this.isSwitch = isSwitch;
            this.railMapIndex = railMapIndex;
            this.totalRailMaps = totalRailMaps;
        }
    }

    /**
     * SRBX の {@code NGTOBuilderUtil.getRailMapAt} に準拠して視線先のレールと注目位置を特定する。
     */
    public static RailTarget resolveTarget(World world, MovingObjectPosition mop) {
        if (world == null || mop == null || mop.typeOfHit != MovingObjectPosition.MovingObjectType.BLOCK
                || mop.hitVec == null) {
            return null;
        }

        TileEntity tile = world.getTileEntity(mop.blockX, mop.blockY, mop.blockZ);
        TileEntityLargeRailCore core = null;
        if (tile instanceof TileEntityLargeRailCore) {
            core = (TileEntityLargeRailCore) tile;
        } else if (tile instanceof TileEntityLargeRailBase) {
            core = ((TileEntityLargeRailBase) tile).getRailCore();
        }
        if (core == null) {
            return null;
        }

        double hitX = mop.hitVec.xCoord;
        double hitZ = mop.hitVec.zCoord;

        if (core instanceof TileEntityLargeRailSwitchCore) {
            RailMap[] maps = core.getAllRailMaps();
            if (maps == null || maps.length == 0) {
                return null;
            }
            double bestDistSq = Double.POSITIVE_INFINITY;
            int bestMapIdx = -1;
            int bestSplit = 2;
            int bestNearest = 0;
            RailMap bestMap = null;

            for (int i = 0; i < maps.length; i++) {
                RailMap rm = maps[i];
                if (rm == null) {
                    continue;
                }
                double len = rm.getLength();
                if (!Double.isFinite(len) || len <= 0.0D) {
                    continue;
                }
                int split = Math.max(2, (int) Math.floor(len * 2.0D));
                int nearestIdx = rm.getNearlestPoint(split, hitX, hitZ);
                double[] posZX = rm.getRailPos(split, nearestIdx);
                if (posZX == null || posZX.length < 2) {
                    continue;
                }
                double dx = posZX[1] - hitX;
                double dz = posZX[0] - hitZ;
                double distSq = dx * dx + dz * dz;
                if (distSq < bestDistSq) {
                    bestDistSq = distSq;
                    bestMapIdx = i;
                    bestSplit = split;
                    bestNearest = nearestIdx;
                    bestMap = rm;
                }
            }

            if (bestMap == null) {
                return null;
            }
            return new RailTarget(core, bestMap, bestMapIdx, maps.length, true, bestSplit, bestNearest);
        } else {
            RailMap rm = core.getRailMap(null);
            if (rm == null) {
                return null;
            }
            double len = rm.getLength();
            if (!Double.isFinite(len) || len <= 0.0D) {
                return null;
            }
            int split = Math.max(2, (int) Math.floor(len * 2.0D));
            int nearestIdx = rm.getNearlestPoint(split, hitX, hitZ);
            return new RailTarget(core, rm, 0, 1, false, split, nearestIdx);
        }
    }

    /**
     * SRBX の {@code render_cant_formatter.js} / {@code render_builder1.js} 準拠で各指標を算出する。
     */
    public static RailMetrics calculate(RailTarget target, int gaugeMm) {
        RailMap rm = target.railMap;
        double length = rm.getLength();
        int split = target.split;
        int at = target.nearestIndex;

        int sample = Math.max(1, (int) Math.floor(split * 0.02D));
        int from = Math.max(0, at - sample);
        int to = Math.min(split, at + sample);
        if (to == from) {
            if (from > 0) {
                from--;
            } else if (to < split) {
                to++;
            }
        }

        // 曲率半径 R: 1 個のレールの塊全体（自動分割レールは分割前の元 RailMap）の全長と総旋回角から算出
        RailMap wholeMap = resolveWholeRailMap(rm);
        double radius = computeWholeCurveRadius(wholeMap);

        // 勾配 (‰)
        double arc = Math.max(0.001D, (length * (to - from)) / (double) split);
        double yFrom = rm.getRailHeight(split, from);
        double yTo = rm.getRailHeight(split, to);
        double dy = yTo - yFrom;
        double permille = 0.0D;
        double horizSq = arc * arc - dy * dy;
        double horizArc = horizSq > 1.0e-6D ? Math.sqrt(horizSq) : arc;
        if (horizArc > 1.0e-4D) {
            permille = (dy / horizArc) * 1000.0D;
            if (Math.abs(permille) < 0.05D) {
                permille = 0.0D;
            }
        }

        // カント (角度 + 基準軌間 mm 換算)
        double cantDeg = rm.getRailRoll(split, at);
        int safeGauge = gaugeMm > 0 ? gaugeMm : 1067;
        long cantMm = Math.round(safeGauge * Math.sin(Math.toRadians(Math.abs(cantDeg))));

        // レール高さ (Y)
        double height = rm.getRailHeight(split, at);

        return new RailMetrics(length, radius, permille, cantDeg, cantMm, height, target.isSwitch, target.railMapIndex,
                target.totalRailMaps);
    }

    /**
     * 自動分割された {@code RailMapSection} の場合は分割前の元 {@code RailMapBasic}（塊全体）を返す。
     */
    private static RailMap resolveWholeRailMap(RailMap rm) {
        if (rm == null) {
            return null;
        }
        try {
            if (rm instanceof jp.kaiz.kaizpatch.rtm.rail.util.RailMapSection) {
                RailMap source = ((jp.kaiz.kaizpatch.rtm.rail.util.RailMapSection) rm).getSource();
                if (source != null) {
                    return source;
                }
            }
        } catch (Throwable ignored) {
            // KaizPatchX 非搭載環境でも安全にフォールバック
        }
        return rm;
    }

    /**
     * 1 個のレールの塊全体の全長と累積旋回角から代表曲率半径 R (m) を算出する。
     */
    private static double computeWholeCurveRadius(RailMap wholeMap) {
        if (wholeMap == null) {
            return Double.POSITIVE_INFINITY;
        }
        double wholeLength = wholeMap.getLength();
        if (!Double.isFinite(wholeLength) || wholeLength <= 0.001D) {
            return Double.POSITIVE_INFINITY;
        }
        int steps = Math.max(8, Math.min(256, (int) Math.ceil(wholeLength)));
        double prevYaw = wholeMap.getRailYaw(steps, 0);
        double totalYawDeg = 0.0D;
        for (int i = 1; i <= steps; i++) {
            double curYaw = wholeMap.getRailYaw(steps, i);
            totalYawDeg += MathHelper.wrapAngleTo180_double(curYaw - prevYaw);
            prevYaw = curYaw;
        }
        if (Math.abs(totalYawDeg) >= 0.0001D) {
            double r = Math.abs(wholeLength / Math.toRadians(totalYawDeg));
            if (Double.isFinite(r) && r > 0.0D && r < MAX_CURVE_RADIUS) {
                return r;
            }
        }
        return Double.POSITIVE_INFINITY;
    }

    /**
     * HUD 表示用の 1 行文字列へ整形する。
     */
    public static String formatHudLine(RailMetrics m) {
        StringBuilder sb = new StringBuilder(64);
        if (m.isSwitch) {
            sb.append('[').append(m.railMapIndex + 1).append('/').append(m.totalRailMaps).append("] ");
        }
        sb.append(String.format("L: %.2fm | ", m.length));
        if (Double.isInfinite(m.radius)) {
            sb.append("R: \u221e | ");
        } else {
            sb.append(String.format("R: %.1fm | ", m.radius));
        }
        if (Math.abs(m.gradientPermille) < 0.05D) {
            sb.append("0.0\u2030 | ");
        } else {
            sb.append(String.format("%+.1f\u2030 | ", m.gradientPermille));
        }
        sb.append(String.format("C: %.1f\u00b0(%dmm)", m.cantDegrees, m.cantMm));
        return sb.toString();
    }
}
