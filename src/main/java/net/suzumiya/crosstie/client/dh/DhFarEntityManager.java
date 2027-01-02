package net.suzumiya.crosstie.client.dh;

import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.TickEvent;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import jp.ngt.rtm.entity.EntityInstalledObject;
import jp.ngt.rtm.entity.train.EntityBogie;
import jp.ngt.rtm.entity.train.EntityTrainBase;
import jp.ngt.rtm.entity.train.parts.EntityVehiclePart;
import jp.ngt.rtm.entity.train.util.Formation;
import jp.ngt.rtm.entity.train.util.FormationEntry;
import jp.ngt.rtm.entity.train.util.FormationManager;
import jp.ngt.rtm.entity.train.util.TrainState;
import jp.ngt.rtm.entity.vehicle.EntityVehicle;
import jp.ngt.rtm.entity.vehicle.EntityVehicleBase;
import jp.ngt.rtm.modelpack.ModelPackManager;
import jp.ngt.rtm.modelpack.cfg.TrainConfig;
import jp.ngt.rtm.modelpack.cfg.VehicleBaseConfig;
import jp.ngt.rtm.modelpack.modelset.ModelSetContainer;
import jp.ngt.rtm.modelpack.modelset.ModelSetFirearm;
import jp.ngt.rtm.modelpack.modelset.ModelSetMachine;
import jp.ngt.rtm.modelpack.modelset.ModelSetVehicleBase;
import jp.ngt.rtm.modelpack.state.ResourceState;
import net.minecraft.client.Minecraft;
import net.minecraft.entity.Entity;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.AxisAlignedBB;
import net.minecraft.util.MathHelper;
import net.minecraft.world.World;
import net.minecraft.world.chunk.Chunk;
import net.minecraftforge.event.world.ChunkEvent;
import net.minecraftforge.event.world.WorldEvent;
import net.suzumiya.crosstie.CrossTie;
import net.suzumiya.crosstie.CrossTieConfig;
import net.suzumiya.crosstie.network.CrossTiePacketHandler;
import net.suzumiya.crosstie.network.dh.MessageDhEntityClientCaps;
import net.suzumiya.crosstie.network.dh.MessageFarEntityDelta;
import net.suzumiya.crosstie.network.dh.MessageFarEntityDelta.EntityDelta;
import net.suzumiya.crosstie.network.dh.MessageFarEntitySync;
import net.suzumiya.crosstie.network.dh.MessageFarEntitySync.EntityDescriptor;

import java.lang.reflect.Field;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * クライアント側の DH 遠景シャドウ Entity 管理マネージャ。
 *
 * <ul>
 * <li>{@code WorldClient.loadedEntityList} に登録しない独立 {@code public static} シャドウ
 * Entity を保持。</li>
 * <li>{@link DhShadowFormation} は {@code FormationManager}
 * から即除去して完全隔離（R-01）。</li>
 * <li>{@code ClientTickEvent.END}（ポーズ中除く）で毎 tick（20Hz、間引きゼロ）軽量状態更新を実施。</li>
 * <li>{@code liveEntity} がロードされ {@code !modelSet.isDummy()} になった瞬間に 0
 * フレームで引き継ぎ（R-10）。</li>
 * </ul>
 */
@SideOnly(Side.CLIENT)
public final class DhFarEntityManager {

    public static final DhFarEntityManager INSTANCE = new DhFarEntityManager();

    private static final int INTERP_STEPS = 3;
    private static final int MAX_COAST_TICKS = 2;
    private static final int CAPS_RETRY_INTERVAL_TICKS = 100;

    /** 隔離 Formation の予約負 ID (R-01) */
    private static final long SHADOW_FORMATION_ID = Long.MIN_VALUE;

    /** 実体と連結していることを表す非 null センチネル（getConnectedTrain 判定用） */
    private static DhShadowTrain CONNECTED_SENTINEL;

    private static Field fSoundUpdater;
    private static boolean fSoundUpdaterChecked = false;

    private static void replaceSoundUpdaterWithNoop(EntityVehicleBase<?> vehicle) {
        if (!fSoundUpdaterChecked) {
            fSoundUpdaterChecked = true;
            try {
                fSoundUpdater = EntityVehicleBase.class.getDeclaredField("soundUpdater");
                fSoundUpdater.setAccessible(true);
            } catch (Throwable ignored) {
                fSoundUpdater = null;
            }
        }
        if (fSoundUpdater != null) {
            try {
                fSoundUpdater.set(vehicle, DhShadowSoundTracker.NOOP_SOUND_UPDATER);
            } catch (Throwable ignored) {
            }
        }
    }

    // ---- Nashorn / Dynalink 安全な public static シャドウクラス群 ----

    /**
     * グローバル {@link FormationManager} を一切汚染しない完全隔離 Formation（R-01）。
     */
    public static final class DhShadowFormation extends Formation {
        public int shadowSize = 1;

        public DhShadowFormation() {
            super(SHADOW_FORMATION_ID, 1);
            try {
                FormationManager.getInstance().removeFormation(SHADOW_FORMATION_ID);
            } catch (Throwable ignored) {
            }
        }

        @Override
        public int size() {
            return Math.max(this.shadowSize, 1);
        }

        @Override
        public void setTrain(EntityTrainBase par1, int par3, int par5) {
            // no-op (グローバル同期・汚染禁止)
        }

        @Override
        public void sendPacket() {
            // no-op
        }

        @Override
        public FormationEntry getEntry(EntityTrainBase par1) {
            return null;
        }
    }

    /** 遠景台車シャドウ（親車両の補間座標 + bogiePos 回転で描画） */
    public static final class DhShadowBogie extends EntityBogie {
        public DhShadowTrain ownerTrain;
        public byte shadowBogieId;

        public DhShadowBogie(World world, DhShadowTrain owner, byte bogieId) {
            super(world, bogieId);
            this.ownerTrain = owner;
            this.shadowBogieId = bogieId;
        }

        @Override
        public EntityTrainBase getTrain() {
            return this.ownerTrain;
        }

        @Override
        public byte getBogieId() {
            return this.shadowBogieId;
        }

        @Override
        public void onUpdate() {
        }
    }

    /** 遠景列車シャドウ（EntityTrain / EntityFreightCar / EntityTanker 共通） */
    public static final class DhShadowTrain extends EntityTrainBase {
        public String shadowModelName = "kiha600";
        public ModelSetVehicleBase<TrainConfig> shadowModelSet;
        public final byte[] shadowTrainState = new byte[16];
        public byte shadowCabDir = 0;
        public float shadowSpeed = 0.0F;
        public byte shadowPackedLight = (byte) 0xF0;
        public long shadowFormationId = 0L;
        public byte shadowEntryId = 0;
        public byte shadowEntryDir = 0;
        public short shadowFormationSize = 1;
        public final DhShadowFormation shadowFormation = new DhShadowFormation();
        public final DhShadowBogie[] shadowBogies = new DhShadowBogie[2];
        private boolean dataMapInitialized = false;

