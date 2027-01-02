package net.suzumiya.crosstie.mixins.rtm;

import jp.ngt.rtm.block.tileentity.TileEntityRailroadSign;
import jp.ngt.rtm.item.ItemRailroadSign;
import jp.ngt.rtm.item.ItemWithModel;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemStack;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.world.World;
import net.suzumiya.crosstie.server.PipetteServerHelper;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * B-6: {@link ItemRailroadSign}（停止位置目標・線路標識）設置時に、
 * スポイト／空中右クリで記録したテクスチャ名およびオフセット／回転／スケールを復元する共通 Mixin。
 *
 * <p>設置直後の {@code setTexture("textures/rrs/rrs_01.png")} 自体を差し替えることで、
 * 初回同期パケットからコピー済みテクスチャを送信し、一瞬のデフォルト表示を防ぐ。</p>
 */
@Mixin(value = ItemRailroadSign.class, remap = false)
public abstract class ItemRailroadSignPipetteMixin {

    @Unique
    private static final ThreadLocal<int[]> CROSSTIE$PLACED_POS = new ThreadLocal<int[]>();

    @Unique
    private static final ThreadLocal<String> CROSSTIE$PENDING_TEXTURE = new ThreadLocal<String>();

    @Inject(method = { "onItemUse", "func_77648_a" }, at = @At("HEAD"), require = 0, remap = false)
    private void crosstie$captureTargetAndTexture(ItemStack itemStack, EntityPlayer player, World world,
            int x, int y, int z, int side, float hitX, float hitY, float hitZ,
            CallbackInfoReturnable<Boolean> cir) {
        CROSSTIE$PLACED_POS.remove();
        CROSSTIE$PENDING_TEXTURE.remove();
        if (world == null || itemStack == null || !itemStack.hasTagCompound() || (side != 0 && side != 1)) {
            return;
        }
        String tex = itemStack.getTagCompound().getString(PipetteServerHelper.NBT_TEXTURE);
        if (tex != null && !tex.isEmpty()) {
            CROSSTIE$PENDING_TEXTURE.set(tex);
        }
        int ty = (side == 0) ? (y - 1) : (y + 1);
        if (world.isAirBlock(x, ty, z)) {
            CROSSTIE$PLACED_POS.set(new int[] { x, ty, z });
        }
    }

    @Redirect(
            method = { "onItemUse", "func_77648_a" },
            at = @At(value = "INVOKE", target = "Ljp/ngt/rtm/block/tileentity/TileEntityRailroadSign;setTexture(Ljava/lang/String;)V", remap = false),
            require = 0,
            remap = false)
    private void crosstie$redirectRrsTexture(TileEntityRailroadSign tile, String defaultTex) {
        String override = CROSSTIE$PENDING_TEXTURE.get();
        tile.setTexture((override != null && !override.isEmpty()) ? override : defaultTex);
    }

    @Inject(method = { "onItemUse", "func_77648_a" }, at = @At("RETURN"), require = 0, remap = false)
    private void crosstie$restorePipetteOffsets(ItemStack itemStack, EntityPlayer player, World world,
            int x, int y, int z, int side, float hitX, float hitY, float hitZ,
            CallbackInfoReturnable<Boolean> cir) {
        int[] placed = CROSSTIE$PLACED_POS.get();
        CROSSTIE$PLACED_POS.remove();
        CROSSTIE$PENDING_TEXTURE.remove();
        if (world == null || world.isRemote || itemStack == null || !itemStack.hasTagCompound() || placed == null) {
            return;
        }

        TileEntity te = world.getTileEntity(placed[0], placed[1], placed[2]);
        if (!(te instanceof TileEntityRailroadSign)) {
            return;
        }
        if (ItemWithModel.hasOffset(itemStack)) {
            ItemWithModel.applyOffsetToTileEntity(itemStack, (TileEntityRailroadSign) te);
        }
    }
}
