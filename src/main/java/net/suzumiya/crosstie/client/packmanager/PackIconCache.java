package net.suzumiya.crosstie.client.packmanager;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.util.ResourceLocation;
import net.suzumiya.crosstie.packmanager.PackManifestEntry;
import org.lwjgl.opengl.GL11;

import javax.imageio.ImageIO;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.util.HashMap;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * D-9: パックルート {@code icon.png} のオンデマンド読込・縮小・GL 解放キャッシュ、
 * およびアイコン未設定時の「6 色隣接回避 ZIP シルエット」プロシージャル描画ヘルパー。
 */
@SideOnly(Side.CLIENT)
public final class PackIconCache {

    private static final int MAX_SOURCE_DIMENSION = 1024;
    private static final int TARGET_TEXTURE_SIZE = 256;

    // ダークテーマに馴染む微妙に異なる 6 パターンの背景色
    private static final int[] SILHOUETTE_BG_PALETTE = new int[] {
            0xFF202B33, // ダークスレートブルー
            0xFF1E2F2E, // ダークティール
            0xFF262436, // ダークインディゴ
            0xFF252E24, // ダークオリーブ
            0xFF2E2330, // ダークプラム
            0xFF282A2E  // ダークチャコール
    };

    private static final class CachedIcon {
        final DynamicTexture texture;
        final ResourceLocation location;
        final float aspectRatio; // width / height
        final boolean failed;

        CachedIcon(DynamicTexture texture, ResourceLocation location, float aspectRatio, boolean failed) {
            this.texture = texture;
            this.location = location;
            this.aspectRatio = aspectRatio;
            this.failed = failed;
        }
    }

    private final Map<String, CachedIcon> cache = new HashMap<String, CachedIcon>();
    private int seq = 0;

    /**
     * グリッド（列数 {@code cols}）またはリスト（{@code cols == 1}）で、
     * 上・左（リスト時は直前）と背景色が隣接しないパレット番号を割り当てる。
     */
    public static int[] assignNonAdjacentPaletteIndices(int count, int cols) {
        int[] assigned = new int[count];
        int safeCols = Math.max(1, cols);
        int paletteLen = SILHOUETTE_BG_PALETTE.length;
        for (int i = 0; i < count; i++) {
            int leftColor = (i % safeCols > 0) ? assigned[i - 1] : -1;
            int upColor = (i >= safeCols) ? assigned[i - safeCols] : -1;
            int start = (i * 5 + (i / safeCols) * 2) % paletteLen;
            int chosen = start;
            for (int step = 0; step < paletteLen; step++) {
                int candidate = (start + step) % paletteLen;
                if (candidate != leftColor && candidate != upColor) {
                    chosen = candidate;
                    break;
                }
            }
            assigned[i] = chosen;
        }
        return assigned;
    }

    /**
     * パックのアイコンを {@code (x, y, size, size)} の正方形領域に描画する。
     * {@code icon.png} が無い・読込失敗時は ZIP シルエットを {@code paletteIndex} の背景色で描画する。
     */
    public void drawPackIcon(PackManifestEntry entry, int x, int y, int size, int paletteIndex) {
        if (entry != null && entry.hasIcon && entry.sourceFile != null) {
            CachedIcon icon = getOrLoad(entry);
            if (icon != null && !icon.failed && icon.location != null) {
                drawFittedTexture(icon.location, icon.aspectRatio, x, y, size);
                return;
            }
        }
        drawZipSilhouette(x, y, size, paletteIndex);
    }

    private CachedIcon getOrLoad(PackManifestEntry entry) {
        String key = entry.sourceFile.getAbsolutePath() + "|" + entry.iconEntryPath;
        CachedIcon existing = this.cache.get(key);
        if (existing != null) {
            return existing;
        }
        CachedIcon loaded = loadIcon(entry);
        this.cache.put(key, loaded);
        return loaded;
    }

    private CachedIcon loadIcon(PackManifestEntry entry) {
        try {
            BufferedImage img = readImageSafely(entry.sourceFile, entry.isDirectory, entry.iconEntryPath);
            if (img == null) {
                return new CachedIcon(null, null, 1.0F, true);
            }
            int w = img.getWidth();
            int h = img.getHeight();
            if (w <= 0 || h <= 0 || w > MAX_SOURCE_DIMENSION || h > MAX_SOURCE_DIMENSION) {
                return new CachedIcon(null, null, 1.0F, true);
            }
            float aspect = (float) w / (float) h;
            BufferedImage scaled = img;
            if (w > TARGET_TEXTURE_SIZE || h > TARGET_TEXTURE_SIZE) {
                int tw = w >= h ? TARGET_TEXTURE_SIZE : Math.max(1, Math.round(TARGET_TEXTURE_SIZE * aspect));
                int th = h >= w ? TARGET_TEXTURE_SIZE : Math.max(1, Math.round(TARGET_TEXTURE_SIZE / aspect));
                scaled = new BufferedImage(tw, th, BufferedImage.TYPE_INT_ARGB);
                Graphics2D g = scaled.createGraphics();
                g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
                g.drawImage(img, 0, 0, tw, th, null);
                g.dispose();
            }
            DynamicTexture dyn = new DynamicTexture(scaled);
            ResourceLocation loc = Minecraft.getMinecraft().getTextureManager()
                    .getDynamicTextureLocation("crosstie_packicon_" + (++this.seq), dyn);
            return new CachedIcon(dyn, loc, aspect, false);
        } catch (Throwable ignored) {
            return new CachedIcon(null, null, 1.0F, true);
        }
    }

