package net.suzumiya.crosstie.client;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import jp.ngt.rtm.entity.train.EntityTrainBase;
import jp.ngt.rtm.entity.train.parts.EntityFloor;
import jp.ngt.rtm.entity.train.util.TrainState.TrainStateType;
import jp.ngt.rtm.entity.vehicle.EntityVehicleBase;
import jp.ngt.rtm.modelpack.cfg.TrainConfig;
import jp.ngt.rtm.modelpack.cfg.VehicleBaseConfig;
import jp.ngt.rtm.modelpack.modelset.ModelSetVehicleBaseClient;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.OpenGlHelper;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.world.World;
import net.suzumiya.crosstie.CrossTieConfig;
import net.suzumiya.crosstie.utils.TrainStandingHandler;

/**
 * 特殊発光（{@code light} テクスチャ）または車内灯が点灯中の RTM 車両に乗車・立ち乗りしている エンティティ（プレイヤーおよび
 * {@link EntityLivingBase} 全般）の描画輝度を補正するヘルパー。
 *
 * <p>
 * バニラ・Angelica (Iris)・OptiFine (ShadersMod) のすべてにおいて、
 * {@code OpenGlHelper.setLightmapTextureCoords} 経由でシェーダー標準入力
 * {@code gl_MultiTexCoord1} ({@code lmcoord}) の {@code blockLight}
 * 成分のみを引き上げるため、 シェーダーパック側のファイルを一切改造せずに適用できる。
 * </p>
 */
@SideOnly(Side.CLIENT)
public final class VehiclePlayerLightHelper {

    /**
     * 将来の StandingRoom（立ち乗り）機能等から、エンティティが滞在している車両を 直接解決するための拡張フックインターフェース。
     */
    @FunctionalInterface
    public interface OccupancyResolver {
        EntityVehicleBase<?> resolve(Entity entity);
    }

    private static final List<OccupancyResolver> EXTRA_RESOLVERS = new CopyOnWriteArrayList<>();

    // 同一クライアント tick 内での発光中車両キャッシュ（立ち乗りフォールバック用）
    private static WeakReference<World> cachedWorldRef = new WeakReference<>(null);
    private static long cachedWorldTick = Long.MIN_VALUE;
    private static final List<EntityVehicleBase<?>> cachedLitVehicles = new ArrayList<>();

    // 汎用立ち乗り判定の車体サイズ・車内高さの既定値
    private static final double DEFAULT_VEHICLE_HALF_LENGTH = 2.5D;
    private static final double DEFAULT_VEHICLE_HALF_WIDTH = 1.55D;
    private static final double INTERIOR_MIN_LOCAL_Y = -2.2D;
    private static final double INTERIOR_MAX_LOCAL_Y = 3.5D;

    private VehiclePlayerLightHelper() {
    }

    /**
     * 立ち乗り機能等からカスタムの車両解決リゾルバを登録する。
     */
    public static void registerOccupancyResolver(OccupancyResolver resolver) {
        if (resolver != null && !EXTRA_RESOLVERS.contains(resolver)) {
            EXTRA_RESOLVERS.add(resolver);
        }
    }

    /**
     * 登録済みの車両解決リゾルバを解除する。
     */
    public static void unregisterOccupancyResolver(OccupancyResolver resolver) {
        if (resolver != null) {
            EXTRA_RESOLVERS.remove(resolver);
        }
    }

    /**
     * エンティティの {@link Entity#getBrightnessForRender(float)} 戻り値に対して
     * 車両発光補正を適用する（三人称・F5・他プレイヤー・モブ向け）。
     */
    public static int applyVehicleLight(Entity entity, int originalBrightness) {
        if (!shouldBoostBrightness(entity)) {
            return originalBrightness;
        }
        int targetBlock = getClampedTargetBlockLight();
        if (targetBlock <= 0) {
            return originalBrightness;
        }
        int sky = (originalBrightness >> 20) & 0xF;
        int block = (originalBrightness >> 4) & 0xF;
        if (block < targetBlock) {
            return (sky << 20) | (targetBlock << 4);
        }
        return originalBrightness;
    }

    /**
     * 一人称視点の手・手持ちアイテム描画直前に設定されたライトマップ座標に対し、 車両発光補正を適用する。
     *
     * <p>
     * {@code ItemRenderer#renderItemInFirstPerson} の
     * {@code OpenGlHelper.setLightmapTextureCoords} 呼び出し直後に呼ばれることを前提としており、Angelica
     * の DynamicLights 等が既に引き上げた {@link OpenGlHelper#lastBrightnessX} を下回らないよう
     * {@code max} で補正する。
     * </p>
     */
    public static void applyFirstPersonHandLight(Entity entity) {
        if (!shouldBoostBrightness(entity)) {
            return;
        }
        int targetBlock = getClampedTargetBlockLight();
        if (targetBlock <= 0) {
            return;
        }
        float targetBrightnessX = targetBlock * 16.0F;
        if (OpenGlHelper.lastBrightnessX < targetBrightnessX) {
            OpenGlHelper.setLightmapTextureCoords(OpenGlHelper.lightmapTexUnit, targetBrightnessX,
                    OpenGlHelper.lastBrightnessY);
        }
    }

