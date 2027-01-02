package net.suzumiya.crosstie.electric;

/**
 * 配線・ワイヤレス接続可視化オーバーレイ（B-7）の表示モード。
 *
 * <p>専用サーバーを含む共通 Config から参照されるため、クライアント専用クラスは一切参照しない。</p>
 */
public enum WiringOverlayMode {
    CROWBAR_OR_WIRE("CROWBAR_OR_WIRE", "crosstie.config.wiringOverlayMode.crowbar_or_wire"),
    CROWBAR("CROWBAR", "crosstie.config.wiringOverlayMode.crowbar"),
    TOGGLE("TOGGLE", "crosstie.config.wiringOverlayMode.toggle"),
    PUSH("PUSH", "crosstie.config.wiringOverlayMode.push"),
    OFF("OFF", "crosstie.config.wiringOverlayMode.off");

    private static final WiringOverlayMode[] VALUES = values();
    private static final String[] VALID_NAMES;

    static {
        VALID_NAMES = new String[VALUES.length];
        for (int i = 0; i < VALUES.length; i++) {
            VALID_NAMES[i] = VALUES[i].configName;
        }
    }

    public final String configName;
    public final String langKey;

    WiringOverlayMode(String configName, String langKey) {
        this.configName = configName;
        this.langKey = langKey;
    }

    public WiringOverlayMode next() {
        return VALUES[(this.ordinal() + 1) % VALUES.length];
    }

    public WiringOverlayMode prev() {
        return VALUES[(this.ordinal() + VALUES.length - 1) % VALUES.length];
    }

    public static String[] getValidNames() {
        return VALID_NAMES.clone();
    }

    public static WiringOverlayMode fromConfigName(String name) {
        if (name != null) {
            for (WiringOverlayMode mode : VALUES) {
                if (mode.configName.equalsIgnoreCase(name.trim())) {
                    return mode;
                }
            }
        }
        return CROWBAR_OR_WIRE;
    }
}
