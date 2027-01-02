package net.suzumiya.crosstie.client.gui;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import jp.ngt.rtm.modelpack.texture.FlagProperty;
import jp.ngt.rtm.modelpack.texture.RRSProperty;
import jp.ngt.rtm.modelpack.texture.SignBoardProperty;
import jp.ngt.rtm.modelpack.texture.TextureProperty;
import net.minecraft.client.resources.I18n;
import net.suzumiya.crosstie.client.ui.CrossTieUiTheme;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * {@link TextureProperty}（看板・旗・線路標識）から B-9 ツールチップ行リストを構築するビルダー。
 */
@SideOnly(Side.CLIENT)
public final class TexturePropertyTooltipBuilder {

    private static final int RGB_PIN_GOLD = 0xF2C94C;

    private TexturePropertyTooltipBuilder() {
    }

    public static List<CrossTieTooltipRenderer.Line> build(TextureProperty prop,
            boolean isFavorite, boolean favoritesEnabled) {
        List<CrossTieTooltipRenderer.Line> lines = new ArrayList<>();
        if (prop == null) {
            return lines;
        }

        String name = (prop.displayName != null && !prop.displayName.isEmpty())
                ? prop.displayName
                : CrossTieModelSearchMatcher.extractTextureBaseName(prop.texture);
        if (isFavorite) {
            lines.add(new CrossTieTooltipRenderer.Line("★ " + name, RGB_PIN_GOLD));
        } else {
            lines.add(new CrossTieTooltipRenderer.Line(name, CrossTieUiTheme.RGB_ACCENT_SECONDARY));
        }

        // 実寸サイズ (m)
        String sizeText;
        if (prop.depth > 0.0001F) {
            sizeText = I18n.format("crosstie.gui.textureTip.size3d",
                    formatMeters(prop.width), formatMeters(prop.height), formatMeters(prop.depth));
        } else {
            sizeText = I18n.format("crosstie.gui.textureTip.size2d",
                    formatMeters(prop.width), formatMeters(prop.height));
        }
        lines.add(new CrossTieTooltipRenderer.Line(sizeText, CrossTieUiTheme.RGB_TEXT_PRIMARY));

        // タイプ固有情報
        if (prop instanceof SignBoardProperty) {
            SignBoardProperty sb = (SignBoardProperty) prop;
            if (sb.frame > 1) {
                lines.add(new CrossTieTooltipRenderer.Line(
                        I18n.format("crosstie.gui.textureTip.animFrames", sb.frame, sb.animationCycle),
                        CrossTieUiTheme.RGB_TEXT_PRIMARY));
            } else {
                lines.add(new CrossTieTooltipRenderer.Line(
                        I18n.format("crosstie.gui.textureTip.staticFrame"),
                        CrossTieUiTheme.RGB_TEXT_MUTED));
            }

            String backText;
            if (sb.backTexture == 1) {
                backText = I18n.format("crosstie.gui.textureTip.back.different");
            } else if (sb.backTexture == 2) {
                backText = I18n.format("crosstie.gui.textureTip.back.none");
            } else {
                backText = I18n.format("crosstie.gui.textureTip.back.same");
            }

            String lightText = formatLightValue(sb.lightValue);
            String attrLine = lightText.isEmpty()
                    ? I18n.format("crosstie.gui.textureTip.backLabel", backText)
                    : I18n.format("crosstie.gui.textureTip.backLabel", backText) + " / " + lightText;
            lines.add(new CrossTieTooltipRenderer.Line(attrLine, CrossTieUiTheme.RGB_TEXT_PRIMARY));
        } else if (prop instanceof FlagProperty) {
            FlagProperty flag = (FlagProperty) prop;
            lines.add(new CrossTieTooltipRenderer.Line(
                    I18n.format("crosstie.gui.textureTip.flagRes", flag.resolutionU, flag.resolutionV),
                    CrossTieUiTheme.RGB_TEXT_PRIMARY));
        } else if (prop instanceof RRSProperty) {
            lines.add(new CrossTieTooltipRenderer.Line(
                    I18n.format("crosstie.gui.textureTip.rrsType"),
                    CrossTieUiTheme.RGB_TEXT_MUTED));
        }

        // 元テクスチャパス
        if (prop.texture != null && !prop.texture.isEmpty()) {
            lines.add(new CrossTieTooltipRenderer.Line(
                    I18n.format("crosstie.gui.textureTip.path", prop.texture),
                    CrossTieUiTheme.RGB_TEXT_MUTED));
        }

        // B-8 操作ヒント
        if (favoritesEnabled) {
            String hintKey = isFavorite
                    ? "crosstie.gui.textureTip.hintUnfav"
                    : "crosstie.gui.textureTip.hintFav";
            lines.add(new CrossTieTooltipRenderer.Line(
                    I18n.format(hintKey),
                    CrossTieUiTheme.RGB_ACCENT_PRIMARY));
        }

        return lines;
    }

    private static String formatLightValue(int lightValue) {
        if (lightValue > 0) {
            return I18n.format("crosstie.gui.textureTip.light.always", lightValue);
        }
        if (lightValue == -16) {
            return I18n.format("crosstie.gui.textureTip.light.blink");
        }
        if (lightValue < 0) {
            return I18n.format("crosstie.gui.textureTip.light.rs", -lightValue);
        }
        return "";
    }

    private static String formatMeters(float value) {
        if (Float.isNaN(value) || Float.isInfinite(value)) {
            return "0";
        }
        String formatted = String.format(Locale.ROOT, "%.3f", value);
        int end = formatted.length();
        while (end > 0 && formatted.charAt(end - 1) == '0') {
            end--;
        }
        if (end > 0 && formatted.charAt(end - 1) == '.') {
            end--;
        }
        return end > 0 ? formatted.substring(0, end) : "0";
    }
}
