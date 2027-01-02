package net.suzumiya.crosstie.client.hud;

/**
 * レール情報オーバーレイ HUD の表示モード。
 * 切替順序は Config GUI の左クリック順送り / 右クリック巻き戻しに対応する。
 *
 * <p>注意: {@link net.suzumiya.crosstie.CrossTieConfig} から共通（専用サーバー含む）で参照されるため、
 * 本クラスには {@code @SideOnly(Side.CLIENT)} やクライアント専用クラス参照を付与してはならない。</p>
 */
public enum RailInfoHudMode {
    CROWBAR("CROWBAR", "crosstie.config.railInfoHudMode.crowbar"),
    RAIL_OR_MARKER("RAIL_OR_MARKER", "crosstie.config.railInfoHudMode.rail_or_marker"),
    ALWAYS("ALWAYS", "crosstie.config.railInfoHudMode.always"),
    TOGGLE("TOGGLE", "crosstie.config.railInfoHudMode.toggle"),
    PUSH("PUSH", "crosstie.config.railInfoHudMode.push"),
    OFF("OFF", "crosstie.config.railInfoHudMode.off");

    private static final RailInfoHudMode[] VALUES = values();
    private static final String[] VALID_NAMES;

    static {
        VALID_NAMES = new String[VALUES.length];
        for (int i = 0; i < VALUES.length; i++) {
            VALID_NAMES[i] = VALUES[i].configName;
        }
    }

    public final String configName;
    public final String langKey;

    RailInfoHudMode(String configName, String langKey) {
        this.configName = configName;
        this.langKey = langKey;
    }

    public RailInfoHudMode next() {
        return VALUES[(this.ordinal() + 1) % VALUES.length];
    }

    public RailInfoHudMode prev() {
        return VALUES[(this.ordinal() + VALUES.length - 1) % VALUES.length];
    }

    public static String[] getValidNames() {
        return VALID_NAMES.clone();
    }

    public static RailInfoHudMode fromConfigName(String name) {
        if (name != null) {
            for (RailInfoHudMode mode : VALUES) {
                if (mode.configName.equalsIgnoreCase(name.trim())) {
                    return mode;
                }
            }
        }
        return CROWBAR;
    }
}
