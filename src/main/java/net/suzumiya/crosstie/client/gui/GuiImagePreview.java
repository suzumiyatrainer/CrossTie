package net.suzumiya.crosstie.client.gui;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import java.awt.Color;
import java.awt.Desktop;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URL;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.metadata.IIOMetadata;
import javax.imageio.stream.ImageInputStream;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.renderer.OpenGlHelper;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.client.resources.I18n;
import net.minecraft.util.ResourceLocation;
import net.suzumiya.crosstie.CrossTie;
import net.suzumiya.crosstie.client.ui.CrossTieUiTheme;
import org.lwjgl.input.Mouse;
import org.lwjgl.opengl.GL11;
import org.w3c.dom.NamedNodeMap;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

/**
 * Discord などから送信された画像 (PNG / JPG / GIF 等) を、 Minecraft
 * 画面の中央に合わせて高画質にプレビュー表示する GUI スクリーン。
 */
@SideOnly(Side.CLIENT)
public class GuiImagePreview extends GuiScreen {

    private static final int MAX_CACHE_ENTRIES = 16;
    private static final float MIN_ZOOM = 0.25f;
    private static final float MAX_ZOOM = 4.0f;
    private static final int HEADER_HEIGHT = 28;
    private static final int FOOTER_HEIGHT = 44;

    private static final int BTN_MODE = 0;
    private static final int BTN_BROWSER = 1;
    private static final int BTN_COPY_URL = 2;
    private static final int BTN_CLOSE = 3;

