package net.suzumiya.crosstie.client;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;

/**
 * レール遠距離 LOD（案A: 動的出力リプレイキャッシュ）のクライアント描画スレッド用コンテキスト。
 *
 * <ul>
 *   <li>{@link #isFarLodActive()}: 現在描画中の {@code TileEntityLargeRailCore} が遠距離 LOD 帯にいるか。</li>
 *   <li>{@link #isDynamicCaptureActive()}: 案A の動的出力キャプチャ（{@code GLHelper.startCompile} 実行中）か。</li>
 *   <li>{@link #NESTED_COMPILE_ABORT}: キャプチャ中にスクリプトが入れ子で {@code GLHelper.startCompile} を
 *       呼んだ際、非再入 {@code GLHelper.LOCKER} デッドロックを回避して即中止するための軽量例外。</li>
 * </ul>
 */
@SideOnly(Side.CLIENT)
public final class CrossTieRailLodContext {

    public static final class NestedCompileAbortException extends RuntimeException {
        private static final long serialVersionUID = 1L;

        NestedCompileAbortException() {
            super("Nested GLHelper.startCompile aborted during CrossTie rail LOD capture");
        }

        @Override
        public synchronized Throwable fillInStackTrace() {
            return this;
        }
    }

    public static final NestedCompileAbortException NESTED_COMPILE_ABORT = new NestedCompileAbortException();

    private static boolean farLodActive = false;
    private static boolean dynamicCaptureActive = false;
    private static boolean dhRailProxyActive = false;
    private static int dhRailDefaultBrightness = 0x00F00000;

    private CrossTieRailLodContext() {
    }

    public static boolean isFarLodActive() {
        return farLodActive;
    }

    public static void setFarLodActive(boolean active) {
        farLodActive = active;
    }

    public static boolean isDynamicCaptureActive() {
        return dynamicCaptureActive;
    }

    public static void setDynamicCaptureActive(boolean active) {
        dynamicCaptureActive = active;
    }

    public static boolean isDhRailProxyActive() {
        return dhRailProxyActive;
    }

    public static void setDhRailProxyActive(boolean active) {
        dhRailProxyActive = active;
    }

    public static int getDhRailDefaultBrightness() {
        return dhRailDefaultBrightness;
    }

    public static void setDhRailDefaultBrightness(int brightness) {
        dhRailDefaultBrightness = brightness;
    }
}
