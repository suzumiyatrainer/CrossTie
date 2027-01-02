package net.suzumiya.crosstie.server;

import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.world.World;
import net.minecraft.world.WorldSavedData;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * ディメンション単位で材質上書き状態（Entity は UUID、TileEntity は座標）を NBT 永続化する {@link WorldSavedData}。
 */
public class MaterialOverrideWorldData extends WorldSavedData {

    public static final String DATA_NAME = "crosstie_material_overrides";

    public final Map<UUID, Map<Integer, String>> entityOverrides = new HashMap<UUID, Map<Integer, String>>();
    public final Map<Long, Map<Integer, String>> tileOverrides = new HashMap<Long, Map<Integer, String>>();

    public MaterialOverrideWorldData() {
        super(DATA_NAME);
    }

    public MaterialOverrideWorldData(String name) {
        super(name);
    }

    public static MaterialOverrideWorldData get(World world) {
        if (world == null || world.perWorldStorage == null) {
            return null;
        }
        MaterialOverrideWorldData data = (MaterialOverrideWorldData) world.perWorldStorage
                .loadData(MaterialOverrideWorldData.class, DATA_NAME);
        if (data == null) {
            data = new MaterialOverrideWorldData(DATA_NAME);
            world.perWorldStorage.setData(DATA_NAME, data);
        }
        return data;
    }

    public static long packBlockPos(int x, int y, int z) {
        return (((long) x & 0x3FFFFFFL) << 38) | (((long) z & 0x3FFFFFFL) << 12) | ((long) y & 0xFFFL);
    }

    public static int unpackX(long packed) {
        return (int) (packed >> 38);
    }

    public static int unpackY(long packed) {
        return (int) ((packed << 52) >> 52);
    }

    public static int unpackZ(long packed) {
        return (int) ((packed << 26) >> 38);
    }

    @Override
    public void readFromNBT(NBTTagCompound nbt) {
        this.entityOverrides.clear();
        this.tileOverrides.clear();

        NBTTagList entityList = nbt.getTagList("EntityOverrides", 10);
        for (int i = 0; i < entityList.tagCount(); i++) {
            NBTTagCompound tag = entityList.getCompoundTagAt(i);
            UUID uuid = new UUID(tag.getLong("UUIDMost"), tag.getLong("UUIDLeast"));
            Map<Integer, String> mats = readMaterials(tag.getTagList("Materials", 10));
            if (!mats.isEmpty()) {
                this.entityOverrides.put(uuid, mats);
            }
        }

        NBTTagList tileList = nbt.getTagList("TileOverrides", 10);
        for (int i = 0; i < tileList.tagCount(); i++) {
            NBTTagCompound tag = tileList.getCompoundTagAt(i);
            long key = packBlockPos(tag.getInteger("X"), tag.getInteger("Y"), tag.getInteger("Z"));
            Map<Integer, String> mats = readMaterials(tag.getTagList("Materials", 10));
            if (!mats.isEmpty()) {
                this.tileOverrides.put(key, mats);
            }
        }
    }

    @Override
    public void writeToNBT(NBTTagCompound nbt) {
        NBTTagList entityList = new NBTTagList();
        for (Map.Entry<UUID, Map<Integer, String>> entry : this.entityOverrides.entrySet()) {
            if (entry.getValue() == null || entry.getValue().isEmpty()) {
                continue;
            }
            NBTTagCompound tag = new NBTTagCompound();
            tag.setLong("UUIDMost", entry.getKey().getMostSignificantBits());
            tag.setLong("UUIDLeast", entry.getKey().getLeastSignificantBits());
            tag.setTag("Materials", writeMaterials(entry.getValue()));
            entityList.appendTag(tag);
        }
        nbt.setTag("EntityOverrides", entityList);

        NBTTagList tileList = new NBTTagList();
        for (Map.Entry<Long, Map<Integer, String>> entry : this.tileOverrides.entrySet()) {
            if (entry.getValue() == null || entry.getValue().isEmpty()) {
                continue;
            }
            long packed = entry.getKey();
            NBTTagCompound tag = new NBTTagCompound();
            tag.setInteger("X", unpackX(packed));
            tag.setInteger("Y", unpackY(packed));
            tag.setInteger("Z", unpackZ(packed));
            tag.setTag("Materials", writeMaterials(entry.getValue()));
            tileList.appendTag(tag);
        }
        nbt.setTag("TileOverrides", tileList);
    }

    private static Map<Integer, String> readMaterials(NBTTagList list) {
        Map<Integer, String> map = new HashMap<Integer, String>();
        for (int i = 0; i < list.tagCount(); i++) {
            NBTTagCompound m = list.getCompoundTagAt(i);
            int mat = m.getByte("Mat") & 0xFF;
            String path = m.getString("Path");
            if (path != null && !path.isEmpty()) {
                map.put(mat, path);
            }
        }
        return map;
    }

    private static NBTTagList writeMaterials(Map<Integer, String> map) {
        NBTTagList list = new NBTTagList();
        for (Map.Entry<Integer, String> e : map.entrySet()) {
            if (e.getValue() == null || e.getValue().isEmpty()) {
                continue;
            }
            NBTTagCompound m = new NBTTagCompound();
            m.setByte("Mat", (byte) (e.getKey() & 0xFF));
            m.setString("Path", e.getValue());
            list.appendTag(m);
        }
        return list;
    }
}