    private static final ExecutorService DOWNLOAD_WORKER = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "CrossTie-ImagePreview-Worker");
        t.setDaemon(true);
        return t;
    });

    // URL をキーとした LRU メモリキャッシュ (追い出し時に GL テクスチャを解放)
    private static final Map<String, CachedImageData> CACHE = Collections.synchronizedMap(
            new LinkedHashMap<String, CachedImageData>(MAX_CACHE_ENTRIES + 1, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<String, CachedImageData> eldest) {
                    if (size() > MAX_CACHE_ENTRIES) {
                        final CachedImageData evicted = eldest.getValue();
                        if (evicted != null) {
                            Minecraft mc = Minecraft.getMinecraft();
                            if (mc != null) {
                                mc.func_152344_a(evicted::disposeTextures);
                            }
                        }
                        return true;
                    }
                    return false;
                }
            });

    private final String imageUrl;
    private final String fileName;

    private volatile boolean loading = true;
    private volatile String errorMessage = null;

    private List<FrameData> frames = new ArrayList<>();
    private int currentFrameIndex = 0;
    private long lastFrameTime = 0;

    private int originalWidth = 0;
    private int originalHeight = 0;

    // 表示モード (true: 画面フィット, false: 手動ズーム / 等倍)
    private boolean fitToScreen = true;
    private float zoomScale = 1.0f;
    private int panX = 0;
    private int panY = 0;
    private int dragStartX = 0;
    private int dragStartY = 0;
    private boolean isDragging = false;

    private GuiButton modeButton;
    private GuiButton copyButton;
    private long copyFeedbackUntilMs = 0L;

    public GuiImagePreview(String imageUrl, String fileName) {
        this.imageUrl = imageUrl != null ? imageUrl : "";
        this.fileName = (fileName != null && !fileName.isEmpty()) ? fileName : "image";
    }

    @SuppressWarnings("unchecked")
    @Override
    public void initGui() {
        super.initGui();
        this.buttonList.clear();

        int btnW = Math.min(84, Math.max(58, (this.width - 40) / 4 - 6));
        int gap = 6;
        int totalW = btnW * 4 + gap * 3;
        int startX = (this.width - totalW) / 2;
        int btnY = this.height - 26;

        this.modeButton = new GuiButton(BTN_MODE, startX, btnY, btnW, 18, getModeButtonLabel());
        GuiButton browserButton = new GuiButton(BTN_BROWSER, startX + (btnW + gap), btnY, btnW, 18,
                I18n.format("crosstie.gui.imagePreview.btn_browser"));
        this.copyButton = new GuiButton(BTN_COPY_URL, startX + (btnW + gap) * 2, btnY, btnW, 18,
                I18n.format("crosstie.gui.imagePreview.btn_copy_url"));
        GuiButton closeButton = new GuiButton(BTN_CLOSE, startX + (btnW + gap) * 3, btnY, btnW, 18,
                I18n.format("crosstie.gui.imagePreview.btn_close"));

        this.buttonList.add(this.modeButton);
        this.buttonList.add(browserButton);
        this.buttonList.add(this.copyButton);
        this.buttonList.add(closeButton);

        if (!this.frames.isEmpty()) {
            this.loading = false;
            return;
        }

        CachedImageData cached = CACHE.get(imageUrl);
        if (cached != null && !cached.frames.isEmpty()) {
            this.frames = cached.frames;
            this.originalWidth = cached.width;
            this.originalHeight = cached.height;
            this.loading = false;
            this.lastFrameTime = System.currentTimeMillis();
            return;
        }

        this.loading = true;
        this.errorMessage = null;

        DOWNLOAD_WORKER.submit(() -> {
            try {
                URL url = new URL(imageUrl);
                HttpURLConnection conn = (HttpURLConnection) url.openConnection();
                conn.setRequestMethod("GET");
                conn.setRequestProperty("User-Agent", "CrossTie-Minecraft-1.7.10");
                conn.setConnectTimeout(8000);
                conn.setReadTimeout(10000);

                int code = conn.getResponseCode();
                if (code != 200) {
                    throw new RuntimeException("HTTP " + code + ": " + conn.getResponseMessage());
                }

                ByteArrayOutputStream baos = new ByteArrayOutputStream();
                try (InputStream in = conn.getInputStream()) {
                    byte[] buf = new byte[8192];
                    int n;
                    while ((n = in.read(buf)) != -1) {
                        baos.write(buf, 0, n);
                    }
                }

                byte[] bytes = baos.toByteArray();
                if (bytes.length == 0) {
                    throw new RuntimeException("Empty response body");
                }

                List<BufferedImage> rawFrames = new ArrayList<>();
                List<Integer> delays = new ArrayList<>();

                // GIF アニメーションのフレーム抽出 (メタデータからフレーム遅延・座標合成を取得)
                boolean gifSuccess = decodeGifFrames(bytes, rawFrames, delays);

                // 静止画フォールバック (PNG / JPG / BMP 等)
                if (!gifSuccess || rawFrames.isEmpty()) {
                    BufferedImage single = ImageIO.read(new ByteArrayInputStream(bytes));
                    if (single == null) {
                        throw new RuntimeException("Unsupported image format");
                    }
                    rawFrames.add(single);
                    delays.add(1000);
                }

                int w = rawFrames.get(0).getWidth();
                int h = rawFrames.get(0).getHeight();

                Minecraft.getMinecraft().func_152344_a(() -> {
                    try {
                        List<FrameData> loadedFrames = new ArrayList<>();
                        for (int i = 0; i < rawFrames.size(); i++) {
                            BufferedImage bi = rawFrames.get(i);
                            DynamicTexture dynTex = new DynamicTexture(bi);
                            ResourceLocation loc = Minecraft.getMinecraft().getTextureManager()
                                    .getDynamicTextureLocation("crosstie_img_" + System.nanoTime() + "_" + i, dynTex);
                            loadedFrames.add(new FrameData(loc, dynTex, delays.get(i)));
                        }

                        GuiImagePreview.this.frames = loadedFrames;
                        GuiImagePreview.this.originalWidth = w;
                        GuiImagePreview.this.originalHeight = h;
                        GuiImagePreview.this.loading = false;
                        GuiImagePreview.this.lastFrameTime = System.currentTimeMillis();

                        CACHE.put(imageUrl, new CachedImageData(loadedFrames, w, h));
                    } catch (Throwable t) {
                        GuiImagePreview.this.errorMessage = t.getMessage();
                        GuiImagePreview.this.loading = false;
                    }
                });

            } catch (Throwable t) {
                CrossTie.LOGGER.warn("[Discord] Failed to download image from {}: {}", imageUrl, t.getMessage());
                Minecraft.getMinecraft().func_152344_a(() -> {
                    GuiImagePreview.this.errorMessage = t.getMessage();
                    GuiImagePreview.this.loading = false;
                });
            }
        });
    }

    private static boolean decodeGifFrames(byte[] bytes, List<BufferedImage> outFrames, List<Integer> outDelays) {
        ImageReader reader = null;
        try {
            Iterator<ImageReader> readers = ImageIO.getImageReadersByFormatName("gif");
            if (!readers.hasNext()) {
                return false;
            }
            reader = readers.next();
            try (ImageInputStream iis = ImageIO.createImageInputStream(new ByteArrayInputStream(bytes))) {
                reader.setInput(iis, false);
                int numImages = reader.getNumImages(true);
                if (numImages <= 1) {
                    return false;
                }

                int canvasW = reader.getWidth(0);
                int canvasH = reader.getHeight(0);
                BufferedImage master = new BufferedImage(canvasW, canvasH, BufferedImage.TYPE_INT_ARGB);
                Graphics2D g2d = master.createGraphics();
                try {
                    for (int i = 0; i < numImages; i++) {
                        BufferedImage frame = reader.read(i);
                        IIOMetadata metadata = reader.getImageMetadata(i);

                        int fx = 0;
                        int fy = 0;
                        int delayMs = 100;
                        String disposal = "none";

                        if (metadata != null && metadata.getNativeMetadataFormatName() != null) {
                            Node root = metadata.getAsTree(metadata.getNativeMetadataFormatName());
                            NodeList children = root.getChildNodes();
                            for (int c = 0; c < children.getLength(); c++) {
                                Node node = children.item(c);
                                String name = node.getNodeName();
                                NamedNodeMap attrs = node.getAttributes();
                                if (attrs == null) {
                                    continue;
                                }
                                if ("GraphicControlExtension".equalsIgnoreCase(name)) {
                                    Node delayNode = attrs.getNamedItem("delayTime");
                                    if (delayNode != null) {
                                        try {
                                            int parsed = Integer.parseInt(delayNode.getNodeValue()) * 10;
                                            delayMs = (parsed < 20) ? 100 : parsed;
                                        } catch (NumberFormatException ignored) {
                                        }
                                    }
                                    Node dispNode = attrs.getNamedItem("disposalMethod");
                                    if (dispNode != null) {
                                        disposal = dispNode.getNodeValue();
                                    }
                                } else if ("ImageDescriptor".equalsIgnoreCase(name)) {
                                    Node leftNode = attrs.getNamedItem("imageLeftPosition");
                                    Node topNode = attrs.getNamedItem("imageTopPosition");
                                    try {
                                        if (leftNode != null) fx = Integer.parseInt(leftNode.getNodeValue());
                                        if (topNode != null) fy = Integer.parseInt(topNode.getNodeValue());
                                    } catch (NumberFormatException ignored) {
                                    }
                                }
                            }
                        }

                        BufferedImage backup = null;
                        if ("restoreToPrevious".equals(disposal)) {
                            backup = copyImage(master);
                        }

                        g2d.drawImage(frame, fx, fy, null);
                        outFrames.add(copyImage(master));
                        outDelays.add(delayMs);

                        if ("restoreToBackgroundColor".equals(disposal)) {
                            g2d.setBackground(new Color(0, 0, 0, 0));
                            g2d.clearRect(fx, fy, frame.getWidth(), frame.getHeight());
                        } else if ("restoreToPrevious".equals(disposal) && backup != null) {
                            g2d.setBackground(new Color(0, 0, 0, 0));
                            g2d.clearRect(0, 0, canvasW, canvasH);
                            g2d.drawImage(backup, 0, 0, null);
                        }
                    }
                } finally {
                    g2d.dispose();
                }
                return !outFrames.isEmpty();
            }
        } catch (Throwable ignored) {
            outFrames.clear();
            outDelays.clear();
            return false;
        } finally {
            if (reader != null) {
                reader.dispose();
            }
        }
    }

    private static BufferedImage copyImage(BufferedImage src) {
        BufferedImage copy = new BufferedImage(src.getWidth(), src.getHeight(), BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = copy.createGraphics();
        g.drawImage(src, 0, 0, null);
        g.dispose();
        return copy;
    }

    private String getModeButtonLabel() {
        return fitToScreen
                ? I18n.format("crosstie.gui.imagePreview.btn_actual")
                : I18n.format("crosstie.gui.imagePreview.btn_fit");
    }

    private float computeEffectiveScale() {
        if (originalWidth <= 0 || originalHeight <= 0) {
            return 1.0f;
        }
        if (fitToScreen) {
            int availW = Math.max(10, this.width - 36);
            int availH = Math.max(10, this.height - HEADER_HEIGHT - FOOTER_HEIGHT - 20);
            float fit = Math.min((float) availW / originalWidth, (float) availH / originalHeight);
            return Math.min(1.0f, fit); // 小さい画像の過剰引き伸ばしを防止
        }
        return zoomScale;
    }

    @Override
    public void drawScreen(int mouseX, int mouseY, float partialTicks) {
        // コピー完了フィードバックの自動復帰
        if (this.copyButton != null) {
            if (System.currentTimeMillis() < this.copyFeedbackUntilMs) {
                this.copyButton.displayString = "§a" + I18n.format("crosstie.gui.imagePreview.copied");
            } else {
                this.copyButton.displayString = I18n.format("crosstie.gui.imagePreview.btn_copy_url");
            }
        }
        if (this.modeButton != null) {
            this.modeButton.displayString = getModeButtonLabel();
            this.modeButton.enabled = !loading && errorMessage == null && !frames.isEmpty();
        }

        // CrossTie 共通ダークオーバーレイ
        drawRect(0, 0, this.width, this.height, CrossTieUiTheme.ARGB_BG_DARK_TRANSLUCENT);

        if (loading) {
            String msg = I18n.format("crosstie.gui.imagePreview.loading");
            this.drawCenteredString(this.fontRendererObj, msg, this.width / 2, this.height / 2 - 12,
                    CrossTieUiTheme.RGB_ACCENT_SECONDARY);
            String urlShort = (imageUrl.length() > 64) ? imageUrl.substring(0, 61) + "..." : imageUrl;
            this.drawCenteredString(this.fontRendererObj, urlShort, this.width / 2, this.height / 2 + 4,
                    CrossTieUiTheme.RGB_TEXT_MUTED);
            drawFooterBar();
            super.drawScreen(mouseX, mouseY, partialTicks);
            return;
        }

        if (errorMessage != null || frames.isEmpty()) {
            String err = I18n.format("crosstie.gui.imagePreview.failed");
            this.drawCenteredString(this.fontRendererObj, err, this.width / 2, this.height / 2 - 22,
                    CrossTieUiTheme.RGB_DANGER);
            String reasonVal = (errorMessage != null && !errorMessage.isEmpty())
                    ? errorMessage
                    : I18n.format("crosstie.gui.imagePreview.unknown_error");
            String detail = I18n.format("crosstie.gui.imagePreview.reason", reasonVal);
            this.drawCenteredString(this.fontRendererObj, detail, this.width / 2, this.height / 2 - 4,
                    CrossTieUiTheme.RGB_TEXT_MUTED);
            String hint = I18n.format("crosstie.gui.imagePreview.open_browser_hint");
            this.drawCenteredString(this.fontRendererObj, hint, this.width / 2, this.height / 2 + 14,
                    CrossTieUiTheme.RGB_ACCENT_SECONDARY);
            drawFooterBar();
            super.drawScreen(mouseX, mouseY, partialTicks);
            return;
        }

        // アニメーション GIF のフレーム進行
        if (frames.size() > 1) {
            long now = System.currentTimeMillis();
            FrameData current = frames.get(currentFrameIndex);
            if (now - lastFrameTime >= current.delayMs) {
                currentFrameIndex = (currentFrameIndex + 1) % frames.size();
                lastFrameTime = now;
            }
        }

        FrameData frame = frames.get(currentFrameIndex);
        float scale = computeEffectiveScale();

        int drawW = Math.max(1, (int) (originalWidth * scale));
        int drawH = Math.max(1, (int) (originalHeight * scale));
        int centerY = HEADER_HEIGHT + (this.height - HEADER_HEIGHT - FOOTER_HEIGHT) / 2;
        int drawX = (this.width - drawW) / 2 + (fitToScreen ? 0 : panX);
        int drawY = centerY - drawH / 2 + (fitToScreen ? 0 : panY);

        // 画像のドロップシャドウ + CrossTie 共通境界線
        drawRect(drawX - 3, drawY - 3, drawX + drawW + 3, drawY + drawH + 3, 0x66000000);
        drawRect(drawX - 1, drawY - 1, drawX + drawW + 1, drawY + drawH + 1, CrossTieUiTheme.ARGB_BORDER);

        // 高画質テクスチャレンダリング
        GL11.glPushMatrix();
        GL11.glEnable(GL11.GL_BLEND);
        OpenGlHelper.glBlendFunc(770, 771, 1, 0);
        GL11.glColor4f(1.0F, 1.0F, 1.0F, 1.0F);

        this.mc.getTextureManager().bindTexture(frame.location);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_LINEAR);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_LINEAR);

        Tessellator tessellator = Tessellator.instance;
        tessellator.startDrawingQuads();
        tessellator.addVertexWithUV(drawX, drawY + drawH, this.zLevel, 0.0, 1.0);
        tessellator.addVertexWithUV(drawX + drawW, drawY + drawH, this.zLevel, 1.0, 1.0);
        tessellator.addVertexWithUV(drawX + drawW, drawY, this.zLevel, 1.0, 0.0);
        tessellator.addVertexWithUV(drawX, drawY, this.zLevel, 0.0, 0.0);
        tessellator.draw();

        GL11.glDisable(GL11.GL_BLEND);
        GL11.glPopMatrix();

        // 上部半透明ヘッダーバー + アクセントライン
        drawRect(0, 0, this.width, HEADER_HEIGHT, CrossTieUiTheme.ARGB_BAR_TRANSLUCENT);
        drawRect(0, 0, this.width, 2, CrossTieUiTheme.ARGB_ACCENT_PRIMARY);
        drawRect(0, HEADER_HEIGHT - 1, this.width, HEADER_HEIGHT, CrossTieUiTheme.ARGB_ACCENT_PRIMARY_TRANSLUCENT);
        int zoomPct = Math.round(scale * 100.0f);
        String title = fileName + " §7(" + originalWidth + "x" + originalHeight
                + " | " + zoomPct + "%"
                + (frames.size() > 1 ? " | GIF " + frames.size() + "f" : "") + ")";
        this.drawCenteredString(this.fontRendererObj, title, this.width / 2, 10, CrossTieUiTheme.RGB_TEXT_PRIMARY);

        // 下部半透明フッターバー + 操作ガイド
        drawFooterBar();

        super.drawScreen(mouseX, mouseY, partialTicks);
    }

    private void drawFooterBar() {
        int footerTop = this.height - FOOTER_HEIGHT;
        drawRect(0, footerTop, this.width, this.height, CrossTieUiTheme.ARGB_BAR_TRANSLUCENT);
        drawRect(0, footerTop, this.width, footerTop + 1, CrossTieUiTheme.ARGB_ACCENT_PRIMARY_TRANSLUCENT);
        String guide = I18n.format("crosstie.gui.imagePreview.guide");
        this.drawCenteredString(this.fontRendererObj, guide, this.width / 2, footerTop + 5,
                CrossTieUiTheme.RGB_TEXT_MUTED);
    }

    @Override
    protected void actionPerformed(GuiButton button) {
        if (button.id == BTN_MODE) {
            toggleFitMode();
        } else if (button.id == BTN_BROWSER) {
            openInBrowser();
        } else if (button.id == BTN_COPY_URL) {
            GuiScreen.setClipboardString(this.imageUrl);
            this.copyFeedbackUntilMs = System.currentTimeMillis() + 2000L;
        } else if (button.id == BTN_CLOSE) {
            this.mc.displayGuiScreen(null);
        }
    }

    private void toggleFitMode() {
        fitToScreen = !fitToScreen;
        zoomScale = 1.0f;
        panX = 0;
        panY = 0;
    }

    @Override
    public void handleMouseInput() {
        super.handleMouseInput();
        int wheel = Mouse.getEventDWheel();
        if (wheel != 0 && !loading && errorMessage == null && !frames.isEmpty()) {
            float current = computeEffectiveScale();
            float factor = (wheel > 0) ? 1.15f : (1.0f / 1.15f);
            zoomScale = Math.max(MIN_ZOOM, Math.min(MAX_ZOOM, current * factor));
            fitToScreen = false;
        }
    }

    @Override
    protected void mouseClicked(int mouseX, int mouseY, int mouseButton) {
        super.mouseClicked(mouseX, mouseY, mouseButton);

        // フッターバーやヘッダーバー内でのクリックは画像ドラッグ・背景閉じにしない
        if (mouseY < HEADER_HEIGHT || mouseY > this.height - FOOTER_HEIGHT) {
            return;
        }

        if (mouseButton == 0 && !loading && errorMessage == null && !frames.isEmpty()) {
            if (fitToScreen) {
                float scale = computeEffectiveScale();
                int drawW = (int) (originalWidth * scale);
                int drawH = (int) (originalHeight * scale);
                int centerY = HEADER_HEIGHT + (this.height - HEADER_HEIGHT - FOOTER_HEIGHT) / 2;
                int drawX = (this.width - drawW) / 2;
                int drawY = centerY - drawH / 2;

                if (mouseX < drawX || mouseX > drawX + drawW || mouseY < drawY || mouseY > drawY + drawH) {
                    this.mc.displayGuiScreen(null);
                }
            } else {
                isDragging = true;
                dragStartX = mouseX - panX;
                dragStartY = mouseY - panY;
            }
        }
    }

    @Override
    protected void mouseClickMove(int mouseX, int mouseY, int clickedMouseButton, long timeSinceLastClick) {
        if (!fitToScreen && isDragging && clickedMouseButton == 0) {
            panX = mouseX - dragStartX;
            panY = mouseY - dragStartY;
        }
        super.mouseClickMove(mouseX, mouseY, clickedMouseButton, timeSinceLastClick);
    }

    @Override
    protected void mouseMovedOrUp(int mouseX, int mouseY, int which) {
        if (which == 0) {
            isDragging = false;
        }
        super.mouseMovedOrUp(mouseX, mouseY, which);
    }

    @Override
    protected void keyTyped(char typedChar, int keyCode) {
        if (keyCode == 1) { // ESC
            this.mc.displayGuiScreen(null);
            return;
        }
        if (keyCode == 48) { // B
            openInBrowser();
            return;
        }
        if (keyCode == 44) { // Z
            toggleFitMode();
            return;
        }
        super.keyTyped(typedChar, keyCode);
    }

    private void openInBrowser() {
        try {
            if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.BROWSE)) {
                Desktop.getDesktop().browse(new URI(imageUrl));
            } else {
                Runtime.getRuntime().exec(new String[] { "rundll32", "url.dll,FileProtocolHandler", imageUrl });
            }
        } catch (Throwable t) {
            CrossTie.LOGGER.warn("[Discord] Failed to open URL in browser: {}", t.getMessage());
        }
    }

    @Override
    public boolean doesGuiPauseGame() {
        return false;
    }

    private static final class FrameData {
        public final ResourceLocation location;
        public final DynamicTexture texture;
        public final int delayMs;

        public FrameData(ResourceLocation location, DynamicTexture texture, int delayMs) {
            this.location = location;
            this.texture = texture;
            this.delayMs = delayMs;
        }
    }

    private static final class CachedImageData {
        public final List<FrameData> frames;
        public final int width;
        public final int height;

        public CachedImageData(List<FrameData> frames, int width, int height) {
            this.frames = frames;
            this.width = width;
            this.height = height;
        }

        public void disposeTextures() {
            for (FrameData f : frames) {
                try {
                    f.texture.deleteGlTexture();
                } catch (Throwable ignored) {
                }
            }
        }
    }
}
