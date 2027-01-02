package net.suzumiya.crosstie.mixins.rtm;

import cpw.mods.fml.common.network.simpleimpl.IMessage;
import cpw.mods.fml.common.network.simpleimpl.SimpleNetworkWrapper;
import jp.ngt.rtm.entity.train.EntityBogie;
import jp.ngt.rtm.entity.train.EntityTrainBase;
import jp.ngt.rtm.entity.vehicle.VehicleTrackerEntry;
import jp.ngt.rtm.network.PacketVehicleMovement;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityTrackerEntry;
import net.minecraft.entity.player.EntityPlayerMP;
import net.suzumiya.crosstie.CrossTieConfig;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.List;
import java.util.Set;

/**
 * 連結車両走行時のめり込み防止（送信位相統一）および
 * P2-T2: {@link VehicleTrackerEntry#sendLocationToAllClients} の
 * {@code sendToAll} → {@code trackingPlayers} 限定送信＋完全停車中パケット間引き（共通・専用サーバー非破綻）。
 */
@Mixin(value = VehicleTrackerEntry.class, remap = false)
public abstract class VehicleTrackerSyncPhaseMixin {

    @Unique private boolean crosstie$hasLastSentMove = false;
    @Unique private int crosstie$lastMoveX;
    @Unique private int crosstie$lastMoveY;
    @Unique private int crosstie$lastMoveZ;
    @Unique private float crosstie$lastMoveYaw;
    @Unique private float crosstie$lastMovePitch;
    @Unique private float crosstie$lastMoveRoll;
    @Unique private float crosstie$lastMoveSpeed;
    @Unique private int crosstie$idleSkipCount = 0;

    @Inject(method = { "sendLocationToAllClients", "func_73122_a" }, at = @At("HEAD"), require = 0, remap = false)
    private void crosstie$syncTrainBroadcastPhase(List<?> players, CallbackInfo ci) {
        if (!CrossTieConfig.fixConnectedTrainClipping) {
            return;
        }
        EntityTrackerEntry self = (EntityTrackerEntry) (Object) this;
        Entity entity = self.myEntity;
        if ((entity instanceof EntityTrainBase || entity instanceof EntityBogie) && entity.worldObj != null) {
            self.ticks = (int) (entity.worldObj.getTotalWorldTime() & 0x7FFFFFFFL);
        }
    }

    @Redirect(
            method = { "sendLocationToAllClients", "func_73122_a" },
            at = @At(
                    value = "INVOKE",
                    target = "Lcpw/mods/fml/common/network/simpleimpl/SimpleNetworkWrapper;sendToAll(Lcpw/mods/fml/common/network/simpleimpl/IMessage;)V",
                    remap = false
            ),
            require = 0,
            remap = false
    )
    private void crosstie$sendToTrackingPlayersOnly(SimpleNetworkWrapper wrapper, IMessage message) {
        EntityTrackerEntry self = (EntityTrackerEntry) (Object) this;
        Set<?> tracked = self.trackingPlayers;
        if (tracked == null || tracked.isEmpty()) {
            return;
        }

        if (message instanceof PacketVehicleMovement) {
            PacketVehicleMovement pkt = (PacketVehicleMovement) message;
            if (this.crosstie$hasLastSentMove
                    && this.crosstie$lastMoveX == pkt.trainX
                    && this.crosstie$lastMoveY == pkt.trainY
                    && this.crosstie$lastMoveZ == pkt.trainZ
                    && this.crosstie$lastMoveYaw == pkt.trainYaw
                    && this.crosstie$lastMovePitch == pkt.trainPitch
                    && this.crosstie$lastMoveRoll == pkt.trainRoll
                    && this.crosstie$lastMoveSpeed == pkt.trainSpeed) {
                // 完全停車中は 20 サイクル（約 3 秒）に 1 回のハートビートのみ送信
                if (++this.crosstie$idleSkipCount < 20) {
                    return;
                }
                this.crosstie$idleSkipCount = 0;
            } else {
                this.crosstie$lastMoveX = pkt.trainX;
                this.crosstie$lastMoveY = pkt.trainY;
                this.crosstie$lastMoveZ = pkt.trainZ;
                this.crosstie$lastMoveYaw = pkt.trainYaw;
                this.crosstie$lastMovePitch = pkt.trainPitch;
                this.crosstie$lastMoveRoll = pkt.trainRoll;
                this.crosstie$lastMoveSpeed = pkt.trainSpeed;
                this.crosstie$hasLastSentMove = true;
                this.crosstie$idleSkipCount = 0;
            }
        }

        for (Object obj : tracked) {
            if (obj instanceof EntityPlayerMP) {
                wrapper.sendTo(message, (EntityPlayerMP) obj);
            }
        }
    }
}
