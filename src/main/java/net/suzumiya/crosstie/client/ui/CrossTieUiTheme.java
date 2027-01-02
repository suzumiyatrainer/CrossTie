package net.suzumiya.crosstie.client.ui;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;

import java.awt.Color;
import java.awt.Font;
import java.awt.GraphicsEnvironment;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

/**
 * CrossTie 全 UI 共通カラーテーマ＆フォント定義。
 *
 * <p>
 * プライマリアクセント: {@code #28BAA5}（青緑 / ティール）<br>
 * セカンダリアクセント: {@code #BFE4EB}（薄水色 / アイスブルー）<br>
 * ベース: 落ち着いたダークテーマ（{@code #181C20} / {@code #20262B}）
 * </p>
 */
@SideOnly(Side.CLIENT)
public final class CrossTieUiTheme {

    // ---- Minecraft GUI 用 ARGB / RGB int 定数 ---- //
    public static final int RGB_ACCENT_PRIMARY = 0x28BAA5;
    public static final int RGB_ACCENT_SECONDARY = 0xBFE4EB;
    public static final int RGB_BG_DARK = 0x181C20;
    public static final int RGB_BG_PANEL = 0x20262B;
    public static final int RGB_BORDER = 0x2E3A40;
    public static final int RGB_TEXT_PRIMARY = 0xE6F2F4;
    public static final int RGB_TEXT_MUTED = 0x8EA4AC;
    public static final int RGB_DANGER = 0xE05A5A;

    public static final int ARGB_ACCENT_PRIMARY = 0xFF28BAA5;
    public static final int ARGB_ACCENT_PRIMARY_TRANSLUCENT = 0x8828BAA5;
    public static final int ARGB_ACCENT_SECONDARY = 0xFFBFE4EB;
    public static final int ARGB_ACCENT_SECONDARY_TRANSLUCENT = 0x55BFE4EB;
    public static final int ARGB_BG_DARK = 0xFF181C20;
    public static final int ARGB_BG_DARK_TRANSLUCENT = 0xE0181C20;
    public static final int ARGB_BG_PANEL = 0xFF20262B;
    public static final int ARGB_BG_PANEL_TRANSLUCENT = 0xE620262B;
    public static final int ARGB_BAR_TRANSLUCENT = 0xD820262B;
    public static final int ARGB_BORDER = 0xFF2E3A40;
    public static final int ARGB_DANGER = 0xFFE05A5A;

    // ---- Swing / AWT 用 Color 定数 ---- //
    public static final Color ACCENT_PRIMARY = new Color(0x28, 0xBA, 0xA5);
    public static final Color ACCENT_PRIMARY_DARK = new Color(0x1E, 0x8F, 0x7F);
    public static final Color ACCENT_SECONDARY = new Color(0xBF, 0xE4, 0xEB);
    public static final Color BG_DARK = new Color(0x18, 0x1C, 0x20);
    public static final Color BG_PANEL = new Color(0x20, 0x26, 0x2B);
    public static final Color BG_ELEVATED = new Color(0x28, 0x30, 0x36);
    public static final Color BG_INPUT = new Color(0x14, 0x18, 0x1B);
    public static final Color BG_ROW_ALT = new Color(0x1C, 0x22, 0x27);
    public static final Color BG_ROW_CHANGED = new Color(0x1E, 0x42, 0x3E);
    public static final Color BORDER = new Color(0x2E, 0x3A, 0x40);
    public static final Color TEXT_PRIMARY = new Color(0xE6, 0xF2, 0xF4);
    public static final Color TEXT_MUTED = new Color(0x8E, 0xA4, 0xAC);
    public static final Color TEXT_ON_ACCENT = new Color(0x0E, 0x18, 0x17);
    public static final Color DANGER = new Color(0xE0, 0x5A, 0x5A);
    public static final Color PIN_GOLD = new Color(0xF2, 0xC9, 0x4C);

    private static volatile String resolvedFontFamily = null;

    private CrossTieUiTheme() {
    }

    /**
     * 日本語を含む文字が綺麗に表示される UI フォントを返す。
     */
    public static Font createUiFont(int style, int size) {
        String family = resolveFontFamily();
        return new Font(family, style, size);
    }

    private static String resolveFontFamily() {
        if (resolvedFontFamily != null) {
            return resolvedFontFamily;
        }
        String chosen = Font.SANS_SERIF;
        try {
            if (!GraphicsEnvironment.isHeadless()) {
                String[] available = GraphicsEnvironment.getLocalGraphicsEnvironment().getAvailableFontFamilyNames();
                Set<String> set = new HashSet<String>(Arrays.asList(available));
                String[] preferred = {
                        "Yu Gothic UI", "Meiryo UI", "Meiryo", "Segoe UI",
                        "Hiragino Sans", "Noto Sans CJK JP", "Dialog"
                };
                for (int i = 0; i < preferred.length; i++) {
                    if (set.contains(preferred[i])) {
                        chosen = preferred[i];
                        break;
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        resolvedFontFamily = chosen;
        return chosen;
    }
}
