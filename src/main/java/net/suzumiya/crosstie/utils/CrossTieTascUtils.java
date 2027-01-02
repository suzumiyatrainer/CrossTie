package net.suzumiya.crosstie.utils;

import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.Map;
import jp.ngt.rtm.entity.train.EntityTrainBase;
import jp.ngt.rtm.modelpack.cfg.TrainConfig;
import jp.ngt.rtm.modelpack.modelset.ModelSetVehicleBase;
import jp.ngt.rtm.modelpack.state.DataMap;
import net.minecraft.world.World;

public final class CrossTieTascUtils {

    private static final double KMH_PER_MTICK = 72.0;
    private static final double INV_72 = 1.0 / 72.0;
    private static final double MANUAL_ACCEL_MIN_STOP_DIST = 1.5;
    private static final int NOTCH_CHANGE_COOLDOWN_TICKS = 10; // 通常制御時の最小ノッチ保持時間 (0.5秒)

    private static final String KEY_ENABLE = "suzuTascEnable";
    private static final String KEY_START_TICK = "suzuTascStartTick";
    private static final String KEY_ORIGIN_X = "suzuTascOriginX";
    private static final String KEY_ORIGIN_Y = "suzuTascOriginY";
    private static final String KEY_ORIGIN_Z = "suzuTascOriginZ";
    private static final String KEY_INITIAL_DIST = "suzuTascInitialDist";
    private static final String KEY_LAST_X = "suzuTascLastX";
    private static final String KEY_LAST_Y = "suzuTascLastY";
    private static final String KEY_LAST_Z = "suzuTascLastZ";
    private static final String KEY_TARGET_DIST = "suzuTascTargetDist";
    private static final String KEY_HAS_TARGET = "suzuTascHasTarget";
    private static final String KEY_HAS_TARGET_Y = "suzuTascHasTargetY";
    private static final String KEY_TARGET_X = "suzuTascTargetX";
    private static final String KEY_TARGET_Y = "suzuTascTargetY";
    private static final String KEY_TARGET_Z = "suzuTascTargetZ";
    private static final String KEY_LAG_TICKS = "suzuTascLagTicks";
    private static final String KEY_LIMIT_ENABLE = "suzuLimitEnable";
    private static final String KEY_LIMIT_SPEED = "suzuLimitSpeed";
    private static final String KEY_LIMIT_DIST = "suzuLimitDist";
    private static final String KEY_SPCS_DONE = "suzuSpcsDone";
    private static final String KEY_P_NOTCH = "suzu_pNotch";
    private static final String KEY_B_NOTCH = "suzu_bNotch";

    private static final double[] DEFAULT_DECELS = {
        0.0, 0.00025, 0.00020832, 0.00048608, 0.00083328, 0.0013888, 0.00194432, 0.0024304, 0.00291456
    };
    private static final DecelProfile DEFAULT_PROFILE = new DecelProfile(DEFAULT_DECELS, 8);

    // ゼロボクシング・ポインタ比較の超高速キャッシュ (サーバーメインスレッド専用)
    private static final IdentityHashMap<ModelSetVehicleBase<TrainConfig>, DecelProfile> DECEL_CACHE = new IdentityHashMap<>(32);
    private static final IdentityHashMap<EntityTrainBase, TascSession> SESSIONS = new IdentityHashMap<>(16);

    private CrossTieTascUtils() {}

    /** ワールド停止・アンロード時にセッションとプロファイルキャッシュを解放する。 */
    public static void clearSessionCaches() {
        SESSIONS.clear();
        DECEL_CACHE.clear();
    }

    private static final class DecelProfile {
        final double[] decels;
        final int maxCommon;
        final int preferredMax;
        final double tascDecelProfile;
        final double inv2TascDecel;
        final double maxCommonDecel;
        final double spcsMaintainDecel;
        final double twoA;
        final double eightA;
        final double sixtyFourA2;