    /**
     * 対象エンティティに車両発光補正を適用すべきかを判定する。
     */
    public static boolean shouldBoostBrightness(Entity entity) {
        if (!CrossTieConfig.enableVehicleInteriorPlayerLight) {
            return false;
        }
        if (!(entity instanceof EntityLivingBase) || entity.isDead) {
            return false;
        }
        if (entity.worldObj == null || !entity.worldObj.isRemote) {
            return false;
        }
        EntityVehicleBase<?> vehicle = resolveOccupiedVehicle(entity);
        return vehicle != null && isVehicleEmissiveActive(vehicle);
    }

    /**
     * エンティティが着席または立ち乗りしている RTM 車両を解決する。
     */
    public static EntityVehicleBase<?> resolveOccupiedVehicle(Entity entity) {
        // 1. 着席（現行 RTM の座席 EntityFloor / 直接乗車 EntityVehicleBase）
        Entity riding = entity.ridingEntity;
        if (riding instanceof EntityFloor) {
            EntityVehicleBase<?> v = ((EntityFloor) riding).getVehicle();
            if (v != null && !v.isDead) {
                return v;
            }
        } else if (riding instanceof EntityVehicleBase) {
            EntityVehicleBase<?> v = (EntityVehicleBase<?>) riding;
            if (!v.isDead) {
                return v;
            }
        }

        // 2. 将来の StandingRoom 等の拡張リゾルバ
        if (!EXTRA_RESOLVERS.isEmpty()) {
            for (OccupancyResolver resolver : EXTRA_RESOLVERS) {
                try {
                    EntityVehicleBase<?> v = resolver.resolve(entity);
                    if (v != null && !v.isDead) {
                        return v;
                    }
                } catch (Throwable ignored) {
                    // 個別リゾルバの例外で描画全体を止めない
                }
            }
        }

        // 3. 既存 TrainStandingClientHandler 連携（ローカルプレイヤー）
        Minecraft mc = Minecraft.getMinecraft();
        if (mc != null && entity == mc.thePlayer) {
            EntityTrainBase standingTrain = TrainStandingClientHandler.getClientStandingTrain();
            if (standingTrain != null && !standingTrain.isDead && standingTrain.worldObj == entity.worldObj) {
                return standingTrain;
            }
        }

        // 4. 汎用車内立ち乗りフォールバック（マルチプレイ他プレイヤー・NPC・将来の立ち乗り全般）
        return resolveStandingVehicleFallback(entity);
    }

