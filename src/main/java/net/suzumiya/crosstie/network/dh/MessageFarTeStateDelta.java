package net.suzumiya.crosstie.network.dh;

import cpw.mods.fml.common.network.ByteBufUtils;
import cpw.mods.fml.common.network.simpleimpl.IMessage;
import cpw.mods.fml.common.network.simpleimpl.IMessageHandler;
import cpw.mods.fml.common.network.simpleimpl.MessageContext;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import io.netty.buffer.ByteBuf;
import net.suzumiya.crosstie.client.dh.DhRtmProxyRenderer;
import net.suzumiya.crosstie.client.dh.DhWorldReadSetHook;
import net.suzumiya.crosstie.client.dh.DhWorldReadSetHook.BlockSnapshot;

import java.util.ArrayList;
import java.util.List;

/**
 * サーバーからクライアントへ、DH 遠景プロキシの 1 秒差分更新を送信する極小パケット。
 *
 * <ul>
 * <li>鉄道信号機 ({@code TileEntitySignal}) の現示レベル変化 (13 bytes / 基)</li>
 * <li>Read-Set 登録済み動的 JS TE の周辺ブロック／コマブロ／碍子スナップショット変化</li>
 * <li>破壊・撤去された TE の即時 GC 削除通知</li>
 * </ul>
 */
public class MessageFarTeStateDelta implements IMessage {

    public static final class SignalDelta {
        public final int x;
        public final int y;
        public final int z;
        public final byte signalLevel;

        public SignalDelta(int x, int y, int z, byte signalLevel) {
            this.x = x;
            this.y = y;
            this.z = z;
            this.signalLevel = signalLevel;
        }
    }

    public static final class SnapshotDelta {
        public final int teX;
        public final int teY;
        public final int teZ;
        public final List<BlockSnapshot> snapshots;

        public SnapshotDelta(int teX, int teY, int teZ, List<BlockSnapshot> snapshots) {
            this.teX = teX;
            this.teY = teY;
            this.teZ = teZ;
            this.snapshots = snapshots;
        }
    }

    public int dimId;
    public List<SignalDelta> signalDeltas = new ArrayList<SignalDelta>();
    public List<SnapshotDelta> snapshotDeltas = new ArrayList<SnapshotDelta>();
    public List<Long> removedPositions = new ArrayList<Long>();

    public MessageFarTeStateDelta() {
    }

    public MessageFarTeStateDelta(int dimId) {
        this.dimId = dimId;
    }

    public boolean isEmpty() {
        return signalDeltas.isEmpty() && snapshotDeltas.isEmpty() && removedPositions.isEmpty();
    }

    @Override
    public void fromBytes(ByteBuf buf) {
        this.dimId = buf.readInt();

        int sigCount = buf.readUnsignedShort();
        this.signalDeltas = new ArrayList<SignalDelta>(sigCount);
        for (int i = 0; i < sigCount; i++) {
            int x = buf.readInt();
            int y = buf.readUnsignedByte();
            int z = buf.readInt();
            byte sig = buf.readByte();
            this.signalDeltas.add(new SignalDelta(x, y, z, sig));
        }

        int snapTeCount = buf.readUnsignedShort();
        this.snapshotDeltas = new ArrayList<SnapshotDelta>(snapTeCount);
        for (int i = 0; i < snapTeCount; i++) {
            int tx = buf.readInt();
            int ty = buf.readUnsignedByte();
            int tz = buf.readInt();
            int bc = buf.readUnsignedByte();
            List<BlockSnapshot> snaps = new ArrayList<BlockSnapshot>(bc);
            for (int j = 0; j < bc; j++) {
                int bx = buf.readInt();
                int by = buf.readUnsignedByte();
                int bz = buf.readInt();
                String bName = ByteBufUtils.readUTF8String(buf);
                int meta = buf.readUnsignedByte();
                byte teKind = buf.readByte();
                String cmd = (teKind == DhWorldReadSetHook.TE_KIND_COMMAND_BLOCK) ? ByteBufUtils.readUTF8String(buf)
                        : "";
                boolean act = (teKind == DhWorldReadSetHook.TE_KIND_INSULATOR) && buf.readBoolean();
                int wSig = (teKind == DhWorldReadSetHook.TE_KIND_INSULATOR) ? buf.readInt() : 0;
                snaps.add(new BlockSnapshot(bx, by, bz, bName, meta, teKind, cmd, act, wSig));
            }
            this.snapshotDeltas.add(new SnapshotDelta(tx, ty, tz, snaps));
        }

        int remCount = buf.readUnsignedShort();
        this.removedPositions = new ArrayList<Long>(remCount);
        for (int i = 0; i < remCount; i++) {
            this.removedPositions.add(Long.valueOf(buf.readLong()));
        }
    }

    @SuppressWarnings("null")
    @Override
    public void toBytes(ByteBuf buf) {
        buf.writeInt(this.dimId);

        int sigCount = Math.min(this.signalDeltas.size(), 65535);
        buf.writeShort(sigCount);
        for (int i = 0; i < sigCount; i++) {
            SignalDelta sd = this.signalDeltas.get(i);
            buf.writeInt(sd.x);
            buf.writeByte(sd.y & 0xFF);
            buf.writeInt(sd.z);
            buf.writeByte(sd.signalLevel);
        }

        int snapTeCount = Math.min(this.snapshotDeltas.size(), 65535);
        buf.writeShort(snapTeCount);
        for (int i = 0; i < snapTeCount; i++) {
            SnapshotDelta d = this.snapshotDeltas.get(i);
            buf.writeInt(d.teX);
            buf.writeByte(d.teY & 0xFF);
            buf.writeInt(d.teZ);
            List<BlockSnapshot> snaps = d.snapshots;
            int bc = (snaps != null) ? Math.min(snaps.size(), DhWorldReadSetHook.MAX_READ_SET_COORDS) : 0;
            buf.writeByte(bc);
            for (int j = 0; j < bc; j++) {
                BlockSnapshot bs = snaps.get(j);
                buf.writeInt(bs.x);
                buf.writeByte(bs.y & 0xFF);
                buf.writeInt(bs.z);
                ByteBufUtils.writeUTF8String(buf, bs.blockName);
                buf.writeByte(bs.meta & 0xFF);
                buf.writeByte(bs.teKind);
                if (bs.teKind == DhWorldReadSetHook.TE_KIND_COMMAND_BLOCK) {
                    ByteBufUtils.writeUTF8String(buf, bs.commandText);
                } else if (bs.teKind == DhWorldReadSetHook.TE_KIND_INSULATOR) {
                    buf.writeBoolean(bs.activated);
                    buf.writeInt(bs.wiringSignal);
                }
            }
        }

        int remCount = Math.min(this.removedPositions.size(), 65535);
        buf.writeShort(remCount);
        for (int i = 0; i < remCount; i++) {
            buf.writeLong(this.removedPositions.get(i).longValue());
        }
    }

    public static class Handler implements IMessageHandler<MessageFarTeStateDelta, IMessage> {
        @Override
        @SideOnly(Side.CLIENT)
        public IMessage onMessage(MessageFarTeStateDelta message, MessageContext ctx) {
            if (message != null) {
                DhRtmProxyRenderer.INSTANCE.applyStateDelta(message);
            }
            return null;
        }
    }
}