        DecelProfile(double[] decels, int maxCommon) {
            this.decels = decels;
            this.maxCommon = maxCommon;
            // 通常優先ブレーキをB2〜B3プロファイルに設定
            this.preferredMax = Math.min(3, maxCommon);
            this.tascDecelProfile = decels[this.preferredMax];
            this.inv2TascDecel = (this.tascDecelProfile > 0.0) ? (0.5 / this.tascDecelProfile) : 0.0;
            this.maxCommonDecel = decels[maxCommon];
            this.spcsMaintainDecel = decels[Math.min(1, maxCommon)];
            this.twoA = 2.0 * this.tascDecelProfile;
            this.eightA = 8.0 * this.tascDecelProfile;
            this.sixtyFourA2 = 64.0 * this.tascDecelProfile * this.tascDecelProfile;
        }
    }

    private static final class TascSession {
        int startTick;
        boolean hasOrigin;
        double initialDist;
        double prevX;
        double prevY;
        double prevZ;
        double traveledDist;
        double traveledComp; // Kahan summation compensation

        boolean hasFixedTarget;
        boolean hasTargetY;
        double fixedTargetX;
        double fixedTargetY;
        double fixedTargetZ;
        boolean hasMoveDir;
        boolean nearTarget;
        double dirX;
        double dirY;
        double dirZ;
        double lagCompensationTicks;

        boolean hasSpcsLimit;
        double limitDist;
        double limSpeed;
        boolean spcsDone;

        ModelSetVehicleBase<TrainConfig> cachedModelSet;
        DecelProfile cachedProfile;

        boolean hasLastOutput;
        int lastOutputNotch;
        int lastNotchChangeTick;
        int manualPowerNotch;
        int manualBrakeNotch;

        void initFromDataMap(EntityTrainBase train, DataMap dataMap, int startTick) {
            this.startTick = startTick;
            double originX = dataMap.getDouble(KEY_ORIGIN_X);
            double originY = dataMap.getDouble(KEY_ORIGIN_Y);
            double originZ = dataMap.getDouble(KEY_ORIGIN_Z);
            double initDist = dataMap.getDouble(KEY_INITIAL_DIST);

            // 旧スクリプト互換フォールバック (origin未設定時はLastX/Y/ZとTargetDistを使用)
            if (startTick == 0 && originX == 0.0 && originY == 0.0 && originZ == 0.0) {
                this.hasOrigin = false;
                this.prevX = dataMap.getDouble(KEY_LAST_X);
                this.prevY = dataMap.getDouble(KEY_LAST_Y);
                this.prevZ = dataMap.getDouble(KEY_LAST_Z);
                this.initialDist = dataMap.getDouble(KEY_TARGET_DIST);
            } else {
                this.hasOrigin = true;
                this.prevX = originX;
                this.prevY = originY;
                this.prevZ = originZ;
                this.initialDist = (initDist > 0.0) ? initDist : dataMap.getDouble(KEY_TARGET_DIST);
            }

            this.traveledDist = 0.0;
            this.traveledComp = 0.0;

            this.hasFixedTarget = dataMap.getBoolean(KEY_HAS_TARGET);
            if (this.hasFixedTarget) {
                this.fixedTargetX = dataMap.getDouble(KEY_TARGET_X);
                this.hasTargetY = dataMap.getBoolean(KEY_HAS_TARGET_Y);
                this.fixedTargetY = this.hasTargetY ? dataMap.getDouble(KEY_TARGET_Y) : train.posY;
                this.fixedTargetZ = dataMap.getDouble(KEY_TARGET_Z);
            } else {
                this.hasTargetY = false;
                this.fixedTargetX = 0.0;
                this.fixedTargetY = 0.0;
                this.fixedTargetZ = 0.0;
            }
            this.hasMoveDir = false;
            this.nearTarget = false;
            this.dirX = 0.0;
            this.dirY = 0.0;
            this.dirZ = 0.0;

            double lagTicks = dataMap.getDouble(KEY_LAG_TICKS);
            this.lagCompensationTicks = (lagTicks > 0.0) ? lagTicks : 0.0;

            boolean explicitLimitFlag = dataMap.contains(KEY_LIMIT_ENABLE);
            if (explicitLimitFlag && !dataMap.getBoolean(KEY_LIMIT_ENABLE)) {
                this.hasSpcsLimit = false;
                this.limitDist = 0.0;
                this.limSpeed = 0.0;
                this.spcsDone = false;
            } else if (dataMap.contains(KEY_LIMIT_DIST) && dataMap.contains(KEY_LIMIT_SPEED)) {
                double ld = dataMap.getDouble(KEY_LIMIT_DIST);
                double ls = dataMap.getDouble(KEY_LIMIT_SPEED);
                if (ld > 0.0 && ls > 0.0) {
                    this.hasSpcsLimit = true;
                    this.limitDist = ld;
                    this.limSpeed = ls;
                    this.spcsDone = dataMap.getBoolean(KEY_SPCS_DONE);
                } else {
                    this.hasSpcsLimit = false;
                    this.limitDist = 0.0;
                    this.limSpeed = 0.0;
                    this.spcsDone = false;
                }
            } else {
                this.hasSpcsLimit = false;
                this.limitDist = 0.0;
                this.limSpeed = 0.0;
                this.spcsDone = false;
            }

            this.hasLastOutput = false;
            this.lastOutputNotch = 0;
            this.lastNotchChangeTick = -NOTCH_CHANGE_COOLDOWN_TICKS;
            this.manualPowerNotch = 0;
            this.manualBrakeNotch = 0;
        }
    }