        // 補間・外挿状態
        public int interpTicks = 0;
        public double targetX, targetY, targetZ;
        public float targetYaw, targetPitch, targetRoll;
        public double lastStepX, lastStepY, lastStepZ;
        public int coastTicks = 0;

        public DhShadowTrain(World world, int entityId) {
            super(world);
            this.setEntityId(entityId);
            // シャドウの DataMap から実列車 ID 宛ての偽 PacketDataMap がサーバーへ送信され実体を破壊するのを完全防止
            this.getResourceState().getDataMap().setEntity(null);
            replaceSoundUpdaterWithNoop(this);
            this.shadowBogies[0] = new DhShadowBogie(world, this, (byte) 0);
            this.shadowBogies[1] = new DhShadowBogie(world, this, (byte) 1);
            this.shadowBogies[0].setFront(true);
            this.shadowBogies[1].setFront(false);
        }

        @Override
        public void onModelChanged() {
            // パケット送信・床エンティティ生成・soundUpdater NPE を完全封殺 (R-05)
        }

        @Override
        public String getModelName() {
            return this.shadowModelName != null && !this.shadowModelName.isEmpty() ? this.shadowModelName : "kiha600";
        }

        @Override
        public void setModelName(String name) {
            if (name != null && !name.isEmpty() && !name.equals(this.shadowModelName)) {
                this.shadowModelName = name;
                this.shadowModelSet = null;
                this.dataMapInitialized = false;
            }
        }

        @Override
        @SuppressWarnings("unchecked")
        public ModelSetVehicleBase<TrainConfig> getModelSet() {
            if (this.shadowModelSet == null || this.shadowModelSet.isDummy()) {
                String name = this.getModelName();
                this.shadowModelSet = ModelPackManager.INSTANCE.getModelSet("ModelTrain", name);
                if (this.shadowModelSet != null && !this.shadowModelSet.isDummy() && !this.dataMapInitialized) {
                    this.dataMapInitialized = true;
                    try {
                        this.shadowModelSet.dataFormatter.initDataMap(this.getResourceState().getDataMap());
                    } catch (Throwable ignored) {
                    }
                }
            }
            return this.shadowModelSet;
        }

        @Override
        public float getSpeed() {
            return this.shadowSpeed;
        }

        @Override
        public void setSpeed(float par1) {
            this.shadowSpeed = par1;
        }

        @Override
        public byte getCabDirection() {
            return this.shadowCabDir;
        }

        @Override
        public byte getTrainStateData(int id) {
            if (id < 0 || id >= this.shadowTrainState.length) {
                return 0;
            }
            return this.shadowTrainState[id];
        }

        @Override
        public TrainState getTrainState(int id) {
            return TrainState.getState(id, this.getTrainStateData(id));
        }

        @Override
        public int getTrainDirection() {
            return this.getTrainStateData(TrainState.TrainStateType.State_TrainDir.id);
        }

        @Override
        public int getNotch() {
            return this.getTrainStateData(TrainState.TrainStateType.State_Notch.id);
        }

        @Override
        public int getSignal() {
            return this.getTrainStateData(TrainState.TrainStateType.State_Signal.id);
        }

        @Override
        public Formation getFormation() {
            this.shadowFormation.shadowSize = Math.max(this.shadowFormationSize, 1);
            return this.shadowFormation;
        }

        @Override
        public EntityTrainBase getConnectedTrain(int par1) {
            if (this.shadowFormationSize <= 1) {
                return null;
            }
            int dif = (par1 == 0) ? -1 : 1;
            if (this.shadowEntryDir == 1) {
                dif *= -1;
            }
            int adj = this.shadowEntryId + dif;
            if (adj < 0 || adj >= this.shadowFormationSize) {
                return null;
            }
            if (CONNECTED_SENTINEL == null && this.worldObj != null) {
                CONNECTED_SENTINEL = new DhShadowTrain(this.worldObj, -100000);
            }
            return CONNECTED_SENTINEL;
        }

        @Override
        public EntityBogie getBogie(int bogieId) {
            return (bogieId == 0) ? this.shadowBogies[0] : (bogieId == 1 ? this.shadowBogies[1] : null);
        }

        @Override
        public boolean existBogies() {
            return true;
        }

        @Override
        public boolean shouldUseInteriorLight() {
            ModelSetVehicleBase<TrainConfig> set = this.getModelSet();
            if (set == null || set.getConfig() == null || set.getConfig().interiorLights == null) {
                return false;
            }
            int sky = (this.shadowPackedLight >>> 4) & 0xF;
            int blk = this.shadowPackedLight & 0xF;
            int lv = Math.max(sky, blk);
            return this.getTrainStateData(TrainState.TrainStateType.State_InteriorLight.id) > 0 && lv < 7;
        }

        public void updateShadowBogiePositions() {
            ModelSetVehicleBase<TrainConfig> ms = this.getModelSet();
            float[][] bPos = (ms != null && ms.getConfig() != null) ? ms.getConfig().getBogiePos() : null;
            if (bPos == null) {
                return;
            }
            for (int i = 0; i < 2 && i < bPos.length; i++) {
                DhShadowBogie b = this.shadowBogies[i];
                if (b == null || bPos[i] == null || bPos[i].length < 3)
                    continue;
                jp.ngt.ngtlib.math.Vec3 v = new jp.ngt.ngtlib.math.Vec3(bPos[i][0], bPos[i][1], bPos[i][2]);
                v = v.rotateAroundX(this.rotationPitch).rotateAroundY(this.rotationYaw);
                b.setPosition(this.posX + v.getX(), this.posY + v.getY(), this.posZ + v.getZ());
            }
        }

        @Override
        public int getBrightnessForRender(float par1) {
            if (this.shouldUseInteriorLight()) {
                return 0x00F000F0;
            }
            int sky = ((this.shadowPackedLight >>> 4) & 0xF) << 4;
            int blk = (this.shadowPackedLight & 0xF) << 4;
            return (sky << 16) | blk;
        }

