package net.suzumiya.crosstie.mixins.rtm;

import jp.ngt.rtm.block.tileentity.TileEntityFlag;
import jp.ngt.rtm.block.tileentity.TileEntityPipe;
import jp.ngt.rtm.block.tileentity.TileEntitySignBoard;
import jp.ngt.rtm.electric.TileEntitySpeaker;
import jp.ngt.rtm.item.ItemInstalledObject;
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
 * B-6: {@link ItemInstalledObject} 設置時に、スポイト／空中右クリで記録した
 * 看板・旗のテクスチャ名、および旗・スピーカー・パイプのオフセット／回転／スケールを復元する共通 Mixin。
 *
 * <p>クライアント・サーバー両方でデフォルトテクスチャ設定自体を差し替えることで、
 * 設置直後の一瞬のデフォルトモデル表示および看板の光源値（{@code lightValue}）残留による
 * 明るさ異常を防ぐ。</p>
 */
@Mixin(value = ItemInstalledObject.class, remap = false)
public abstract class ItemInstalledObjectPipetteMixin {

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
        if (world == null || itemStack == null || !itemStack.hasTagCompound()) {
            return;
        }
        String tex = itemStack.getTagCompound().getString(PipetteServerHelper.NBT_TEXTURE);
        if (tex != null && !tex.isEmpty()) {
            CROSSTIE$PENDING_TEXTURE.set(tex);
        }
        int tx = x;
        int ty = y;
        int tz = z;
        switch (side) {
            case 0: ty--; break;
            case 1: ty++; break;
            case 2: tz--; break;
            case 3: tz++; break;
            case 4: tx--; break;
            case 5: tx++; break;
            default: break;
        }
        if (world.isAirBlock(tx, ty, tz)) {
            CROSSTIE$PLACED_POS.set(new int[] { tx, ty, tz });
        }
    }

    @Redirect(
            method = { "onItemUse", "func_77648_a" },
            at = @At(value = "INVOKE", target = "Ljp/ngt/rtm/block/tileentity/TileEntitySignBoard;setTexture(Ljava/lang/String;)V", remap = false),
            require = 0,
            remap = false)
    private void crosstie$redirectSignBoardTexture(TileEntitySignBoard tile, String defaultTex) {
        String override = CROSSTIE$PENDING_TEXTURE.get();
        tile.setTexture((override != null && !override.isEmpty()) ? override : defaultTex);
        if (tile.getWorldObj() != null) {
            tile.getWorldObj().func_147451_t(tile.xCoord, tile.yCoord, tile.zCoord);
        }
    }

    @Redirect(
            method = { "onItemUse", "func_77648_a" },
            at = @At(value = "INVOKE", target = "Ljp/ngt/rtm/block/tileentity/TileEntityFlag;setTexture(Ljava/lang/String;)V", remap = false),
            require = 0,
            remap = false)
    private void crosstie$redirectFlagTexture(TileEntityFlag tile, String defaultTex) {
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
        if (world == null || itemStack == null || !itemStack.hasTagCompound() || placed == null) {
            return;
        }

        TileEntity te = world.getTileEntity(placed[0], placed[1], placed[2]);
        if (te == null) {
            return;
        }

        if (te instanceof TileEntityFlag) {
            if (ItemWithModel.hasOffset(itemStack)) {
                ItemWithModel.applyOffsetToTileEntity(itemStack, (TileEntityFlag) te);
            }
        } else if (te instanceof TileEntitySpeaker) {
            if (ItemWithModel.hasOffset(itemStack)) {
                ItemWithModel.applyOffsetToTileEntity(itemStack, (TileEntitySpeaker) te);
            }
        } else if (te instanceof TileEntityPipe) {
            if (ItemWithModel.hasOffset(itemStack)) {
                ItemWithModel.applyOffsetToTileEntity(itemStack, (TileEntityPipe) te);
            }
        }
    }
}
