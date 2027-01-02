package net.suzumiya.crosstie.client.datamap;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;

/**
 * {@code DataMap} の 1 エントリを表す不変スナップショット（MC Client Thread → Swing EDT 受け渡し用）。
 */
@SideOnly(Side.CLIENT)
public final class DataMapRowSnapshot {

    public final String key;
    public final String typeKey;
    public final String valueString;
    public final String[] suggestions;

    public DataMapRowSnapshot(String key, String typeKey, String valueString, String[] suggestions) {
        this.key = key != null ? key : "";
        this.typeKey = typeKey != null ? typeKey : "String";
        this.valueString = valueString != null ? valueString : "";
        this.suggestions = suggestions != null ? suggestions : new String[0];
    }
}