        /**
         * 毎クライアント Tick（20Hz、1tick の間引きもなし）で呼ばれる軽量更新。 ワールド衝突・煙・WireManager・OpenAL
         * 再生は行わず、JS 参照カウンタとアニメを厳密更新する。
         */
        public void tickShadow() {
            this.ticksExisted++;
            this.lastTickPosX = this.prevPosX = this.posX;
            this.lastTickPosY = this.prevPosY = this.posY;
            this.lastTickPosZ = this.prevPosZ = this.posZ;
            this.prevRotationYaw = this.rotationYaw;
            this.prevRotationPitch = this.rotationPitch;
            this.prevRotationRoll = this.rotationRoll;

            if (this.interpTicks > 0) {
                float inv = 1.0F / (float) this.interpTicks;
                double stepX = (this.targetX - this.posX) * inv;
                double stepY = (this.targetY - this.posY) * inv;
                double stepZ = (this.targetZ - this.posZ) * inv;
                this.posX += stepX;
                this.posY += stepY;
                this.posZ += stepZ;
                this.rotationYaw += MathHelper.wrapAngleTo180_float(this.targetYaw - this.rotationYaw) * inv;
                this.rotationPitch += (this.targetPitch - this.rotationPitch) * inv;
                this.rotationRoll += (this.targetRoll - this.rotationRoll) * inv;
                this.lastStepX = stepX;
                this.lastStepY = stepY;
                this.lastStepZ = stepZ;
                this.coastTicks = 0;
                this.interpTicks--;
            } else if (Math.abs(this.shadowSpeed) > 0.01F && this.coastTicks < MAX_COAST_TICKS) {
                this.posX += this.lastStepX;
                this.posY += this.lastStepY;
                this.posZ += this.lastStepZ;
                this.coastTicks++;
            }

            // 台車 prevRot / 座標・AABB 更新（ホームドア等の EntityBogie AABB 検索にも対応）
            this.updateShadowBogiePositions();
            for (int i = 0; i < 2; i++) {
                DhShadowBogie b = this.shadowBogies[i];
                b.prevRotationYaw = b.rotationYaw;
                b.prevRotationPitch = b.rotationPitch;
                b.prevRotationRoll = b.rotationRoll;
                b.lastTickPosX = b.prevPosX = b.posX;
                b.lastTickPosY = b.prevPosY = b.posY;
                b.lastTickPosZ = b.prevPosZ = b.posZ;
                b.ticksExisted = this.ticksExisted;
            }

            // 車輪回転
            ModelSetVehicleBase<TrainConfig> ms = this.getModelSet();
            float wheelMul = (ms != null && ms.getConfig() != null) ? ms.getConfig().wheelRotationSpeed : 1.0F;
            float moveDir = (this.getTrainDirection() == 1) ? -1.0F : 1.0F;
            float wInc = this.shadowSpeed * EntityVehicleBase.TO_ANGULAR_VELOCITY * wheelMul * moveDir;
            this.wheelRotationR = (this.wheelRotationR + wInc) % 360.0F;
            this.wheelRotationL = (this.wheelRotationL + wInc) % 360.0F;

            // 座席回転
            int trainDir = this.getTrainDirection();
            if (trainDir == 0 && this.seatRotation > -MAX_SEAT_ROTATION) {
                this.seatRotation--;
            } else if (trainDir == 1 && this.seatRotation < MAX_SEAT_ROTATION) {
                this.seatRotation++;
            }

            // 方向幕アニメ
            this.rollsignV = this.getTrainStateData(8) * 16;
            if (this.rollsignAnimation > this.rollsignV) {
                this.rollsignAnimation--;
            } else if (this.rollsignAnimation < this.rollsignV) {
                this.rollsignAnimation++;
            }

            // ドアアニメ（音声再生は省略）
            int doorState = this.getTrainStateData(TrainState.TrainStateType.State_Door.id);
            if ((doorState & 1) == 1) {
                if (this.doorMoveR < MAX_DOOR_MOVE)
                    this.doorMoveR++;
            } else {
                if (this.doorMoveR > 0)
                    this.doorMoveR--;
            }
            if ((doorState & 2) == 2) {
                if (this.doorMoveL < MAX_DOOR_MOVE)
                    this.doorMoveL++;
            } else {
                if (this.doorMoveL > 0)
                    this.doorMoveL--;
            }

            // パンタグラフアニメ（WireManager 探索なしで軽量昇降）
            int pantoState = this.getTrainStateData(TrainState.TrainStateType.State_Pantograph.id);
            if (pantoState == TrainState.Pantograph_Down.data) {
                if (this.pantograph_F < MAX_PANTOGRAPH_MOVE)
                    this.pantograph_F++;
                if (this.pantograph_B < MAX_PANTOGRAPH_MOVE)
                    this.pantograph_B++;
            } else {
                if (this.pantograph_F > 0)
                    this.pantograph_F--;
                if (this.pantograph_B > 0)
                    this.pantograph_B--;
            }

            // ブレーキ・コンプレッサー進捗（サウンド TP シーク連携用）
            int notch = this.getNotch();
            if (notch < 0) {
                int max = notch * -18;
                if (this.brakeCount < max) {
                    this.brakeCount++;
                    this.brakeAirCount--;
                } else if (this.brakeCount > max) {
                    this.brakeCount -= (this.brakeCount - max > 1) ? 2 : 1;
                }
            } else {
                if (this.brakeCount > 0) {
                    this.brakeCount -= 2;
                } else if (this.brakeCount < 0) {
                    this.brakeCount = 0;
                }
            }
            if (this.complessorActive) {
                this.brakeAirCount++;
                if (this.brakeAirCount >= MAX_AIR_COUNT) {
                    this.complessorActive = false;
                }
            } else if (this.brakeAirCount < MIN_AIR_COUNT) {
                this.complessorActive = true;
            }
        }
    }

    /** 遠景自動車・船・飛行機シャドウ */
    public static final class DhShadowVehicle extends EntityVehicle {
        public final String defaultName;
        public String shadowModelName;
        public ModelSetVehicleBase<jp.ngt.rtm.modelpack.cfg.VehicleConfig> shadowModelSet;
        public float shadowSpeed = 0.0F;
        public byte shadowPackedLight = (byte) 0xF0;
        private boolean dataMapInitialized = false;

        public int interpTicks = 0;
        public double targetX, targetY, targetZ;
        public float targetYaw, targetPitch, targetRoll;

        public DhShadowVehicle(World world, int entityId, byte kind) {
            super(world);
            this.setEntityId(entityId);
            this.getResourceState().getDataMap().setEntity(null);
            replaceSoundUpdaterWithNoop(this);
            this.defaultName = (kind == MessageFarEntitySync.KIND_SHIP) ? "WoodBoat"
                    : (kind == MessageFarEntitySync.KIND_PLANE ? "NGT-1" : "CV33");
            this.shadowModelName = this.defaultName;
        }

        @Override
        public void onModelChanged() {
        }

        @Override
        public String getDefaultName() {
            return this.defaultName != null ? this.defaultName : "CV33";
        }

        @Override
        protected ItemStack getVehicleItem() {
            return null;
        }

        @Override
        public String getModelName() {
            return this.shadowModelName != null && !this.shadowModelName.isEmpty() ? this.shadowModelName
                    : this.defaultName;
        }

        @Override
        public void setModelName(String name) {
            if (name != null && !name.isEmpty() && !name.equals(this.shadowModelName)) {
                this.shadowModelName = name;
                this.shadowModelSet = null;
                this.dataMapInitialized = false;
            }
        }

        @Override
        @SuppressWarnings("unchecked")
        public ModelSetVehicleBase<jp.ngt.rtm.modelpack.cfg.VehicleConfig> getModelSet() {
            if (this.shadowModelSet == null || this.shadowModelSet.isDummy()) {
                this.shadowModelSet = ModelPackManager.INSTANCE.getModelSet("ModelVehicle", this.getModelName());
                if (this.shadowModelSet != null && !this.shadowModelSet.isDummy() && !this.dataMapInitialized) {
                    this.dataMapInitialized = true;
                    try {
                        this.shadowModelSet.dataFormatter.initDataMap(this.getResourceState().getDataMap());
                    } catch (Throwable ignored) {
                    }
                }
            }
            return this.shadowModelSet;
        }

        @Override
        public float getSpeed() {
            return this.shadowSpeed;
        }

