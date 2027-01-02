package net.suzumiya.crosstie.client;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;

import java.lang.reflect.Field;

/**
 * lwjgl3ify の IME ブリッジ（{@code TextFieldHandler.textBuffer}）と
 * NGTLib {@code GuiTextFieldCustom} 系の間を橋渡しするクライアント専用ヘルパー。
 *
 * <p>lwjgl3ify 未導入環境でもクラスロードエラーを起こさないようリフレクションで安全にアクセスする。</p>
 */
@SideOnly(Side.CLIENT)
public final class Lwjgl3ifyImeBridgeHelper {

    private static boolean resolved = false;
    private static StringBuilder lwjgl3ifyTextBuffer = null;

    private Lwjgl3ifyImeBridgeHelper() {
    }

    private static StringBuilder getTextBuffer() {
        if (!resolved) {
            resolved = true;
            try {
                Class<?> handlerClass = Class.forName("me.eigenraven.lwjgl3ify.client.TextFieldHandler");
                Field f = handlerClass.getField("textBuffer");
                Object val = f.get(null);
                if (val instanceof StringBuilder) {
                    lwjgl3ifyTextBuffer = (StringBuilder) val;
                }
            } catch (Throwable ignored) {
                lwjgl3ifyTextBuffer = null;
            }
        }
        return lwjgl3ifyTextBuffer;
    }

    /**
     * lwjgl3ify の {@code TextFieldHandler.textBuffer} に溜まった IME 確定文字列を取り出してクリアする。
     *
     * @return 取り出した文字列（空または未導入時は {@code null}）
     */
    public static String consumePendingText() {
        StringBuilder buf = getTextBuffer();
        if (buf == null || buf.length() == 0) {
            return null;
        }
        String text = buf.toString();
        buf.setLength(0);
        return text;
    }
}