    private static BufferedImage readImageSafely(File source, boolean isDir, String entryPath) throws Exception {
        if (isDir) {
            File f = new File(source, entryPath);
            if (!f.isFile()) {
                return null;
            }
            InputStream is = new FileInputStream(f);
            try {
                return ImageIO.read(is);
            } finally {
                is.close();
            }
        }
        ZipFile zip = new ZipFile(source);
        try {
            ZipEntry ze = zip.getEntry(entryPath);
            if (ze == null) {
                return null;
            }
            InputStream is = zip.getInputStream(ze);
            try {
                return ImageIO.read(is);
            } finally {
                is.close();
            }
        } finally {
            zip.close();
        }
    }

    private static void drawFittedTexture(ResourceLocation loc, float aspect, int x, int y, int size) {
        Gui.drawRect(x, y, x + size, y + size, 0xFF161A1E);
        int drawW = size;
        int drawH = size;
        int ox = x;
        int oy = y;
        if (aspect > 1.01F) {
            drawH = Math.max(1, Math.round(size / aspect));
            oy = y + (size - drawH) / 2;
        } else if (aspect < 0.99F) {
            drawW = Math.max(1, Math.round(size * aspect));
            ox = x + (size - drawW) / 2;
        }

        GL11.glColor4f(1.0F, 1.0F, 1.0F, 1.0F);
        GL11.glEnable(GL11.GL_BLEND);
        GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
        Minecraft.getMinecraft().getTextureManager().bindTexture(loc);

        Tessellator t = Tessellator.instance;
        t.startDrawingQuads();
        t.addVertexWithUV(ox, oy + drawH, 0.0D, 0.0D, 1.0D);
        t.addVertexWithUV(ox + drawW, oy + drawH, 0.0D, 1.0D, 1.0D);
        t.addVertexWithUV(ox + drawW, oy, 0.0D, 1.0D, 0.0D);
        t.addVertexWithUV(ox, oy, 0.0D, 0.0D, 0.0D);
        t.draw();
    }

    /**
     * ZIP アーカイブらしいシルエット（本体・右上折り返し・中央ジッパー模様）を描画する。
     */
    public static void drawZipSilhouette(int x, int y, int size, int paletteIndex) {
        int bg = SILHOUETTE_BG_PALETTE[Math.abs(paletteIndex) % SILHOUETTE_BG_PALETTE.length];
        Gui.drawRect(x, y, x + size, y + size, bg);

        int padX = Math.max(3, size * 22 / 100);
        int padY = Math.max(3, size * 16 / 100);
        int bx0 = x + padX;
        int by0 = y + padY;
        int bx1 = x + size - padX;
        int by1 = y + size - padY;
        int bw = Math.max(4, bx1 - bx0);
        int bh = Math.max(4, by1 - by0);
        int fold = Math.max(3, bw / 4);

        int bodyColor = 0x55DCE8EE;
        int foldColor = 0x88BFE4EB;
        int zipColor = 0xAA28BAA5;

        // 本体シルエット（右上角を折り返し分カット）
        Gui.drawRect(bx0, by0 + fold, bx1, by1, bodyColor);
        Gui.drawRect(bx0, by0, bx1 - fold, by0 + fold, bodyColor);
        // 右上折り返しタブ
        Gui.drawRect(bx1 - fold, by0 + 1, bx1 - 1, by0 + fold, foldColor);

        // 中央のジッパー（ファスナー）交互模様
        int cx = bx0 + bw / 2;
        int toothW = Math.max(2, bw / 8);
        int toothH = Math.max(2, bh / 12);
        int zTop = by0 + Math.max(2, bh / 8);
        int zBot = by1 - Math.max(3, bh / 5);
        int step = Math.max(2, toothH + 1);
        int idx = 0;
        for (int zy = zTop; zy + toothH <= zBot; zy += step) {
            int tx = (idx % 2 == 0) ? (cx - toothW) : cx;
            Gui.drawRect(tx, zy, tx + toothW, zy + toothH, zipColor);
            idx++;
        }
        // ジッパー引き手
        int pullW = Math.max(3, toothW * 2);
        int pullH = Math.max(3, bh / 7);
        int py0 = Math.min(by1 - pullH - 1, zBot);
        Gui.drawRect(cx - pullW / 2, py0, cx - pullW / 2 + pullW, py0 + pullH, 0xCC28BAA5);
    }

    /**
     * GUI クローズ時に全 GL テクスチャを解放して VRAM リークを防ぐ。
     */
    public void disposeAll() {
        for (CachedIcon icon : this.cache.values()) {
            if (icon != null && icon.texture != null) {
                try {
                    icon.texture.deleteGlTexture();
                } catch (Throwable ignored) {
                }
            }
        }
        this.cache.clear();
    }
}
