package net.suzumiya.crosstie.mixins.mcte;

import cpw.mods.fml.common.network.simpleimpl.IMessage;
import cpw.mods.fml.common.network.simpleimpl.MessageContext;
import jp.ngt.mcte.network.PacketGenerator;
import net.minecraft.block.Block;
import net.minecraft.world.World;
import net.suzumiya.crosstie.server.SafeMcteQueue;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * {@link PacketGenerator} のブロック設置をサーバースレッド上の {@link SafeMcteQueue} 経由に統合する。
 */
@Mixin(value = PacketGenerator.class, remap = false)
public abstract class PacketGeneratorSafeThreadMixin {

    @Shadow
    public abstract IMessage onMessage(PacketGenerator message, MessageContext ctx);

    @Unique
    private static final ThreadLocal<Boolean> CROSSTIE_DISPATCHED = new ThreadLocal<Boolean>();

    @Inject(method = "onMessage(Ljp/ngt/mcte/network/PacketGenerator;Lcpw/mods/fml/common/network/simpleimpl/MessageContext;)Lcpw/mods/fml/common/network/simpleimpl/IMessage;",
            at = @At("HEAD"), cancellable = true, remap = false)
    private void crosstie$dispatchToServerThread(
            final PacketGenerator message, final MessageContext ctx, CallbackInfoReturnable<IMessage> cir) {
        if (Boolean.TRUE.equals(CROSSTIE_DISPATCHED.get())) {
            return;
        }
        if (message == null || ctx == null || ctx.getServerHandler() == null) {
            return;
        }

        final PacketGenerator self = (PacketGenerator) (Object) this;
        if (!SafeMcteQueue.INSTANCE.isOnServerThread()) {
            SafeMcteQueue.INSTANCE.runOnServerThread(new Runnable() {
                @Override
                public void run() {
                    CROSSTIE_DISPATCHED.set(Boolean.TRUE);
                    try {
                        self.onMessage(message, ctx);
                    } finally {
                        CROSSTIE_DISPATCHED.remove();
                    }
                }
            });
            cir.setReturnValue(null);
        }
    }

    @Redirect(
            method = "onMessage(Ljp/ngt/mcte/network/PacketGenerator;Lcpw/mods/fml/common/network/simpleimpl/MessageContext;)Lcpw/mods/fml/common/network/simpleimpl/IMessage;",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/World;setBlock(IIILnet/minecraft/block/Block;II)Z", remap = true),
            remap = false,
            require = 0)
    private boolean crosstie$submitGeneratorBlockToSafeQueue(
            World world, int x, int y, int z, Block block, int meta, int flags) {
        return SafeMcteQueue.INSTANCE.submit(world, x, y, z, block, meta, null, true);
    }

    @Redirect(
            method = "onMessage(Ljp/ngt/mcte/network/PacketGenerator;Lcpw/mods/fml/common/network/simpleimpl/MessageContext;)Lcpw/mods/fml/common/network/simpleimpl/IMessage;",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/World;func_147465_d(IIILnet/minecraft/block/Block;II)Z", remap = false),
            remap = false,
            require = 0)
    private boolean crosstie$submitGeneratorBlockToSafeQueueSrg(
            World world, int x, int y, int z, Block block, int meta, int flags) {
        return SafeMcteQueue.INSTANCE.submit(world, x, y, z, block, meta, null, true);
    }
}
