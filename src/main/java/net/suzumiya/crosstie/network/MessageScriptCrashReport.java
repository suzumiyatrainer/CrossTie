package net.suzumiya.crosstie.network;

import cpw.mods.fml.common.network.ByteBufUtils;
import cpw.mods.fml.common.network.simpleimpl.IMessage;
import cpw.mods.fml.common.network.simpleimpl.IMessageHandler;
import cpw.mods.fml.common.network.simpleimpl.MessageContext;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import io.netty.buffer.ByteBuf;
import net.suzumiya.crosstie.script.ScriptCrashDiagnosisCatalog;
import net.suzumiya.crosstie.script.ScriptCrashReportWriter;

/**
 * サーバー側（ATSAssistMod IFTTT / RTM サーバースクリプト等）で発生した JS エラーの構造化情報を
 * 対象クライアントへ共有するパケット。クライアントは自身の MC 設定言語でローカル保存・通知する。
 */
public class MessageScriptCrashReport implements IMessage {

    private static final int MAX_FIELD_LEN = 512;
    private static final int MAX_SNIPPET_LEN = 4096;
    private static final int MAX_STACK_LEN = 4096;

    public ScriptCrashDiagnosisCatalog.ReportPayload payload = new ScriptCrashDiagnosisCatalog.ReportPayload();
    public String serverFileName = "";

    public MessageScriptCrashReport() {
    }

    public MessageScriptCrashReport(ScriptCrashDiagnosisCatalog.ReportPayload payload, String serverFileName) {
        this.payload = payload != null ? payload : new ScriptCrashDiagnosisCatalog.ReportPayload();
        this.serverFileName = serverFileName != null ? serverFileName : "";
    }

    private static void writeTrimmed(ByteBuf buf, String s, int maxLen) {
        if (s == null) {
            s = "";
        }
        if (s.length() > maxLen) {
            s = s.substring(0, maxLen);
        }
        ByteBufUtils.writeUTF8String(buf, s);
    }

    @Override
    public void toBytes(ByteBuf buf) {
        ScriptCrashDiagnosisCatalog.ReportPayload p = this.payload;
        writeTrimmed(buf, p.timestamp, 64);
        writeTrimmed(buf, p.sourceMod, 64);
        writeTrimmed(buf, p.scriptPath, MAX_FIELD_LEN);
        writeTrimmed(buf, p.locationSummary, MAX_FIELD_LEN);
        writeTrimmed(buf, p.functionName, 128);
        buf.writeInt(p.evalLine);
        buf.writeInt(p.originalEstLine);
        buf.writeInt(p.column);
        writeTrimmed(buf, p.diagnosisId, 64);
        writeTrimmed(buf, p.detailToken, 256);
        buf.writeBoolean(p.isAtsAssist);
        writeTrimmed(buf, p.codeSnippet, MAX_SNIPPET_LEN);
        writeTrimmed(buf, p.exceptionSummary, MAX_FIELD_LEN);
        writeTrimmed(buf, p.rootCauseSummary, MAX_FIELD_LEN);
        writeTrimmed(buf, p.stackTrace, MAX_STACK_LEN);
        writeTrimmed(buf, p.suggestedFileName, 160);
        writeTrimmed(buf, this.serverFileName, 160);
    }

    @Override
    public void fromBytes(ByteBuf buf) {
        ScriptCrashDiagnosisCatalog.ReportPayload p = new ScriptCrashDiagnosisCatalog.ReportPayload();
        p.timestamp = ByteBufUtils.readUTF8String(buf);
        p.sourceMod = ByteBufUtils.readUTF8String(buf);
        p.scriptPath = ByteBufUtils.readUTF8String(buf);
        p.locationSummary = ByteBufUtils.readUTF8String(buf);
        p.functionName = ByteBufUtils.readUTF8String(buf);
        p.evalLine = buf.readInt();
        p.originalEstLine = buf.readInt();
        p.column = buf.readInt();
        p.diagnosisId = ByteBufUtils.readUTF8String(buf);
        p.detailToken = ByteBufUtils.readUTF8String(buf);
        p.isAtsAssist = buf.readBoolean();
        p.codeSnippet = ByteBufUtils.readUTF8String(buf);
        p.exceptionSummary = ByteBufUtils.readUTF8String(buf);
        p.rootCauseSummary = ByteBufUtils.readUTF8String(buf);
        p.stackTrace = ByteBufUtils.readUTF8String(buf);
        p.suggestedFileName = ByteBufUtils.readUTF8String(buf);
        this.payload = p;
        this.serverFileName = ByteBufUtils.readUTF8String(buf);
    }

    public static class Handler implements IMessageHandler<MessageScriptCrashReport, IMessage> {
        @Override
        @SideOnly(Side.CLIENT)
        public IMessage onMessage(MessageScriptCrashReport message, MessageContext ctx) {
            if (message != null && message.payload != null) {
                ScriptCrashReportWriter.handleSharedReportOnClient(message.payload, message.serverFileName);
            }
            return null;
        }
    }
}
