package net.suzumiya.crosstie.mixins.ngtlib;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import jp.ngt.ngtlib.block.NGTObject;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.EnumChatFormatting;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Overwrite;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;

import java.util.List;
import java.util.WeakHashMap;

/**
 * P2-R4: {@link NGTObject#addInformation} でツールチップ表示中に毎フレーム GZIP 解凍していた問題を
 * {@link WeakHashMap} キャッシュで解消する（クライアント専用）。
 */
@SideOnly(Side.CLIENT)
@Mixin(value = NGTObject.class, remap = false)
public abstract class NGTObjectTooltipCacheMixin {

    @Shadow
    private static NBTTagCompound decompress(NBTTagCompound data) {
        return null;
    }

    @Unique
    private static final WeakHashMap<NBTTagCompound, int[]> CROSSTIE$SIZE_CACHE = new WeakHashMap<NBTTagCompound, int[]>(64);

    /**
     * @author CrossTie
     * @reason ミニチュア等のツールチップ描画時に毎フレーム発生する GZIP 解凍をキャッシュする。
     */
    @SuppressWarnings({ "rawtypes", "unchecked" })
    @Overwrite
    public static void addInformation(List list, NBTTagCompound data, float scale) {
        if (data == null) {
            return;
        }
        int[] dims = CROSSTIE$SIZE_CACHE.get(data);
        if (dims == null) {
            NBTTagCompound target = data;
            if (data.hasKey("ByteData")) {
                target = decompress(data);
            }
            int x = target != null ? target.getInteger("SizeX") : 0;
            int y = target != null ? target.getInteger("SizeY") : 0;
            int z = target != null ? target.getInteger("SizeZ") : 0;
            dims = new int[] { x, y, z };
            CROSSTIE$SIZE_CACHE.put(data, dims);
        }
        list.add(EnumChatFormatting.GRAY + "Size : " + dims[0] + " x " + dims[1] + " x " + dims[2]);
        list.add(EnumChatFormatting.GRAY + "Scale : " + scale);
    }
}
