package net.suzumiya.crosstie.mixins.rtm;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import jp.ngt.ngtlib.math.Vec3;
import jp.ngt.rtm.entity.train.EntityBogie;
import jp.ngt.rtm.entity.train.EntityTrainBase;
import jp.ngt.rtm.modelpack.cfg.TrainConfig;
import jp.ngt.rtm.modelpack.modelset.ModelSetVehicleBase;
import net.minecraft.util.MathHelper;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Overwrite;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;

/**
 * P2-T4 (Client): {@link EntityBogie#updatePosAndRotationClient} の
 * 停車中毎 Tick {@code Vec3} 生成・回転計算および重複 {@code setPosition} を削減する（クライアント専用）。
 */
@SideOnly(Side.CLIENT)
@Mixin(value = EntityBogie.class, remap = false)
public abstract class EntityBogieClientOptMixin {

    @Shadow private int carPosRotationInc;
    @Shadow private float carYaw;
    @Shadow private float carPitch;
    @Shadow private float carRoll;
    @Shadow public float rotationRoll;

    @Shadow public abstract EntityTrainBase getTrain();
    @Shadow public abstract byte getBogieId();

    @Unique private boolean crosstie$hasLastTrainPose = false;
    @Unique private double crosstie$lastTrainX;
    @Unique private double crosstie$lastTrainY;
    @Unique private double crosstie$lastTrainZ;
    @Unique private float crosstie$lastTrainYaw;
    @Unique private float crosstie$lastTrainPitch;
    @Unique private Object crosstie$lastModelSet;

    /**
     * @author CrossTie
     * @reason 親車両の姿勢未変化時は Vec3 計算と setPosition を省略し、末尾の重複 setPosition も排除する。
     */
    @Overwrite
    protected void updatePosAndRotationClient() {
        EntityBogie self = (EntityBogie) (Object) this;
        self.prevPosX = self.posX;
        self.prevPosY = self.posY;
        self.prevPosZ = self.posZ;
        if (this.carPosRotationInc > 0) {
            float d0 = 1.0F / (float) this.carPosRotationInc;
            self.rotationYaw += MathHelper.wrapAngleTo180_float(this.carYaw - self.rotationYaw) * d0;
            self.rotationPitch += (this.carPitch - self.rotationPitch) * d0;
            this.rotationRoll += (this.carRoll - this.rotationRoll) * d0;
            --this.carPosRotationInc;
        }
        EntityTrainBase train = this.getTrain();
        if (train != null) {
            ModelSetVehicleBase<TrainConfig> modelSet = train.getModelSet();
            if (modelSet != null) {
                boolean poseSame = this.crosstie$hasLastTrainPose
                        && this.crosstie$lastModelSet == modelSet
                        && this.crosstie$lastTrainX == train.posX
                        && this.crosstie$lastTrainY == train.posY
                        && this.crosstie$lastTrainZ == train.posZ
                        && this.crosstie$lastTrainYaw == train.rotationYaw
                        && this.crosstie$lastTrainPitch == train.rotationPitch;
                if (!poseSame) {
                    float[][] pos = modelSet.getConfig().getBogiePos();
                    int bogieIndex = this.getBogieId();
                    Vec3 v31 = new Vec3(pos[bogieIndex][0], pos[bogieIndex][1], pos[bogieIndex][2]);
                    v31 = v31.rotateAroundX(train.rotationPitch);
                    v31 = v31.rotateAroundY(train.rotationYaw);
                    self.setPosition(train.posX + v31.getX(), train.posY + v31.getY(), train.posZ + v31.getZ());
                    this.crosstie$lastModelSet = modelSet;
                    this.crosstie$lastTrainX = train.posX;
                    this.crosstie$lastTrainY = train.posY;
                    this.crosstie$lastTrainZ = train.posZ;
                    this.crosstie$lastTrainYaw = train.rotationYaw;
                    this.crosstie$lastTrainPitch = train.rotationPitch;
                    this.crosstie$hasLastTrainPose = true;
                }
            }
        }
        self.setPosition(self.posX, self.posY, self.posZ);
        self.rotationYaw = self.rotationYaw % 360.0F;
        self.rotationPitch = self.rotationPitch % 360.0F;
    }
}
