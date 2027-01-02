package net.suzumiya.crosstie.script;

import java.util.UUID;

/**
 * 実行中 JavaScript の発生元メタ情報（Mod・ファイルパス・モデル名・IFTTT 座標等）。
 */
public final class ScriptOriginMeta {

    public static final String MOD_RTM = "RealTrainMod (KaizPatchX)";
    public static final String MOD_ATSASSIST = "ATSAssistMod";
    public static final String MOD_MCTE = "MCTE";
    public static final String MOD_UNKNOWN = "Unknown";

    public final String sourceMod;
    public final String scriptPath;
    public final String modelName;
    public final String worldName;
    public final int dimId;
    public final boolean hasPos;
    public final int x;
    public final int y;
    public final int z;
    public final String iftttScriptName;
    public final UUID authorUuid;
    public final String trainName;
    public final String evaluatedSource;
    public final int prependedLines;

    public ScriptOriginMeta(String sourceMod, String scriptPath, String modelName, String worldName, int dimId,
            boolean hasPos, int x, int y, int z, String iftttScriptName, UUID authorUuid, String trainName,
            String evaluatedSource, int prependedLines) {
        this.sourceMod = sourceMod != null ? sourceMod : MOD_UNKNOWN;
        this.scriptPath = scriptPath != null ? scriptPath : "<unnamed script>";
        this.modelName = modelName != null ? modelName : "";
        this.worldName = worldName != null ? worldName : "";
        this.dimId = dimId;
        this.hasPos = hasPos;
        this.x = x;
        this.y = y;
        this.z = z;
        this.iftttScriptName = iftttScriptName != null ? iftttScriptName : "";
        this.authorUuid = authorUuid;
        this.trainName = trainName != null ? trainName : "";
        this.evaluatedSource = evaluatedSource != null ? evaluatedSource : "";
        this.prependedLines = Math.max(0, prependedLines);
    }

    public static ScriptOriginMeta forRtm(String scriptPath, String modelName, String evaluatedSource,
            int prependedLines) {
        return new ScriptOriginMeta(MOD_RTM, scriptPath, modelName, "", 0, false, 0, 0, 0, "", null, "",
                evaluatedSource, prependedLines);
    }

    public static ScriptOriginMeta forAtsAssist(String worldName, int dimId, int x, int y, int z,
            String iftttScriptName, UUID authorUuid, String trainName, String jsText) {
        String path = String.format("IFTTT@%s(%d,%d,%d):%s",
                worldName != null ? worldName : "world", x, y, z,
                iftttScriptName != null && !iftttScriptName.isEmpty() ? iftttScriptName : "unnamed");
        return new ScriptOriginMeta(MOD_ATSASSIST, path, "", worldName, dimId, true, x, y, z, iftttScriptName,
                authorUuid, trainName, jsText, 0);
    }

    public ScriptOriginMeta withEvaluatedSource(String source, int addedPrependedLines) {
        return new ScriptOriginMeta(this.sourceMod, this.scriptPath, this.modelName, this.worldName, this.dimId,
                this.hasPos, this.x, this.y, this.z, this.iftttScriptName, this.authorUuid, this.trainName,
                source, this.prependedLines + Math.max(0, addedPrependedLines));
    }

    public boolean isAtsAssist() {
        return MOD_ATSASSIST.equals(this.sourceMod);
    }
}
