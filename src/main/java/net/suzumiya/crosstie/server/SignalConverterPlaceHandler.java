package net.suzumiya.crosstie.server;

import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import jp.ngt.rtm.electric.TileEntitySignalConverter;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.tileentity.TileEntity;
import net.minecraftforge.event.world.BlockEvent;

/**
 * B-6: スポイトでコピーされた信号変換器（{@link TileEntitySignalConverter}）の
 * 比較演算子・チャンネル・信号強度・チャンクロード範囲を設置時に自動復元するハンドラ。
 */
public final class SignalConverterPlaceHandler {

    public static final SignalConverterPlaceHandler INSTANCE = new SignalConverterPlaceHandler();

    private SignalConverterPlaceHandler() {
    }

    @SubscribeEvent
    public void onBlockPlace(BlockEvent.PlaceEvent event) {
        if (event == null || event.world == null || event.world.isRemote || event.itemInHand == null) {
            return;
        }
        ItemStack stack = event.itemInHand;
        if (!stack.hasTagCompound()) {
            return;
        }
        NBTTagCompound tag = stack.getTagCompound();
        if (!tag.hasKey(PipetteServerHelper.NBT_SC_S0)) {
            return;
        }

        TileEntity te = event.world.getTileEntity(event.x, event.y, event.z);
        if (!(te instanceof TileEntitySignalConverter)) {
            return;
        }
        TileEntitySignalConverter sc = (TileEntitySignalConverter) te;
        if (tag.hasKey(PipetteServerHelper.NBT_SC_COMP)) {
            sc.setComparator(TileEntitySignalConverter.ComparatorType.getType(
                    tag.getInteger(PipetteServerHelper.NBT_SC_COMP)));
        }
        int s0 = tag.getInteger(PipetteServerHelper.NBT_SC_S0);
        int s1 = tag.hasKey(PipetteServerHelper.NBT_SC_S1) ? tag.getInteger(PipetteServerHelper.NBT_SC_S1) : 0;
        sc.setSignalLevel(s0, s1);
        sc.markDirty();
        event.world.markBlockForUpdate(event.x, event.y, event.z);
    }
}
