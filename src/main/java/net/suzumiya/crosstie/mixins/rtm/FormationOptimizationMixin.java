package net.suzumiya.crosstie.mixins.rtm;

import jp.ngt.rtm.entity.train.EntityBogie;
import jp.ngt.rtm.entity.train.EntityTrainBase;
import jp.ngt.rtm.entity.train.util.Formation;
import jp.ngt.rtm.entity.train.util.FormationEntry;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Overwrite;
import org.spongepowered.asm.mixin.Shadow;

/**
 * P2-T7: {@link Formation} のホットパス（{@code getEntry}, {@code getControlCar}, {@code setSpeed},
 * {@code containBogie}）における毎回の {@code Arrays.stream(this.entries)}＋Lambda 生成を
 * ゼロアロケーションの通常 {@code for} ループへ置換する。
 * 共通クラスのみ使用（専用サーバー非破綻）。
 */
@Mixin(value = Formation.class, remap = false)
public abstract class FormationOptimizationMixin {

    @Shadow
    public FormationEntry[] entries;

    @Shadow
    private EntityTrainBase controlCar;

    @Shadow
    private float speed;

    /**
     * @author CrossTie
     * @reason Arrays.stream + Lambda アロケーションを廃止する。
     */
    @Overwrite
    public FormationEntry getEntry(EntityTrainBase par1) {
        if (par1 == null || this.entries == null) {
            return null;
        }
        FormationEntry[] arr = this.entries;
        for (int i = 0; i < arr.length; i++) {
            FormationEntry entry = arr[i];
            if (entry != null && par1.equals(entry.train)) {
                return entry;
            }
        }
        return null;
    }

    /**
     * @author CrossTie
     * @reason Arrays.stream + Lambda アロケーションを廃止する。
     */
    @Overwrite
    private EntityTrainBase getControlCar() {
        if (this.controlCar == null || !this.controlCar.isControlCar()) {
            FormationEntry[] arr = this.entries;
            if (arr != null) {
                for (int i = 0; i < arr.length; i++) {
                    FormationEntry entry = arr[i];
                    if (entry != null && entry.train != null && entry.train.isControlCar()) {
                        this.controlCar = entry.train;
                        break;
                    }
                }
            }
        }
        return this.controlCar;
    }

    /**
     * @author CrossTie
     * @reason Arrays.stream + Lambda アロケーションを廃止する。
     */
    @Overwrite
    public void setSpeed(float par1) {
        if (par1 == this.speed) {
            return;
        }
        FormationEntry[] arr = this.entries;
        if (arr != null) {
            for (int i = 0; i < arr.length; i++) {
                FormationEntry entry = arr[i];
                if (entry != null && entry.train != null) {
                    entry.train.setSpeed_NoSync(par1);
                }
            }
        }
        this.speed = par1;
    }

    /**
     * @author CrossTie
     * @reason 衝突判定ごとに呼ばれる containBogie の Stream 生成を廃止する。
     */
    @Overwrite
    public boolean containBogie(EntityBogie bogie) {
        if (bogie == null || this.entries == null) {
            return false;
        }
        FormationEntry[] arr = this.entries;
        for (int i = 0; i < arr.length; i++) {
            FormationEntry entry = arr[i];
            if (entry != null && entry.train != null) {
                EntityTrainBase train = entry.train;
                if (train.getBogie(0) == bogie || train.getBogie(1) == bogie) {
                    return true;
                }
            }
        }
        return false;
    }
}
