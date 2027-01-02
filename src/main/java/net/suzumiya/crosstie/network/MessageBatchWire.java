package net.suzumiya.crosstie.network;

import cpw.mods.fml.common.network.ByteBufUtils;
import cpw.mods.fml.common.network.simpleimpl.IMessage;
import io.netty.buffer.ByteBuf;

/**
 * 複数点の碍子・コネクタ間のワイヤを一括で削除 / 置換・接続するためのパケット。
 */
public class MessageBatchWire implements IMessage {

    public static final byte MODE_DELETE = 0;
    public static final byte MODE_REPLACE_OR_CONNECT = 1;
    public static final int MAX_PAIRS = 128;
    public static final int MAX_MODEL_NAME_LENGTH = 256;

    public byte mode;
    public String wireModelName = "";
    public int pairCount;
    public int[] coords = new int[0];

    public MessageBatchWire() {
    }

    public MessageBatchWire(byte mode, String wireModelName, int[] coords, int pairCount) {
        this.mode = mode;
        this.wireModelName = wireModelName != null ? wireModelName : "";
        this.pairCount = Math.max(0, Math.min(MAX_PAIRS, pairCount));
        this.coords = coords != null ? coords : new int[0];
    }

    @Override
    public void fromBytes(ByteBuf buf) {
        this.mode = buf.readByte();
        this.wireModelName = ByteBufUtils.readUTF8String(buf);
        if (this.wireModelName == null) {
            this.wireModelName = "";
        }
        int count = buf.readInt();
        if (count < 0 || count > MAX_PAIRS) {
            this.pairCount = 0;
            this.coords = new int[0];
            return;
        }
        this.pairCount = count;
        this.coords = new int[count * 6];
        for (int i = 0; i < this.coords.length; i++) {
            this.coords[i] = buf.readInt();
        }
    }

    @Override
    public void toBytes(ByteBuf buf) {
        buf.writeByte(this.mode);
        String name = this.wireModelName != null ? this.wireModelName : "";
        if (name.length() > MAX_MODEL_NAME_LENGTH) {
            name = name.substring(0, MAX_MODEL_NAME_LENGTH);
        }
        ByteBufUtils.writeUTF8String(buf, name);
        int count = Math.max(0, Math.min(MAX_PAIRS, this.pairCount));
        buf.writeInt(count);
        for (int i = 0; i < count * 6; i++) {
            buf.writeInt(i < this.coords.length ? this.coords[i] : 0);
        }
    }
}