        @Override
        public void setSpeed(float par1) {
            this.shadowSpeed = par1;
        }

        public void tickShadow() {
            this.ticksExisted++;
            this.lastTickPosX = this.prevPosX = this.posX;
            this.lastTickPosY = this.prevPosY = this.posY;
            this.lastTickPosZ = this.prevPosZ = this.posZ;
            this.prevRotationYaw = this.rotationYaw;
            this.prevRotationPitch = this.rotationPitch;
            this.prevRotationRoll = this.rotationRoll;
            if (this.interpTicks > 0) {
                float inv = 1.0F / (float) this.interpTicks;
                this.posX += (this.targetX - this.posX) * inv;
                this.posY += (this.targetY - this.posY) * inv;
                this.posZ += (this.targetZ - this.posZ) * inv;
                this.rotationYaw += MathHelper.wrapAngleTo180_float(this.targetYaw - this.rotationYaw) * inv;
                this.rotationPitch += (this.targetPitch - this.rotationPitch) * inv;
                this.rotationRoll += (this.targetRoll - this.rotationRoll) * inv;
                this.interpTicks--;
            }
            ModelSetVehicleBase<jp.ngt.rtm.modelpack.cfg.VehicleConfig> ms = this.getModelSet();
            float wheelMul = (ms != null && ms.getConfig() != null) ? ms.getConfig().wheelRotationSpeed : 1.0F;
            float wInc = this.shadowSpeed * EntityVehicleBase.TO_ANGULAR_VELOCITY * wheelMul;
            this.wheelRotationR = (this.wheelRotationR + wInc) % 360.0F;
            this.wheelRotationL = (this.wheelRotationL + wInc) % 360.0F;
        }
    }

    /** 遠景設置物シャドウ（EntityBumpingPost / ATC / TrainDetector / Transponder） */
    public static final class DhShadowInstalled extends EntityInstalledObject {
        public final String defaultName;
        public final String subType;
        public String shadowModelName;
        public ModelSetMachine shadowModelSet;
        public byte shadowPackedLight = (byte) 0xF0;

        public DhShadowInstalled(World world, int entityId, byte kind) {
            super(world);
            this.setEntityId(entityId);
            this.getResourceState().getDataMap().setEntity(null);
            switch (kind) {
            case MessageFarEntitySync.KIND_ATC:
                this.defaultName = "ATC_01";
                this.subType = "Antenna_Send";
                break;
            case MessageFarEntitySync.KIND_TRAIN_DETECTOR:
                this.defaultName = "TrainDetector_01";
                this.subType = "Antenna_Receive";
                break;
            case MessageFarEntitySync.KIND_TRANSPONDER:
                this.defaultName = "Transponder_01";
                this.subType = "Transponder";
                break;
            default:
                this.defaultName = "BumpingPost_Type2";
                this.subType = "BumpingPost";
                break;
            }
            this.shadowModelName = this.defaultName;
        }

        @Override
        protected void dropItems() {
        }

        @Override
        protected String getDefaultName() {
            return this.defaultName != null ? this.defaultName : "BumpingPost_Type2";
        }

        @Override
        protected ItemStack getItem() {
            return null;
        }

        @Override
        public String getSubType() {
            return this.subType;
        }

        @Override
        public String getModelName() {
            return this.shadowModelName != null && !this.shadowModelName.isEmpty() ? this.shadowModelName
                    : this.defaultName;
        }

        @Override
        public void setModelName(String par1) {
            if (par1 != null && !par1.isEmpty() && !par1.equals(this.shadowModelName)) {
                this.shadowModelName = par1;
                this.shadowModelSet = null;
            }
        }

        @Override
        public ModelSetMachine getModelSet() {
            if (this.shadowModelSet == null || this.shadowModelSet.isDummy()) {
                this.shadowModelSet = ModelPackManager.INSTANCE.getModelSet("ModelMachine", this.getModelName());
            }
            return this.shadowModelSet;
        }

        @Override
        public double getPreciseRenderPosX() {
            return this.posX;
        }

        @Override
        public double getPreciseRenderPosY() {
            return this.posY;
        }

        @Override
        public double getPreciseRenderPosZ() {
            return this.posZ;
        }

        @Override
        public float getPreciseRenderYaw() {
            return this.rotationYaw;
        }

        @Override
        public float getPreciseRenderPitch() {
            return this.rotationPitch;
        }
    }

    /** 遠景貨車積載物シャドウ（コンテナ / 砲 / 枕木） */
    public static final class DhShadowCargo {
        public final int entityId;
        public final byte kind;
        public String modelName = "";
        public double x, y, z;
        public float yaw, pitch, roll;
        public int parentEntityId;
        public float partX, partY, partZ;
        public byte cargoId;
        public float barrelYaw, barrelPitch;
        public boolean independent;
        public byte packedLight = (byte) 0xF0;
        public ModelSetContainer containerSet;
        public ModelSetFirearm firearmSet;

        public DhShadowCargo(int entityId, byte kind) {
            this.entityId = entityId;
            this.kind = kind;
        }
    }

    public static final class ShadowEntry {
        public final int entityId;
        public final byte kind;
        public final long uuidMost;
        public final long uuidLeast;
        public Entity shadowEntity;
        public DhShadowCargo shadowCargo;
        public boolean liveActive;
        public boolean liveHandedOff;
        public NBTTagCompound latestServerStateNbt;

        ShadowEntry(int entityId, byte kind, long uuidMost, long uuidLeast) {
            this.entityId = entityId;
            this.kind = kind;
            this.uuidMost = uuidMost;
            this.uuidLeast = uuidLeast;
        }
    }

    private final Map<Integer, ShadowEntry> shadows = new HashMap<Integer, ShadowEntry>();
    private final WeakHashMap<Object, float[][]> visibleSeatSlotCache = new WeakHashMap<Object, float[][]>();
    private int currentDimId = Integer.MIN_VALUE;
    private int capsTickCounter = 0;
    private int pendingChunkReattachTicks = 0;
    private boolean lastSentEnabled = false;
    private boolean lastSentIncludeVehicles = false;
    private int lastSentRange = -1;
    private int lastSentClientDist = -1;

    private DhFarEntityManager() {
    }

    public Map<Integer, ShadowEntry> getShadows() {
        return this.shadows;
    }

    public boolean hasShadow(int entityId) {
        return this.shadows.containsKey(Integer.valueOf(entityId));
    }

