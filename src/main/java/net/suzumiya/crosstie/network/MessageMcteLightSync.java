package net.suzumiya.crosstie.network;

import cpw.mods.fml.common.network.simpleimpl.IMessage;
import io.netty.buffer.ByteBuf;
import net.minecraft.world.chunk.NibbleArray;
import net.minecraft.world.chunk.storage.ExtendedBlockStorage;

import java.io.ByteArrayOutputStream;
import java.util.zip.Deflater;

/**
 * MCTE によるブロック書き換え後のサーバー側光源配列 (BlockLight / SkyLight) を チャンクセクション (16x16x16)
 * 単位で Deflate 圧縮してクライアントへ軽量同期するパケット。
 */
public class MessageMcteLightSync implements IMessage {

    public static final int FLAG_BLOCK_LIGHT = 1;
    public static final int FLAG_SKY_LIGHT = 2;

    public int dimensionId;
    public int chunkX;
    public int chunkZ;
    public int sectionY;
    public byte flags;
    public byte[] compressedData;

    public MessageMcteLightSync() {
    }

    private MessageMcteLightSync(int dimensionId, int chunkX, int chunkZ, int sectionY, byte flags,
            byte[] compressedData) {
        this.dimensionId = dimensionId;
        this.chunkX = chunkX;
        this.chunkZ = chunkZ;
        this.sectionY = sectionY;
        this.flags = flags;
        this.compressedData = compressedData;
    }

    /**
     * 指定チャンクセクションの光源データから軽量同期パケットを生成する。
     */
    @SuppressWarnings("null")
    public static MessageMcteLightSync create(int dimensionId, int chunkX, int chunkZ, int sectionY,
            ExtendedBlockStorage storage, boolean hasSky) {
        if (storage == null) {
            return new MessageMcteLightSync(dimensionId, chunkX, chunkZ, sectionY, (byte) 0, null);
        }

        NibbleArray blockLight = storage.getBlocklightArray();
        NibbleArray skyLight = hasSky ? storage.getSkylightArray() : null;

        byte flags = 0;
        int rawLen = 0;
        if (blockLight != null && blockLight.data != null) {
            flags |= FLAG_BLOCK_LIGHT;
            rawLen += blockLight.data.length;
        }
        if (skyLight != null && skyLight.data != null) {
            flags |= FLAG_SKY_LIGHT;
            rawLen += skyLight.data.length;
        }
        if (flags == 0) {
            return new MessageMcteLightSync(dimensionId, chunkX, chunkZ, sectionY, (byte) 0, null);
        }

        byte[] raw = new byte[rawLen];
        int offset = 0;
        if ((flags & FLAG_BLOCK_LIGHT) != 0) {
            System.arraycopy(blockLight.data, 0, raw, offset, blockLight.data.length);
            offset += blockLight.data.length;
        }
        if ((flags & FLAG_SKY_LIGHT) != 0) {
            System.arraycopy(skyLight.data, 0, raw, offset, skyLight.data.length);
        }

        byte[] compressed = compress(raw);
        return new MessageMcteLightSync(dimensionId, chunkX, chunkZ, sectionY, flags, compressed);
    }

    private static byte[] compress(byte[] input) {
        Deflater deflater = new Deflater(Deflater.BEST_SPEED);
        try {
            deflater.setInput(input);
            deflater.finish();
            ByteArrayOutputStream baos = new ByteArrayOutputStream(Math.max(128, input.length / 4));
            byte[] buf = new byte[512];
            while (!deflater.finished()) {
                int count = deflater.deflate(buf);
                if (count <= 0) {
                    break;
                }
                baos.write(buf, 0, count);
            }
            return baos.toByteArray();
        } finally {
            deflater.end();
        }
    }

    @Override
    public void fromBytes(ByteBuf buf) {
        this.dimensionId = buf.readInt();
        this.chunkX = buf.readInt();
        this.chunkZ = buf.readInt();
        this.sectionY = buf.readByte() & 0xFF;
        this.flags = buf.readByte();
        int len = buf.readUnsignedShort();
        if (len > 0 && len <= 16384) {
            this.compressedData = new byte[len];
            buf.readBytes(this.compressedData);
        } else {
            this.compressedData = null;
        }
    }

    @Override
    public void toBytes(ByteBuf buf) {
        buf.writeInt(this.dimensionId);
        buf.writeInt(this.chunkX);
        buf.writeInt(this.chunkZ);
        buf.writeByte(this.sectionY);
        buf.writeByte(this.flags);
        if (this.compressedData != null && this.compressedData.length > 0) {
            buf.writeShort(this.compressedData.length);
            buf.writeBytes(this.compressedData);
        } else {
            buf.writeShort(0);
        }
    }
}
