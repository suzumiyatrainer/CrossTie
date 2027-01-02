package net.suzumiya.crosstie.rail;

import jp.ngt.rtm.rail.util.RailMap;

import java.lang.reflect.Method;

/**
 * P2-T1: KaizPatchX の {@code RailTransitionResolver#findNearestPointAround} を
 * バニラ RTM 環境でも {@code NoClassDefFoundError} なしで呼び出すための隔離ブリッジ。
 */
public final class KaizPatchRailTransitionBridge {

    private static volatile boolean initialized = false;
    private static volatile Method findNearestPointAroundMethod;

    private KaizPatchRailTransitionBridge() {
    }

    private static void ensureInit() {
        if (initialized) {
            return;
        }
        synchronized (KaizPatchRailTransitionBridge.class) {
            if (initialized) {
                return;
            }
            try {
                Class<?> cls = Class.forName("jp.kaiz.kaizpatch.rtm.rail.util.RailTransitionResolver");
                findNearestPointAroundMethod = cls.getMethod(
                        "findNearestPointAround",
                        RailMap.class, int.class, int.class, double.class, double.class, float.class);
            } catch (Throwable ignored) {
                findNearestPointAroundMethod = null;
            } finally {
                initialized = true;
            }
        }
    }

    public static int findNearestPointAround(
            RailMap map, int split, int prevPosIndex, double px, double pz, float speed) {
        ensureInit();
        Method m = findNearestPointAroundMethod;
        if (m != null) {
            try {
                Object res = m.invoke(null, map, Integer.valueOf(split), Integer.valueOf(prevPosIndex),
                        Double.valueOf(px), Double.valueOf(pz), Float.valueOf(speed));
                if (res instanceof Integer) {
                    return ((Integer) res).intValue();
                }
            } catch (Throwable ignored) {
            }
        }
        return map.getNearlestPoint(split, px, pz);
    }
}