    /**
     * DH 遠景 TE（ホームドア等の JS スクリプト）が {@code World#getEntitiesWithinAABB} で
     * 列車・台車を探索した際、アンロード済みチャンク上のシャドウ列車・台車を補完返却する。
     */
    @SuppressWarnings({ "rawtypes", "unchecked" })
    public void appendMatchingShadows(Class<?> clazz, AxisAlignedBB aabb, List result) {
        if (clazz == null || aabb == null || result == null || shadows.isEmpty()) {
            return;
        }
        boolean wantTrain = clazz.isAssignableFrom(DhShadowTrain.class);
        boolean wantBogie = clazz.isAssignableFrom(DhShadowBogie.class);
        if (!wantTrain && !wantBogie) {
            return;
        }
        for (ShadowEntry entry : shadows.values()) {
            if (!(entry.shadowEntity instanceof DhShadowTrain)) {
                continue;
            }
            DhShadowTrain t = (DhShadowTrain) entry.shadowEntity;
            if (wantTrain && t.boundingBox != null && t.boundingBox.intersectsWith(aabb)) {
                if (!result.contains(t)) {
                    result.add(t);
                }
            }
            if (wantBogie) {
                for (int i = 0; i < 2; i++) {
                    DhShadowBogie b = t.shadowBogies[i];
                    if (b != null && b.boundingBox != null && b.boundingBox.intersectsWith(aabb)) {
                        if (!result.contains(b)) {
                            result.add(b);
                        }
                    }
                }
            }
        }
    }

    /**
     * 座席インライン描画用：{@code slotPos} から {@code type == 1}（クロスシート）のみ抽出・キャッシュする。
     */
    public float[][] getVisibleSeatSlots(ModelSetVehicleBase<?> modelSet) {
        if (modelSet == null) {
            return EMPTY_SEATS;
        }
        float[][] cached = visibleSeatSlotCache.get(modelSet);
        if (cached != null) {
            return cached;
        }
        VehicleBaseConfig cfg = modelSet.getConfig();
        float[][] all = (cfg != null) ? cfg.getSlotPos() : null;
        if (all == null || all.length == 0) {
            visibleSeatSlotCache.put(modelSet, EMPTY_SEATS);
            return EMPTY_SEATS;
        }
        int count = 0;
        for (int i = 0; i < all.length; i++) {
            if (all[i] != null && all[i].length >= 4 && ((int) all[i][3]) == 1) {
                count++;
            }
        }
        if (count == 0) {
            visibleSeatSlotCache.put(modelSet, EMPTY_SEATS);
            return EMPTY_SEATS;
        }
        float[][] out = new float[count][3];
        int idx = 0;
        for (int i = 0; i < all.length; i++) {
            if (all[i] != null && all[i].length >= 4 && ((int) all[i][3]) == 1) {
                out[idx][0] = all[i][0];
                out[idx][1] = all[i][1];
                out[idx][2] = all[i][2];
                idx++;
            }
        }
        visibleSeatSlotCache.put(modelSet, out);
        return out;
    }

    private static final float[][] EMPTY_SEATS = new float[0][];

    public void clearAll() {
        shadows.clear();
        visibleSeatSlotCache.clear();
        DhShadowSoundTracker.INSTANCE.clearAll();
        CONNECTED_SENTINEL = null;
        lastSentEnabled = false;
        lastSentIncludeVehicles = false;
        lastSentRange = -1;
        lastSentClientDist = -1;
        pendingChunkReattachTicks = 0;
    }

    /**
     * Minecraft 1.7.10 の {@code WorldClient} では、描画距離外へ離れてチャンクがアンロードされた際、
     * {@code RTMEntity.RANGE=1024} の列車・台車・座席が {@code EmptyChunk} 上で
     * {@code addedToChunk=true} のまま {@code loadedEntityList}
     * へ再投入されるため、再接近して本物のチャンクが再ロードされても 新チャンクの {@code entityLists}
     * に二度と登録されずクリック判定・当たり判定が永久死亡する。 チャンク再ロード時（および遅延 {@code entitySpawnQueue} 復帰の 3
     * 秒間）に実チャンクへ確実に再登録する。
     */
    @SubscribeEvent
    public void onClientChunkLoad(ChunkEvent.Load event) {
        if (event.world == null || !event.world.isRemote || event.getChunk() == null || event.getChunk().isEmpty()) {
            return;
        }
        this.pendingChunkReattachTicks = 60;
        reattachRtmEntitiesToLoadedChunks(event.world);
    }

    public static boolean isEntityChunkLoaded(World world, Entity e) {
        if (world == null || e == null) {
            return false;
        }
        int cx = MathHelper.floor_double(e.posX) >> 4;
        int cz = MathHelper.floor_double(e.posZ) >> 4;
        Chunk ch = world.getChunkFromChunkCoords(cx, cz);
        return ch != null && !ch.isEmpty();
    }

    private static void ensureEntityInLoadedChunk(World world, Entity e) {
        if (world == null || e == null || e.isDead) {
            return;
        }
        int cx = MathHelper.floor_double(e.posX) >> 4;
        int cz = MathHelper.floor_double(e.posZ) >> 4;
        Chunk ch = world.getChunkFromChunkCoords(cx, cz);
        if (ch == null || ch.isEmpty()) {
            return;
        }
        int cy = MathHelper.floor_double(e.posY / 16.0D);
        if (cy < 0)
            cy = 0;
        if (cy >= ch.entityLists.length)
            cy = ch.entityLists.length - 1;
        @SuppressWarnings("rawtypes")
        List list = ch.entityLists[cy];
        if (list != null && !list.contains(e)) {
            ch.addEntity(e);
        }
    }

    private static void reattachRtmEntitiesToLoadedChunks(World world) {
        if (world == null || world.loadedEntityList == null) {
            return;
        }
        @SuppressWarnings("rawtypes")
        List loaded = world.loadedEntityList;
        for (int i = 0, n = loaded.size(); i < n; i++) {
            Object o = loaded.get(i);
            if (o instanceof EntityVehicleBase || o instanceof EntityBogie || o instanceof EntityVehiclePart
                    || o instanceof EntityInstalledObject) {
                ensureEntityInLoadedChunk(world, (Entity) o);
            }
        }
    }

    private static void applyServerStateNbtLocally(EntityVehicleBase<?> live, NBTTagCompound stateNbt) {
        if (live == null || stateNbt == null || stateNbt.hasNoTags()) {
            return;
        }
        ResourceState rs = live.getResourceState();
        if (rs == null) {
            return;
        }
        // クライアントローカル適用のみ行い、サーバーへの PacketDataMap 再送信を一切起こさない
        rs.getDataMap().setEntity(null);
        try {
            rs.readFromNBT(stateNbt);
        } catch (Throwable ignored) {
        } finally {
            rs.getDataMap().setEntity(live);
        }
    }

    @SubscribeEvent
    public void onWorldUnload(WorldEvent.Unload event) {
        if (event.world != null && event.world.isRemote) {
            clearAll();
            currentDimId = Integer.MIN_VALUE;
        }
    }

    public void applySyncPacket(MessageFarEntitySync msg) {
        Minecraft mc = Minecraft.getMinecraft();
        World world = (mc != null) ? mc.theWorld : null;
        if (world == null || world.provider == null || world.provider.dimensionId != msg.dimId) {
            return;
        }
        checkDimension(world);

        if (msg.removes != null) {
            for (int i = 0; i < msg.removes.size(); i++) {
                Integer id = msg.removes.get(i);
                shadows.remove(id);
                DhShadowSoundTracker.INSTANCE.removeEntity(id.intValue());
            }
        }

        if (msg.adds != null) {
            for (int i = 0; i < msg.adds.size(); i++) {
                EntityDescriptor d = msg.adds.get(i);
                if (d == null)
                    continue;
                ShadowEntry entry = createOrUpdateFromDescriptor(world, d);
                if (entry != null) {
                    shadows.put(Integer.valueOf(d.entityId), entry);
                }
            }
        }
    }

