package net.suzumiya.crosstie.proxy;

import cpw.mods.fml.common.event.FMLInitializationEvent;
import cpw.mods.fml.common.event.FMLPostInitializationEvent;
import jp.ngt.rtm.entity.train.EntityTrainBase;
import net.minecraft.entity.Entity;

import java.util.List;

/**
 * 共通（および専用サーバー）側 Proxy。
 *
 * <p>
 * 専用サーバーでは本クラスのみがロードされ、クライアント専用クラスは一切参照されない。
 * クライアント専用処理は {@link ClientProxy} 側でオーバーライドする。
 * </p>
 */
public class CommonProxy {

    public void init(FMLInitializationEvent event) {
    }

    public void postInit(FMLPostInitializationEvent event) {
    }

    public EntityTrainBase getClientStandingTrain() {
        return null;
    }

    public void clearClientStandingTrain(EntityTrainBase train) {
    }

    public void onTrainStandingUpdateClient(EntityTrainBase train, List<Entity> nearby, float dYaw,
            double halfLength, double halfWidth, double speed) {
    }
}