    /**
     * 対象車両が特殊発光（{@code light} テクスチャ）または車内灯の点灯状態にあるかを判定する。
     */
    public static boolean isVehicleEmissiveActive(EntityVehicleBase<?> vehicle) {
        if (vehicle == null || vehicle.isDead) {
            return false;
        }
        try {
            // 従来式車内灯（interiorLights）
            if (vehicle.shouldUseInteriorLight()) {
                return true;
            }

            // 特殊発光（light テクスチャ）
            Object rawModelSet = vehicle.getModelSet();
            if (!(rawModelSet instanceof ModelSetVehicleBaseClient)) {
                return false;
            }
            ModelSetVehicleBaseClient<?> modelSet = (ModelSetVehicleBaseClient<?>) rawModelSet;
            if (modelSet.vehicleModel == null || !modelSet.vehicleModel.light) {
                return false;
            }

            if (vehicle instanceof EntityTrainBase) {
                EntityTrainBase train = (EntityTrainBase) vehicle;
                byte lightMode = train.getTrainStateData(TrainStateType.State_Light.id);
                byte interiorMode = train.getTrainStateData(TrainStateType.State_InteriorLight.id);
                return lightMode > 0 || interiorMode > 0;
            }

            // 列車以外の車両（自動車・船舶等）は light テクスチャ定義があれば有効
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    /**
     * クライアントワールド内の発光中車両キャッシュを用いて、 エンティティが車内範囲に立ち乗りしているかを軽量に判定する。
     */
    private static EntityVehicleBase<?> resolveStandingVehicleFallback(Entity entity) {
        List<EntityVehicleBase<?>> litVehicles = getLitVehiclesForCurrentTick(entity.worldObj);
        if (litVehicles.isEmpty()) {
            return null;
        }

        for (int i = 0, size = litVehicles.size(); i < size; i++) {
            EntityVehicleBase<?> vehicle = litVehicles.get(i);
            if (vehicle == null || vehicle.isDead || vehicle.worldObj != entity.worldObj) {
                continue;
            }
            if (isEntityInsideVehicleBounds(vehicle, entity)) {
                return vehicle;
            }
        }
        return null;
    }

    private static List<EntityVehicleBase<?>> getLitVehiclesForCurrentTick(World world) {
        long tick = world.getTotalWorldTime();
        if (cachedWorldRef.get() == world && cachedWorldTick == tick) {
            return cachedLitVehicles;
        }

        cachedWorldRef = new WeakReference<>(world);
        cachedWorldTick = tick;
        cachedLitVehicles.clear();

        List<?> loaded = world.loadedEntityList;
        if (loaded == null || loaded.isEmpty()) {
            return cachedLitVehicles;
        }
        for (int i = 0, size = loaded.size(); i < size; i++) {
            Object obj = loaded.get(i);
            if (obj instanceof EntityVehicleBase) {
                EntityVehicleBase<?> vehicle = (EntityVehicleBase<?>) obj;
                if (!vehicle.isDead && isVehicleEmissiveActive(vehicle)) {
                    cachedLitVehicles.add(vehicle);
                }
            }
        }
        return cachedLitVehicles;
    }

    /**
     * 車両の 3D 姿勢（Yaw / Pitch / Roll）を考慮したローカル座標で、 エンティティが車体内部に立ち乗りしているかを判定する。
     */
    private static boolean isEntityInsideVehicleBounds(EntityVehicleBase<?> vehicle, Entity entity) {
        double halfLength = getVehicleHalfLength(vehicle);
        double halfWidth = DEFAULT_VEHICLE_HALF_WIDTH;

        // 高速な距離の二乗による枝刈り
        double maxHoriz = halfLength + halfWidth + 1.0D;
        double dx = entity.posX - vehicle.posX;
        double dz = entity.posZ - vehicle.posZ;
        if (dx * dx + dz * dz > maxHoriz * maxHoriz) {
            return false;
        }
        double dy = entity.posY - vehicle.posY;
        if (dy < -5.0D || dy > 6.0D) {
            return false;
        }

        // P1-9: Vec3 アロケーションを排除したプリミティブ 3D 逆回転 (Yaw -> Pitch -> Roll)
        double yawRad = Math.toRadians(-vehicle.rotationYaw);
        double cosY = Math.cos(yawRad);
        double sinY = Math.sin(yawRad);
        double x1 = dx * cosY + dz * sinY;
        double z1 = dz * cosY - dx * sinY;

        double y2 = dy;
        double z2 = z1;
        if (vehicle.rotationPitch != 0.0F) {
            double pitchRad = Math.toRadians(-vehicle.rotationPitch);
            double cosP = Math.cos(pitchRad);
            double sinP = Math.sin(pitchRad);
            y2 = dy * cosP + z1 * sinP;
            z2 = z1 * cosP - dy * sinP;
        }

        double localW = x1;
        double localYRaw = y2;
        if (vehicle.rotationRoll != 0.0F) {
            double rollRad = Math.toRadians(vehicle.rotationRoll);
            double cosR = Math.cos(rollRad);
            double sinR = Math.sin(rollRad);
            localW = x1 * cosR + y2 * sinR;
            localYRaw = y2 * cosR - x1 * sinR;
        }

        double localL = z2;
        double localY = localYRaw - TrainStandingHandler.FLOOR_HEIGHT_OFFSET;

        return Math.abs(localW) <= halfWidth && Math.abs(localL) <= halfLength && localY >= INTERIOR_MIN_LOCAL_Y
                && localY <= INTERIOR_MAX_LOCAL_Y;
    }

    /** ワールドアンロード時に発光車両キャッシュの強参照を解放する。 */
    public static void clearCache() {
        cachedLitVehicles.clear();
        cachedWorldRef = new WeakReference<>(null);
        cachedWorldTick = Long.MIN_VALUE;
    }

    private static double getVehicleHalfLength(EntityVehicleBase<?> vehicle) {
        try {
            if (vehicle instanceof EntityTrainBase) {
                return TrainStandingHandler.getHalfLength((EntityTrainBase) vehicle);
            }
            VehicleBaseConfig cfg = vehicle.getModelSet() != null ? vehicle.getModelSet().getConfig() : null;
            if (cfg instanceof TrainConfig) {
                return ((TrainConfig) cfg).trainDistance;
            }
        } catch (Throwable ignored) {
            // フォールバック長を使用
        }
        return DEFAULT_VEHICLE_HALF_LENGTH;
    }

    private static int getClampedTargetBlockLight() {
        int level = CrossTieConfig.vehicleInteriorPlayerLightLevel;
        if (level < 0) {
            return 0;
        }
        if (level > 15) {
            return 15;
        }
        return level;
    }
}