    public void applyDeltaPacket(MessageFarEntityDelta msg) {
        Minecraft mc = Minecraft.getMinecraft();
        World world = (mc != null) ? mc.theWorld : null;
        if (world == null || world.provider == null || world.provider.dimensionId != msg.dimId) {
            return;
        }
        if (msg.entries == null) {
            return;
        }
        for (int i = 0; i < msg.entries.size(); i++) {
            EntityDelta d = msg.entries.get(i);
            if (d == null)
                continue;
            ShadowEntry entry = shadows.get(Integer.valueOf(d.entityId));
            if (entry == null)
                continue;
            applyDeltaToEntry(entry, d);
        }
    }

    private ShadowEntry createOrUpdateFromDescriptor(World world, EntityDescriptor d) {
        ShadowEntry entry = new ShadowEntry(d.entityId, d.kind, d.uuidMost, d.uuidLeast);
        try {
            if (MessageFarEntitySync.isTrainKind(d.kind)) {
                DhShadowTrain t = new DhShadowTrain(world, d.entityId);
                t.setPosition(d.x, d.y, d.z);
                t.lastTickPosX = t.prevPosX = t.targetX = d.x;
                t.lastTickPosY = t.prevPosY = t.targetY = d.y;
                t.lastTickPosZ = t.prevPosZ = t.targetZ = d.z;
                t.rotationYaw = t.prevRotationYaw = t.targetYaw = d.yaw;
                t.rotationPitch = t.prevRotationPitch = t.targetPitch = d.pitch;
                t.rotationRoll = t.prevRotationRoll = t.targetRoll = d.roll;
                t.shadowSpeed = d.speed;
                t.shadowPackedLight = d.packedLight;
                t.setModelName(d.modelName);
                if (d.trainState != null) {
                    System.arraycopy(d.trainState, 0, t.shadowTrainState, 0, Math.min(d.trainState.length, 16));
                }
                t.shadowCabDir = d.cabDir;
                t.shadowFormationId = d.formationId;
                t.shadowEntryId = d.entryId;
                t.shadowEntryDir = d.entryDir;
                t.shadowFormationSize = d.formationSize;
                t.shadowBogies[0].rotationYaw = t.shadowBogies[0].prevRotationYaw = d.bogie0Yaw;
                t.shadowBogies[0].rotationPitch = t.shadowBogies[0].prevRotationPitch = d.bogie0Pitch;
                t.shadowBogies[0].rotationRoll = t.shadowBogies[0].prevRotationRoll = d.bogie0Roll;
                t.shadowBogies[1].rotationYaw = t.shadowBogies[1].prevRotationYaw = d.bogie1Yaw;
                t.shadowBogies[1].rotationPitch = t.shadowBogies[1].prevRotationPitch = d.bogie1Pitch;
                t.shadowBogies[1].rotationRoll = t.shadowBogies[1].prevRotationRoll = d.bogie1Roll;
                t.updateShadowBogiePositions();
                if (d.stateNbt != null) {
                    t.getModelSet();
                    t.getResourceState().readFromNBT(d.stateNbt);
                    entry.latestServerStateNbt = (NBTTagCompound) d.stateNbt.copy();
                }
                // 初期状態のドア・方向幕・座席角を即座に合わせる（初回フレームの一瞬ズレ防止）
                t.seatRotation = (t.getTrainDirection() == 0) ? -EntityVehicleBase.MAX_SEAT_ROTATION
                        : EntityVehicleBase.MAX_SEAT_ROTATION;
                t.rollsignV = t.rollsignAnimation = t.getTrainStateData(8) * 16;
                int ds = t.getTrainStateData(TrainState.TrainStateType.State_Door.id);
                t.doorMoveR = ((ds & 1) == 1) ? EntityVehicleBase.MAX_DOOR_MOVE : 0;
                t.doorMoveL = ((ds & 2) == 2) ? EntityVehicleBase.MAX_DOOR_MOVE : 0;
                entry.shadowEntity = t;
            } else if (MessageFarEntitySync.isVehicleKind(d.kind)) {
                DhShadowVehicle v = new DhShadowVehicle(world, d.entityId, d.kind);
                v.setPosition(d.x, d.y, d.z);
                v.lastTickPosX = v.prevPosX = v.targetX = d.x;
                v.lastTickPosY = v.prevPosY = v.targetY = d.y;
                v.lastTickPosZ = v.prevPosZ = v.targetZ = d.z;
                v.rotationYaw = v.prevRotationYaw = v.targetYaw = d.yaw;
                v.rotationPitch = v.prevRotationPitch = v.targetPitch = d.pitch;
                v.rotationRoll = v.prevRotationRoll = v.targetRoll = d.roll;
                v.shadowSpeed = d.speed;
                v.shadowPackedLight = d.packedLight;
                v.setModelName(d.modelName);
                if (d.stateNbt != null) {
                    v.getModelSet();
                    v.getResourceState().readFromNBT(d.stateNbt);
                }
                entry.shadowEntity = v;
            } else if (MessageFarEntitySync.isInstalledKind(d.kind)) {
                DhShadowInstalled io = new DhShadowInstalled(world, d.entityId, d.kind);
                io.setPosition(d.x, d.y, d.z);
                io.lastTickPosX = io.prevPosX = d.x;
                io.lastTickPosY = io.prevPosY = d.y;
                io.lastTickPosZ = io.prevPosZ = d.z;
                io.rotationYaw = io.prevRotationYaw = d.yaw;
                io.rotationPitch = io.prevRotationPitch = d.pitch;
                io.rotationRoll = d.roll;
                io.shadowPackedLight = d.packedLight;
                io.setModelName(d.modelName);
                if (d.stateNbt != null) {
                    io.getModelSet();
                    io.getResourceState().readFromNBT(d.stateNbt);
                }
                entry.shadowEntity = io;
            } else if (MessageFarEntitySync.isCargoKind(d.kind)) {
                DhShadowCargo c = new DhShadowCargo(d.entityId, d.kind);
                c.modelName = d.modelName != null ? d.modelName : "";
                c.x = d.x;
                c.y = d.y;
                c.z = d.z;
                c.yaw = d.yaw;
                c.pitch = d.pitch;
                c.roll = d.roll;
                c.parentEntityId = d.parentEntityId;
                c.partX = d.partX;
                c.partY = d.partY;
                c.partZ = d.partZ;
                c.cargoId = d.cargoId;
                c.barrelYaw = d.barrelYaw;
                c.barrelPitch = d.barrelPitch;
                c.independent = (d.flags & MessageFarEntitySync.FLAG_INDEPENDENT) != 0;
                c.packedLight = d.packedLight;
                entry.shadowCargo = c;
            }
            return entry;
        } catch (Throwable t) {
            if (CrossTieConfig.farProxyDebugLogging) {
                CrossTie.LOGGER.warn("[CrossTie-DH-Entity] Failed to create shadow kind={} id={} model={}: {}", d.kind,
                        d.entityId, d.modelName, t.toString());
            }
            return null;
        }
    }

