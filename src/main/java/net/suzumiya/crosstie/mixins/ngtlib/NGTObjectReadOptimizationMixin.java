package net.suzumiya.crosstie.mixins.ngtlib;

import jp.ngt.ngtlib.block.BlockSet;
import jp.ngt.ngtlib.block.NGTObject;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Overwrite;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * P2-L7: {@link NGTObject#readFromNBT} の {@code IntStream}・Lambda・空 NBTs 時の 数万回
 * {@code String.valueOf(i)} アロケーションを排除する。 共通クラスのみ使用（専用サーバー非破綻）。
 */
@Mixin(value = NGTObject.class, remap = false)
public abstract class NGTObjectReadOptimizationMixin {

    /**
     * @author CrossTie
     * @reason ArrayList 初期容量指定・!nbts.hasNoTags() ガード・通常 for ループで GC とロード時間を削減する。
     */
    @SuppressWarnings("null")
    @Overwrite
    public static NGTObject readFromNBT(NBTTagCompound data) {
        if (data.hasKey("ByteData")) {
            // 圧縮形式は従来の展開経路へ委譲（decompress は private だが readFromNBT は通常展開済み NBT を受け取る）
            try {
                java.lang.reflect.Method m = NGTObject.class.getDeclaredMethod("decompress", NBTTagCompound.class);
                m.setAccessible(true);
                NBTTagCompound decomp = (NBTTagCompound) m.invoke(null, data);
                if (decomp != null) {
                    data = decomp;
                }
            } catch (Throwable ignored) {
            }
        }

        NBTTagList tagList2 = data.getTagList("IdList", 10);
        int idCount = tagList2.tagCount();
        Map<Integer, BlockSet> idMap = new HashMap<Integer, BlockSet>(Math.max(16, idCount * 2));
        idMap.put(Integer.valueOf(0), BlockSet.AIR);
        for (int i = 0; i < idCount; i++) {
            NBTTagCompound tag = tagList2.getCompoundTagAt(i);
            BlockSet set = BlockSet.readFromNBT(tag.getCompoundTag("Set"));
            idMap.put(Integer.valueOf(tag.getInteger("Id")), set);
        }

        int[] ids;
        if (data.hasKey("IData") || data.hasKey("Blocks")) {
            ids = data.hasKey("IData") ? data.getIntArray("IData") : data.getIntArray("Blocks");
        } else {
            byte[] bytes = data.getByteArray("BData");
            ids = new int[bytes.length];
            for (int i = 0; i < bytes.length; i++) {
                ids[i] = (int) bytes[i] + 128;
            }
        }

        List<BlockSet> list = new ArrayList<BlockSet>(ids != null ? ids.length : 0);
        if (ids != null) {
            NBTTagCompound nbts = data.getCompoundTag("NBTs");
            boolean hasNbts = (nbts != null && !nbts.hasNoTags());
            for (int i = 0; i < ids.length; i++) {
                BlockSet set = idMap.get(Integer.valueOf(ids[i]));
                if (set == null) {
                    set = BlockSet.AIR;
                }
                if (hasNbts) {
                    String key = String.valueOf(i);
                    if (nbts.hasKey(key)) {
                        list.add(set.setNBT(nbts.getCompoundTag(key)));
                        continue;
                    }
                }
                list.add(set);
            }
        }

        int x = data.getInteger("SizeX");
        int y = data.getInteger("SizeY");
        int z = data.getInteger("SizeZ");
        int ox = data.getInteger("OrigX");
        int oy = data.getInteger("OrigY");
        int oz = data.getInteger("OrigZ");

        NBTTagList tagList = data.getTagList("Entities", 10);
        return NGTObject.createNGTO(list, tagList, x, y, z, ox, oy, oz);
    }
}
