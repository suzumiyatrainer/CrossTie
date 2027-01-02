package net.suzumiya.crosstie.client;

import cpw.mods.fml.client.registry.ClientRegistry;
import net.minecraft.client.Minecraft;
import net.minecraft.client.settings.KeyBinding;
import net.suzumiya.crosstie.CrossTie;
import org.lwjgl.input.Keyboard;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;

public class CrossTieKeyBindings {

    private static final String OLD_WIRE_KEY_PREFIX = "key_key.crosstie.remove_wire:";
    private static final String NEW_WIRE_KEY_PREFIX = "key_key.crosstie.wire_utils:";

    public static KeyBinding wireUtilsKey;
    public static KeyBinding railInfoHudKey;
    public static KeyBinding wiringOverlayKey;
    public static KeyBinding hotReloadModelKey;

    public static void init() {
        wireUtilsKey = new KeyBinding("key.crosstie.wire_utils", Keyboard.KEY_R, "key.categories.crosstie");
        ClientRegistry.registerKeyBinding(wireUtilsKey);

        railInfoHudKey = new KeyBinding("key.crosstie.rail_info_hud", Keyboard.KEY_NONE, "key.categories.crosstie");
        ClientRegistry.registerKeyBinding(railInfoHudKey);

        wiringOverlayKey = new KeyBinding("key.crosstie.wiring_overlay", Keyboard.KEY_NONE, "key.categories.crosstie");
        ClientRegistry.registerKeyBinding(wiringOverlayKey);

        hotReloadModelKey = new KeyBinding("key.crosstie.hot_reload_model", Keyboard.KEY_NONE, "key.categories.crosstie");
        ClientRegistry.registerKeyBinding(hotReloadModelKey);

        migrateLegacyWireKey();
    }

    /**
     * 既存の {@code key.crosstie.remove_wire} が {@code options.txt} に保存されている場合、
     * {@code key.crosstie.wire_utils} が未定義であればキー設定を引き継いで保存する。
     */
    private static void migrateLegacyWireKey() {
        Minecraft mc = Minecraft.getMinecraft();
        if (mc == null || mc.mcDataDir == null || wireUtilsKey == null) {
            return;
        }
        File optionsFile = new File(mc.mcDataDir, "options.txt");
        if (!optionsFile.isFile()) {
            return;
        }

        boolean hasNewKey = false;
        Integer legacyKeyCode = null;

        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(new FileInputStream(optionsFile), StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                if (line.startsWith(NEW_WIRE_KEY_PREFIX)) {
                    hasNewKey = true;
                    break;
                }
                if (line.startsWith(OLD_WIRE_KEY_PREFIX)) {
                    String raw = line.substring(OLD_WIRE_KEY_PREFIX.length()).trim();
                    try {
                        legacyKeyCode = Integer.parseInt(raw);
                    } catch (NumberFormatException ignored) {
                    }
                }
            }
        } catch (Exception e) {
            CrossTie.LOGGER.warn("Failed to read options.txt for wire key migration", e);
            return;
        }

        if (!hasNewKey && legacyKeyCode != null) {
            wireUtilsKey.setKeyCode(legacyKeyCode);
            KeyBinding.resetKeyBindingArrayAndHash();
            try {
                if (mc.gameSettings != null) {
                    mc.gameSettings.saveOptions();
                }
                CrossTie.LOGGER.info("Migrated key.crosstie.remove_wire ({}) -> key.crosstie.wire_utils",
                        legacyKeyCode);
            } catch (Exception e) {
                CrossTie.LOGGER.warn("Failed to save migrated wire key binding", e);
            }
        }
    }
}