    private static void applyDeltaToEntry(ShadowEntry entry, EntityDelta d) {
        int m = d.mask & 0xFF;
        if (entry.shadowEntity instanceof DhShadowTrain) {
            DhShadowTrain t = (DhShadowTrain) entry.shadowEntity;
            if ((m & MessageFarEntityDelta.DELTA_POSE) != 0) {
                t.targetX = d.x;
                t.targetY = d.y;
                t.targetZ = d.z;
                t.targetYaw = d.yaw;
                t.targetPitch = d.pitch;
                t.targetRoll = d.roll;
                t.shadowSpeed = d.speed;
                t.interpTicks = INTERP_STEPS;
            }
            if ((m & MessageFarEntityDelta.DELTA_TRAIN_STATE) != 0 && d.trainState != null) {
                System.arraycopy(d.trainState, 0, t.shadowTrainState, 0, Math.min(d.trainState.length, 16));
                t.shadowCabDir = d.cabDir;
            }
            if ((m & MessageFarEntityDelta.DELTA_FORMATION) != 0) {
                t.shadowFormationId = d.formationId;
                t.shadowEntryId = d.entryId;
                t.shadowEntryDir = d.entryDir;
                t.shadowFormationSize = d.formationSize;
            }
            if ((m & MessageFarEntityDelta.DELTA_MODEL) != 0) {
                t.setModelName(d.modelName);
            }
            if ((m & MessageFarEntityDelta.DELTA_STATE_NBT) != 0 && d.stateNbt != null) {
                entry.latestServerStateNbt = (NBTTagCompound) d.stateNbt.copy();
                try {
                    t.getResourceState().readFromNBT(d.stateNbt);
                } catch (Throwable ignored) {
                }
                // クライアントに実体 Entity が残っている場合（アンロード直後のホームドア SZ_isFD 参照等）も
                // ローカルの DataMap を最新化して再開閉・状態ズレを防止
                if (entry.entityId >= 0) {
                    Minecraft mc = Minecraft.getMinecraft();
                    World w = (mc != null) ? mc.theWorld : null;
                    if (w != null) {
                        Entity live = w.getEntityByID(entry.entityId);
                        if (live instanceof EntityVehicleBase && !live.isDead) {
                            applyServerStateNbtLocally((EntityVehicleBase<?>) live, entry.latestServerStateNbt);
                        }
                    }
                }
            }
            if ((m & MessageFarEntityDelta.DELTA_LIGHT) != 0) {
                t.shadowPackedLight = d.packedLight;
            }
            if ((m & MessageFarEntityDelta.DELTA_BOGIE_ROT) != 0) {
                t.shadowBogies[0].rotationYaw = MessageFarEntityDelta.unpackAngle(d.bogie0Yaw);
                t.shadowBogies[0].rotationPitch = MessageFarEntityDelta.unpackAngle(d.bogie0Pitch);
                t.shadowBogies[0].rotationRoll = MessageFarEntityDelta.unpackAngle(d.bogie0Roll);
                t.shadowBogies[1].rotationYaw = MessageFarEntityDelta.unpackAngle(d.bogie1Yaw);
                t.shadowBogies[1].rotationPitch = MessageFarEntityDelta.unpackAngle(d.bogie1Pitch);
                t.shadowBogies[1].rotationRoll = MessageFarEntityDelta.unpackAngle(d.bogie1Roll);
            }
        } else if (entry.shadowEntity instanceof DhShadowVehicle) {
            DhShadowVehicle v = (DhShadowVehicle) entry.shadowEntity;
            if ((m & MessageFarEntityDelta.DELTA_POSE) != 0) {
                v.targetX = d.x;
                v.targetY = d.y;
                v.targetZ = d.z;
                v.targetYaw = d.yaw;
                v.targetPitch = d.pitch;
                v.targetRoll = d.roll;
                v.shadowSpeed = d.speed;
                v.interpTicks = INTERP_STEPS;
            }
            if ((m & MessageFarEntityDelta.DELTA_MODEL) != 0) {
                v.setModelName(d.modelName);
            }
            if ((m & MessageFarEntityDelta.DELTA_STATE_NBT) != 0 && d.stateNbt != null) {
                try {
                    v.getResourceState().readFromNBT(d.stateNbt);
                } catch (Throwable ignored) {
                }
            }
            if ((m & MessageFarEntityDelta.DELTA_LIGHT) != 0) {
                v.shadowPackedLight = d.packedLight;
            }
        } else if (entry.shadowCargo != null) {
            DhShadowCargo c = entry.shadowCargo;
            if ((m & MessageFarEntityDelta.DELTA_POSE) != 0) {
                c.x = d.x;
                c.y = d.y;
                c.z = d.z;
                c.yaw = d.yaw;
                c.pitch = d.pitch;
                c.roll = d.roll;
            }
            if ((m & MessageFarEntityDelta.DELTA_MODEL) != 0 && d.modelName != null) {
                c.modelName = d.modelName;
                c.containerSet = null;
                c.firearmSet = null;
            }
            if ((m & MessageFarEntityDelta.DELTA_LIGHT) != 0) {
                c.packedLight = d.packedLight;
            }
            if ((m & MessageFarEntityDelta.DELTA_ARTILLERY) != 0) {
                c.barrelYaw = d.barrelYaw;
                c.barrelPitch = d.barrelPitch;
            }
        }
    }

    private void checkDimension(World world) {
        int dimId = (world.provider != null) ? world.provider.dimensionId : 0;
        if (dimId != currentDimId) {
            clearAll();
            currentDimId = dimId;
        }
    }

    @SuppressWarnings("null")
    @SubscribeEvent
    public void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        Minecraft mc = Minecraft.getMinecraft();
        World world = (mc != null) ? mc.theWorld : null;
        if (world == null) {
            if (!shadows.isEmpty() || lastSentEnabled) {
                clearAll();
                currentDimId = Integer.MIN_VALUE;
            }
            return;
        }
        checkDimension(world);

        // DH の有無・設定に関わらず、チャンク再ロード後の RTM 車両・台車・座席の Chunk.entityLists 欠落
        // （クリック判定・当たり判定消失）を常時修復する（通常時は pendingChunkReattachTicks==0 でコスト 0）
        if (!mc.isGamePaused() && pendingChunkReattachTicks > 0) {
            if ((pendingChunkReattachTicks % 5) == 0) {
                reattachRtmEntitiesToLoadedChunks(world);
            }
            pendingChunkReattachTicks--;
        }