    private static DecelProfile resolveProfile(ModelSetVehicleBase<TrainConfig> modelSet) {
        if (modelSet == null) return DEFAULT_PROFILE;
        DecelProfile profile = DECEL_CACHE.get(modelSet);
        if (profile != null) return profile;

        TrainConfig cfg = modelSet.getConfig();
        if (cfg != null && cfg.deccelerations != null && cfg.deccelerations.length > 0) {
            float[] configDecels = cfg.deccelerations;
            int len = configDecels.length;
            double[] newDecels = new double[len];
            for (int k = 0; k < len; k++) {
                float v = configDecels[k];
                newDecels[k] = (v < 0.0F) ? (double) (-v) : (double) v;
            }
            profile = new DecelProfile(newDecels, len - 1);
        } else {
            profile = DEFAULT_PROFILE;
        }
        DECEL_CACHE.put(modelSet, profile);
        return profile;
    }

    private static void pruneDeadSessions() {
        Iterator<Map.Entry<EntityTrainBase, TascSession>> it = SESSIONS.entrySet().iterator();
        while (it.hasNext()) {
            EntityTrainBase t = it.next().getKey();
            if (t == null || t.isDead) {
                it.remove();
            }
        }
    }

    public static void processTasc(Object entityObj, Object dataMapObj) {
        if (!(entityObj instanceof EntityTrainBase)) return;
        EntityTrainBase train = (EntityTrainBase) entityObj;
        World world = train.worldObj;
        if (world == null || world.isRemote) return;

        DataMap dataMap;
        if (dataMapObj instanceof DataMap) {
            dataMap = (DataMap) dataMapObj;
        } else {
            dataMap = train.getResourceState().getDataMap();
            if (dataMap == null) return;
        }

        if (!dataMap.getBoolean(KEY_ENABLE)) {
            if (!SESSIONS.isEmpty()) {
                SESSIONS.remove(train);
            }
            return;
        }

        // セッション取得・新規enable検知
        int startTick = dataMap.getInt(KEY_START_TICK);
        TascSession session = SESSIONS.get(train);
        if (session == null) {
            if (SESSIONS.size() >= 64) {
                pruneDeadSessions();
            }
            session = new TascSession();
            session.initFromDataMap(train, dataMap, startTick);
            SESSIONS.put(train, session);
        } else if (session.startTick != startTick) {
            session.initFromDataMap(train, dataMap, startTick);
        }

        // 減速プロファイル解決 (セッション内キャッシュでMapルックアップ回避)
        ModelSetVehicleBase<TrainConfig> modelSet = train.getModelSet();
        DecelProfile profile = session.cachedProfile;
        if (profile == null || session.cachedModelSet != modelSet) {
            profile = resolveProfile(modelSet);
            session.cachedModelSet = modelSet;
            session.cachedProfile = profile;
        }

        int trainTick = train.ticksExisted;
        double speedMTick = train.getSpeed();
        if (speedMTick < 0.0) speedMTick = -speedMTick;
        double speedKMH = speedMTick * KMH_PER_MTICK;
        int curNotch = train.getNotch();

        // 電車の本当の中心部座標 (EntityTrainBase.posX/Y/Z) から毎tick厳密距離計算
        double curX = train.posX;
        double curY = train.posY;
        double curZ = train.posZ;

        double dx = curX - session.prevX;
        double dy = curY - session.prevY;
        double dz = curZ - session.prevZ;
        double distSq = dx * dx + dy * dy + dz * dz;
        double moveDist;
        if (distSq > 0.0 && distSq <= 100.0) {
            moveDist = Math.sqrt(distSq);
        } else {
            moveDist = 0.0;
        }

        session.prevX = curX;
        session.prevY = curY;
        session.prevZ = curZ;

        // 実移動ベクトルから正規化進行方向を更新 (yaw規約や進行方向に依存せず100%正確)
        if (moveDist > 1e-6) {
            double invMove = 1.0 / moveDist;
            session.dirX = dx * invMove;
            session.dirY = dy * invMove;
            session.dirZ = dz * invMove;
            session.hasMoveDir = true;
        }

        double stopDist;
        if (session.hasFixedTarget) {
            double tx = session.fixedTargetX - curX;
            double ty = session.hasTargetY ? (session.fixedTargetY - curY) : 0.0;
            double tz = session.fixedTargetZ - curZ;
            double targetDistSq = tx * tx + ty * ty + tz * tz;
            // 目標から半径1m以内に到達するまでは90°超カーブ等での通過誤判定をガード
            if (!session.nearTarget && targetDistSq <= 1.0) {
                session.nearTarget = true;
            }
            if (session.nearTarget && session.hasMoveDir) {
                double proj = tx * session.dirX + ty * session.dirY + tz * session.dirZ;
                if (proj <= 0.0) {
                    stopDist = 0.0;
                } else {
                    stopDist = Math.sqrt(targetDistSq);
                }
            } else {
                stopDist = Math.sqrt(targetDistSq);
            }
        } else {
            // Kahan補償加算により、enable時の起点座標から小数点10位以上の精度を維持して積算
            if (moveDist > 0.0) {
                double y = moveDist - session.traveledComp;
                double t = session.traveledDist + y;
                session.traveledComp = (t - session.traveledDist) - y;
                session.traveledDist = t;
            }
            stopDist = session.initialDist - session.traveledDist;
            if (stopDist < 0.0) stopDist = 0.0;
        }

        // 2.5tickディザリング同期 (HUD表示・他スクリプト連携用)
        int phase = trainTick % 5;
        boolean isSyncTick = (phase == 1 || phase == 3);
        if (isSyncTick) {
            dataMap.setDouble(KEY_LAST_X, curX, 2);
            dataMap.setDouble(KEY_LAST_Y, curY, 2);
            dataMap.setDouble(KEY_LAST_Z, curZ, 2);
            dataMap.setDouble(KEY_TARGET_DIST, stopDist, 2);
        }

        double[] decels = profile.decels;
        int maxCommon = profile.maxCommon;

        // 完全停止シーケンス
        if (speedMTick <= 0.00001
                || (speedKMH < 0.4 && stopDist <= 0.15)
                || (speedKMH < 1.0 && stopDist <= 0.25)
                || (speedKMH < 2.0 && stopDist <= 0.08)) {
            train.setTrainStateData(1, (byte) (-maxCommon));
            dataMap.setBoolean(KEY_ENABLE, false, 2);
            dataMap.setDouble(KEY_TARGET_DIST, 0.0, 2);
            dataMap.setBoolean(KEY_LIMIT_ENABLE, false, 2);
            dataMap.remove(KEY_LIMIT_SPEED, 2);
            dataMap.remove(KEY_LIMIT_DIST, 2);
            dataMap.setBoolean(KEY_SPCS_DONE, false, 2);
            SESSIONS.remove(train);
            return;
        }

        double speedSq = speedMTick * speedMTick;
        double tascCalcDist = stopDist
                + speedMTick * session.lagCompensationTicks
                + speedSq * speedMTick * 0.0108;
        if (tascCalcDist < 0.01) tascCalcDist = 0.01;

        double tascReqDecel = (0.5 * speedSq) / tascCalcDist;
        double tascDecelProfile = profile.tascDecelProfile;
        double idealTascDist = speedSq * profile.inv2TascDecel;
        double tascTriggerDist = idealTascDist + speedMTick * 8.0;

        // 現時点でのTASC安全パターン目標速度 (m/tick, B3プロファイル基準)
        double currentTargetSpeedMTick = Math.sqrt(profile.sixtyFourA2 + profile.twoA * stopDist) - profile.eightA;
        if (currentTargetSpeedMTick < 0.0) currentTargetSpeedMTick = 0.0;

        // SPCS独立処理ロジック
        double spcsReqDecel = 0.0;
        boolean spcsForceCoast = false;
        int spcsForcePowerNotch = 0;
        boolean isUrgent = false;

        if (session.hasSpcsLimit && session.limitDist > 0.0) {
            double limitDist = session.limitDist - moveDist;
            if (limitDist < 0.0) limitDist = 0.0;
            session.limitDist = limitDist;

            if (isSyncTick) {
                dataMap.setDouble(KEY_LIMIT_DIST, limitDist, 2);
            }

            double limSpeed = session.limSpeed;
            if (limSpeed > 0.0) {
                // 上書き操作の上限は「SPCS制限速度ちょうど」か「TASC目標速度」の低い方
                double spcsExactLimitMTick = limSpeed * INV_72;
                if (spcsExactLimitMTick < currentTargetSpeedMTick) {
                    currentTargetSpeedMTick = spcsExactLimitMTick;
                }

                double realTargetSpeed = limSpeed - 2.0;
                if (realTargetSpeed < 0.0) realTargetSpeed = 0.0;
                double adjustedLimitDist = limitDist - 10.0;
                if (adjustedLimitDist < 0.0) adjustedLimitDist = 0.0;
                double limMTick = realTargetSpeed * INV_72;

                if (!session.spcsDone) {
                    if (speedKMH <= realTargetSpeed) {
                        session.spcsDone = true;
                        dataMap.setBoolean(KEY_SPCS_DONE, true, 2);
                        spcsForceCoast = true;
                    } else {
                        double targetLimitDist = (adjustedLimitDist > 0.01) ? adjustedLimitDist : 0.01;
                        double limSq = limMTick * limMTick;
                        double idealSpcsDist = (speedSq - limSq) * profile.inv2TascDecel;
                        double spcsTriggerDist = idealSpcsDist + speedMTick * 6.0;

                        if (targetLimitDist > spcsTriggerDist) {
                            spcsForceCoast = true;
                        } else {
                            spcsReqDecel = (0.5 * (speedSq - limSq)) / targetLimitDist;
                            if (spcsReqDecel < tascDecelProfile) spcsReqDecel = tascDecelProfile;
                            if (spcsReqDecel > profile.maxCommonDecel) isUrgent = true;
                        }
                    }
                } else {
                    double speedDiff = speedKMH - realTargetSpeed;
                    if (speedDiff > 0.5) {
                        spcsReqDecel = profile.spcsMaintainDecel;
                    } else if (speedDiff < -0.5) {
                        spcsForceCoast = false;
                        spcsForcePowerNotch = 1;
                    } else {
                        spcsForceCoast = true;
                    }

                    double accelTriggerSpeed = limSpeed - 7.0;
                    if (speedKMH < accelTriggerSpeed) {
                        int allowedMaxPower = 0;
                        if (stopDist > 150.0) allowedMaxPower = 5;
                        else if (stopDist > 100.0) allowedMaxPower = 3;
                        else if (stopDist > 60.0) allowedMaxPower = 2;
                        else if (stopDist > 30.0) allowedMaxPower = 1;

                        if (allowedMaxPower > 0) {
                            spcsForceCoast = false;
                            double speedDeficit = realTargetSpeed - speedKMH;
                            int reqPower = (int) Math.ceil(speedDeficit * 0.8);
                            spcsForcePowerNotch = (reqPower < allowedMaxPower) ? reqPower : allowedMaxPower;
                        }
                    }
                }
            }
        } else if (session.spcsDone) {
            session.spcsDone = false;
            dataMap.setBoolean(KEY_SPCS_DONE, false, 2);
        }

        // 手動ノッチ割り込み・途中上書き検知 (加速・減速両対応)
        int playerPowerNotch = dataMap.getInt(KEY_P_NOTCH);
        int playerBrakeNotch = dataMap.getInt(KEY_B_NOTCH);

        if (!session.hasLastOutput || curNotch != session.lastOutputNotch) {
            if (curNotch > 0) {
                session.manualPowerNotch = curNotch;
                session.manualBrakeNotch = 0;
            } else if (curNotch == 0) {
                session.manualPowerNotch = 0;
                session.manualBrakeNotch = 0;
            } else {
                int absCur = -curNotch;
                int prevAutoBrake = (session.lastOutputNotch < 0) ? -session.lastOutputNotch : 0;
                session.manualPowerNotch = 0;
                if (!session.hasLastOutput || absCur > prevAutoBrake || session.manualBrakeNotch > 0) {
                    session.manualBrakeNotch = (absCur > maxCommon) ? maxCommon : absCur;
                }
            }
        }

        // 手動ブレーキのまま減速しすぎて目標座標より手前で止まりそうな場合は自動解除して惰行へ復帰
        if (session.manualBrakeNotch > 0 && stopDist > 3.0 && speedKMH < 5.0) {
            session.manualBrakeNotch = 0;
        }

        int requestedPowerNotch = (playerPowerNotch > session.manualPowerNotch)
                ? playerPowerNotch
                : session.manualPowerNotch;
        int requestedBrakeNotch = (playerBrakeNotch > session.manualBrakeNotch)
                ? playerBrakeNotch
                : session.manualBrakeNotch;

        // 目標速度(SPCS制限速度ちょうど or TASC目標速度の低い方)未満かつ安全停止距離外なら加速許可
        boolean canManualAccel = requestedPowerNotch > 0
                && requestedBrakeNotch <= 0
                && !isUrgent
                && stopDist > MANUAL_ACCEL_MIN_STOP_DIST
                && speedMTick < currentTargetSpeedMTick;

        int finalOutputNotch;
        if (canManualAccel) {
            finalOutputNotch = requestedPowerNotch;
        } else {
            // 目標速度到達・停止直前等で手動加速を自動終了し、TASC/SPCS制御へシームレス復帰
            if (session.manualPowerNotch > 0) {
                session.manualPowerNotch = 0;
            }

            int targetNotch = 0;
            if (spcsForcePowerNotch == 0 || requestedBrakeNotch > 0) {
                // 手動減速等で低速になった際も、停止位置近傍(5m以内)以外はtascTriggerDist到達まで制動を遅らせる
                double effectiveTascDecel = 0.0;
                if (stopDist <= tascTriggerDist
                        || (speedKMH <= 5.0 && stopDist <= 5.0)
                        || tascReqDecel > tascDecelProfile) {
                    effectiveTascDecel = tascReqDecel;
                }

                double finalReqDecel = (effectiveTascDecel > spcsReqDecel) ? effectiveTascDecel : spcsReqDecel;

                int curBrake = (curNotch < 0) ? -curNotch : 0;
                if (curBrake > maxCommon) curBrake = maxCommon;

                if (finalReqDecel > 0.000001) {
                    if (finalReqDecel > profile.maxCommonDecel) {
                        targetNotch = maxCommon;
                        isUrgent = true;
                    } else {
                        // ヒステリシス付きノッチ選択: 現在のブレーキ段が許容帯内ならそのまま維持してチャタリングを防止
                        boolean keepCurrent = false;
                        if (curBrake >= 1 && curBrake <= maxCommon) {
                            double curDecel = decels[curBrake];
                            double lowerBound = (curBrake == 1)
                                    ? (curDecel * 0.35)
                                    : (curDecel - Math.abs(curDecel - decels[curBrake - 1]) * 0.68);
                            double upperBound = (curBrake == maxCommon)
                                    ? profile.maxCommonDecel
                                    : (curDecel + Math.abs(decels[curBrake + 1] - curDecel) * 0.68);
                            if (finalReqDecel >= lowerBound && finalReqDecel <= upperBound) {
                                targetNotch = curBrake;
                                keepCurrent = true;
                            }
                        }

                        if (!keepCurrent) {
                            if (finalReqDecel <= decels[1] * 0.65 && curBrake == 0 && stopDist > 1.0) {
                                // 惰行中からB1を立ち上げる際はヒステリシス(0.65)を超えてから開始
                                targetNotch = 0;
                            } else if (finalReqDecel <= decels[1] * 0.35 && stopDist > 1.0) {
                                targetNotch = 0;
                            } else {
                                int bestNotch = 1;
                                double bestDiff = Math.abs(decels[1] - finalReqDecel);
                                for (int n = 2; n <= maxCommon; n++) {
                                    double diff = Math.abs(decels[n] - finalReqDecel);
                                    if (diff < bestDiff) {
                                        bestDiff = diff;
                                        bestNotch = n;
                                    }
                                }
                                targetNotch = bestNotch;
                            }
                        }
                    }

                    if (effectiveTascDecel > spcsReqDecel && speedKMH > 15.0) {
                        if (stopDist > (idealTascDist * 1.25 + 2.0)) {
                            targetNotch = (targetNotch > 2) ? (targetNotch - 2) : 0;
                        } else if (stopDist > (idealTascDist * 1.1 + 0.5)) {
                            targetNotch = (targetNotch > 1) ? (targetNotch - 1) : 0;
                        }
                    }
                } else if (spcsForceCoast) {
                    targetNotch = 0;
                }
            }

            boolean isManualBrakeDominant = requestedBrakeNotch > targetNotch;
            if (isManualBrakeDominant) {
                targetNotch = requestedBrakeNotch;
            }

            if (targetNotch == 0) {
                finalOutputNotch = (spcsForcePowerNotch > 0) ? spcsForcePowerNotch : 0;
            } else {
                int finalBrakeNotch = targetNotch;
                int absCurNotch = (curNotch < 0) ? -curNotch : curNotch;
                double releaseLimitDist = speedKMH * 0.22;
                if (releaseLimitDist < 25.0) releaseLimitDist = 25.0;

                // 手動ブレーキ上書き時は即座に応答させ、自動制御時のみディレイフィルタを適用
                if (!isUrgent && !isManualBrakeDominant && stopDist > releaseLimitDist) {
                    int notchDiff = finalBrakeNotch - absCurNotch;
                    if (notchDiff > 1) finalBrakeNotch = absCurNotch + 1;
                    else if (notchDiff < -1) finalBrakeNotch = absCurNotch - 1;
                }

                if (finalBrakeNotch > maxCommon) finalBrakeNotch = maxCommon;
                finalOutputNotch = -finalBrakeNotch;
            }

            // 非緊急かつ停止直前以外の通常制御時は、前回ノッチ変更からクールダウン内の±1段の微振動を抑制
            if (!isUrgent && !isManualBrakeDominant && session.hasLastOutput
                    && stopDist > 5.0 && speedKMH > 8.0
                    && finalOutputNotch != curNotch) {
                int stepDiff = finalOutputNotch - curNotch;
                if (stepDiff >= -1 && stepDiff <= 1
                        && (trainTick - session.lastNotchChangeTick) < NOTCH_CHANGE_COOLDOWN_TICKS) {
                    finalOutputNotch = curNotch;
                }
            }
        }

        if (curNotch != finalOutputNotch) {
            session.lastNotchChangeTick = trainTick;
            train.setTrainStateData(1, (byte) finalOutputNotch);
        }

        session.lastOutputNotch = finalOutputNotch;
        session.hasLastOutput = true;
    }
}