        // サーバーへの Opt-in 能力通知（設置物＝車止め/ATC/検知器/地上子は farProxyEnabled で常時有効、
        // 列車・ビークル・貨車は isDHTrainRendererActivated で制御）
        boolean active = CrossTieConfig.farProxyEnabled && DistantHorizonsCompat.isDhRenderingActive();
        boolean includeVehicles = active && CrossTieConfig.isDHTrainRendererActivated;
        if (!active && !lastSentEnabled) {
            if (!shadows.isEmpty()) {
                shadows.clear();
                DhShadowSoundTracker.INSTANCE.clearAll();
            }
            return;
        }
        int effRange = active ? DistantHorizonsCompat.getEffectiveFarProxyRangeChunks() : 0;
        int clientDist = DistantHorizonsCompat.getClientRenderDistanceChunks();
        boolean capsChanged = (active != lastSentEnabled || includeVehicles != lastSentIncludeVehicles
                || effRange != lastSentRange || clientDist != lastSentClientDist);
        boolean periodicRetry = active && shadows.isEmpty() && (++capsTickCounter >= CAPS_RETRY_INTERVAL_TICKS);
        if (capsChanged || periodicRetry) {
            capsTickCounter = 0;
            lastSentEnabled = active;
            lastSentIncludeVehicles = includeVehicles;
            lastSentRange = effRange;
            lastSentClientDist = clientDist;
            try {
                CrossTiePacketHandler.INSTANCE
                        .sendToServer(new MessageDhEntityClientCaps(active, effRange, clientDist, includeVehicles));
            } catch (Throwable ignored) {
            }
            if (!active) {
                shadows.clear();
                DhShadowSoundTracker.INSTANCE.clearAll();
                return;
            }
            if (!includeVehicles && !shadows.isEmpty()) {
                java.util.Iterator<Map.Entry<Integer, ShadowEntry>> sit = shadows.entrySet().iterator();
                while (sit.hasNext()) {
                    ShadowEntry se = sit.next().getValue();
                    if (se == null || !MessageFarEntitySync.isInstalledKind(se.kind)) {
                        sit.remove();
                    }
                }
                DhShadowSoundTracker.INSTANCE.clearAll();
            }
        }

        if (!active || mc.isGamePaused() || shadows.isEmpty()) {
            return;
        }

        // 毎 tick（20Hz、1tick の間引きもなし）全シャドウを更新＆実 Entity と 0 フレーム引き継ぎ（R-10）
        for (ShadowEntry entry : shadows.values()) {
            if (entry.entityId >= 0) {
                Entity live = world.getEntityByID(entry.entityId);
                if (live instanceof EntityTrainBase && !live.isDead && isEntityChunkLoaded(world, live)) {
                    EntityTrainBase liveTrain = (EntityTrainBase) live;
                    boolean ready = isLiveTrainReady(liveTrain);
                    if (ready) {
                        if (!entry.liveActive && entry.shadowEntity instanceof DhShadowTrain) {
                            // シャドウ → 実 Entity 引き継ぎ（初回 / TP・境界進入）
                            copyTrainStateToLive((DhShadowTrain) entry.shadowEntity, liveTrain);
                            if (entry.latestServerStateNbt != null) {
                                applyServerStateNbtLocally(liveTrain, entry.latestServerStateNbt);
                            }
                            ensureEntityInLoadedChunk(world, liveTrain);
                            EntityBogie b0 = liveTrain.getBogie(0);
                            EntityBogie b1 = liveTrain.getBogie(1);
                            if (b0 != null)
                                ensureEntityInLoadedChunk(world, b0);
                            if (b1 != null)
                                ensureEntityInLoadedChunk(world, b1);
                            pendingChunkReattachTicks = Math.max(pendingChunkReattachTicks, 40);
                            DhShadowSoundTracker.INSTANCE.handoffToLiveTrain(liveTrain);
                            entry.liveHandedOff = true;
                        } else if (entry.shadowEntity instanceof DhShadowTrain) {
                            // 境界内では実 Entity → シャドウへ逆同期（離脱時の 0 フレーム連続性維持）
                            copyTrainStateFromLive(liveTrain, (DhShadowTrain) entry.shadowEntity);
                        }
                        entry.liveActive = true;
                        continue;
                    }
                } else if (live != null && !live.isDead && !(entry.shadowEntity instanceof DhShadowTrain)
                        && isEntityChunkLoaded(world, live)) {
                    if (!entry.liveActive) {
                        ensureEntityInLoadedChunk(world, live);
                    }
                    entry.liveActive = true;
                    continue;
                }
            }
            entry.liveActive = false;
            entry.liveHandedOff = false;

            if (entry.shadowEntity instanceof DhShadowTrain) {
                ((DhShadowTrain) entry.shadowEntity).tickShadow();
            } else if (entry.shadowEntity instanceof DhShadowVehicle) {
                ((DhShadowVehicle) entry.shadowEntity).tickShadow();
            }
        }

        // 無音サウンド進捗トラッカー＆TP シーク監視
        DhShadowSoundTracker.INSTANCE.tick(shadows, mc.renderViewEntity);
    }

    private static boolean isLiveTrainReady(EntityTrainBase live) {
        try {
            Object ms = live.getModelSet();
            return (ms instanceof ModelSetVehicleBase) && !((ModelSetVehicleBase<?>) ms).isDummy();
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static void copyTrainStateToLive(DhShadowTrain src, EntityTrainBase dst) {
        dst.ticksExisted = src.ticksExisted;
        dst.wheelRotationL = src.wheelRotationL;
        dst.wheelRotationR = src.wheelRotationR;
        dst.doorMoveL = src.doorMoveL;
        dst.doorMoveR = src.doorMoveR;
        dst.pantograph_F = src.pantograph_F;
        dst.pantograph_B = src.pantograph_B;
        dst.rollsignAnimation = src.rollsignAnimation;
        dst.rollsignV = src.rollsignV;
        dst.seatRotation = src.seatRotation;
        dst.brakeCount = src.brakeCount;
        dst.brakeAirCount = src.brakeAirCount;
        dst.complessorActive = src.complessorActive;
    }

    private static void copyTrainStateFromLive(EntityTrainBase src, DhShadowTrain dst) {
        dst.ticksExisted = src.ticksExisted;
        dst.wheelRotationL = src.wheelRotationL;
        dst.wheelRotationR = src.wheelRotationR;
        dst.doorMoveL = src.doorMoveL;
        dst.doorMoveR = src.doorMoveR;
        dst.pantograph_F = src.pantograph_F;
        dst.pantograph_B = src.pantograph_B;
        dst.rollsignAnimation = src.rollsignAnimation;
        dst.rollsignV = src.rollsignV;
        dst.seatRotation = src.seatRotation;
        dst.brakeCount = src.brakeCount;
        dst.brakeAirCount = src.brakeAirCount;
        dst.complessorActive = src.complessorActive;
        dst.setPosition(src.posX, src.posY, src.posZ);
        dst.prevPosX = src.prevPosX;
        dst.prevPosY = src.prevPosY;
        dst.prevPosZ = src.prevPosZ;
        dst.lastTickPosX = src.lastTickPosX;
        dst.lastTickPosY = src.lastTickPosY;
        dst.lastTickPosZ = src.lastTickPosZ;
        dst.rotationYaw = src.rotationYaw;
        dst.rotationPitch = src.rotationPitch;
        dst.rotationRoll = src.rotationRoll;
        dst.prevRotationYaw = src.prevRotationYaw;
        dst.prevRotationPitch = src.prevRotationPitch;
        dst.prevRotationRoll = src.prevRotationRoll;
        dst.updateShadowBogiePositions();
    }
}
