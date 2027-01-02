package net.suzumiya.crosstie.gui;

import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.resources.I18n;
import net.suzumiya.crosstie.client.ui.CrossTieUiTheme;
import org.lwjgl.opengl.GL11;

public class GuiReloadingWaitScreen extends GuiScreen {

    private final Thread loadingThread;
    private GuiButton okButton;
    private boolean isFinished = false;

    public volatile boolean hasError = false;

    private volatile int totalModels = -1;
    private volatile int loadedModels = 0;
    private float displayedProgress = 0.0f;
    private int updateTimer = 0;

    public GuiReloadingWaitScreen(Thread loadingThread) {
        this.loadingThread = loadingThread;
    }

    @SuppressWarnings({ "unchecked" })
    @Override
    public void initGui() {
        this.buttonList.clear();
        this.okButton = new GuiButton(0, this.width / 2 - 100, this.height / 2 + 50, 200, 20, I18n.format("gui.done"));
        this.okButton.enabled = false;
        this.okButton.visible = false;
        this.buttonList.add(this.okButton);
        // 二重の NGTFileLoader.findFile スキャンを廃止（I/O 削減）
        this.totalModels = 0;
    }

    @Override
    public void updateScreen() {
        super.updateScreen();
        if (!this.isFinished && (this.loadingThread == null || !this.loadingThread.isAlive())) {
            this.isFinished = true;
            if (RTMReloadPacksLogic.lastReloadFailed) {
                this.hasError = true;
            }
            this.okButton.enabled = true;
            this.okButton.visible = true;
            
            // Finish reloading and atomic swap (or rollback on error) on the main thread
            net.suzumiya.crosstie.gui.RTMReloadPacksLogic.finishReloadOnMainThread();
            
            if (!this.hasError) {
                try {
                    net.minecraft.util.ResourceLocation soundLoc = new net.minecraft.util.ResourceLocation("crosstie", "sounds/rtmreloaded.wav");
                    final java.io.InputStream is = this.mc.getResourceManager().getResource(soundLoc).getInputStream();
                    final javax.sound.sampled.AudioInputStream audioIn = javax.sound.sampled.AudioSystem.getAudioInputStream(new java.io.BufferedInputStream(is));
                    final javax.sound.sampled.Clip clip = javax.sound.sampled.AudioSystem.getClip();
                    clip.open(audioIn);

                    if (clip.isControlSupported(javax.sound.sampled.FloatControl.Type.MASTER_GAIN)) {
                        javax.sound.sampled.FloatControl gainControl = (javax.sound.sampled.FloatControl) clip.getControl(javax.sound.sampled.FloatControl.Type.MASTER_GAIN);
                        float dB = (float) (20.0 * Math.log10(0.9));
                        gainControl.setValue(dB);
                    }

                    clip.addLineListener(event -> {
                        if (event.getType() == javax.sound.sampled.LineEvent.Type.STOP) {
                            try {
                                clip.close();
                            } catch (Exception ignored) {
                            }
                            try {
                                audioIn.close();
                            } catch (Exception ignored) {
                            }
                            try {
                                is.close();
                            } catch (Exception ignored) {
                            }
                        }
                    });
                    clip.start();
                } catch (Exception e) {
                    net.suzumiya.crosstie.CrossTie.LOGGER.error("Failed to play completion sound using standard Java audio, falling back to Minecraft sound engine", e);
                    try {
                        this.mc.getSoundHandler().playSound(net.minecraft.client.audio.PositionedSoundRecord.func_147674_a(new net.minecraft.util.ResourceLocation("crosstie", "rtmreloaded"), 1.0F));
                    } catch (Exception fallbackEx) {}
                }
            }
        }

        if (!this.isFinished) {
            this.updateTimer++;
            if (this.updateTimer >= 10) { // 0.5秒ごと (20 TPS * 0.5 = 10 ticks)
                this.updateTimer = 0;
                try {
                    java.lang.reflect.Field mapField = jp.ngt.rtm.modelpack.ModelPackManager.class.getDeclaredField("allModelSetMap");
                    mapField.setAccessible(true);
                    java.util.Map<?, ?> map = (java.util.Map<?, ?>) mapField.get(jp.ngt.rtm.modelpack.ModelPackManager.INSTANCE);
                    int loaded = 0;
                    for (Object innerMapObj : map.values()) {
                        if (innerMapObj instanceof java.util.Map) {
                            loaded += ((java.util.Map<?, ?>) innerMapObj).size();
                        }
                    }
                    this.loadedModels = loaded;
                } catch (Exception e) {
                }
            }
        }
    }

    @Override
    public void drawScreen(int mouseX, int mouseY, float partialTicks) {
        this.drawDefaultBackground();

        int panelWidth = Math.min(320, this.width - 32);
        int panelHeight = 104;
        int panelLeft = (this.width - panelWidth) / 2;
        int panelTop = this.height / 2 - 58;
        int panelRight = panelLeft + panelWidth;
        int panelBottom = panelTop + panelHeight;

        int accentBarColor = this.hasError
                ? CrossTieUiTheme.ARGB_DANGER
                : CrossTieUiTheme.ARGB_ACCENT_PRIMARY;

        // CrossTie 共通ダークカードパネル + アクセントバー
        drawRect(panelLeft - 1, panelTop - 1, panelRight + 1, panelBottom + 1, CrossTieUiTheme.ARGB_BORDER);
        drawRect(panelLeft, panelTop, panelRight, panelBottom, CrossTieUiTheme.ARGB_BG_PANEL_TRANSLUCENT);
        drawRect(panelLeft, panelTop, panelRight, panelTop + 3, accentBarColor);

        String message;
        int color;
        if (this.hasError) {
            message = I18n.format("crosstie.gui.reloadPacks.error");
            color = CrossTieUiTheme.RGB_DANGER;
        } else if (this.isFinished) {
            message = I18n.format("crosstie.gui.reloadPacks.done");
            color = CrossTieUiTheme.RGB_ACCENT_PRIMARY;
        } else {
            message = I18n.format("crosstie.gui.reloadPacks.wait");
            color = CrossTieUiTheme.RGB_ACCENT_SECONDARY;
        }

        // タイトル（パネル幅に合わせて自動スケール）
        int stringWidth = this.fontRendererObj.getStringWidth(message);
        float maxTitleWidth = panelWidth - 28;
        float titleScale = 1.6F;
        if (stringWidth > 0 && stringWidth * titleScale > maxTitleWidth) {
            titleScale = maxTitleWidth / stringWidth;
        }

        GL11.glPushMatrix();
        GL11.glScalef(titleScale, titleScale, 1.0F);
        this.drawCenteredString(this.fontRendererObj, message,
                (int) ((this.width / 2.0F) / titleScale),
                (int) ((panelTop + 18) / titleScale),
                color);
        GL11.glPopMatrix();

        // 区切り線
        drawRect(panelLeft + 16, panelTop + 42, panelRight - 16, panelTop + 43,
                CrossTieUiTheme.ARGB_ACCENT_SECONDARY_TRANSLUCENT);

        String cacheMsgKey = net.suzumiya.crosstie.gui.RTMReloadPacksLogic.currentCacheMessage;
        if (cacheMsgKey != null) {
            String cacheMsg = net.minecraft.client.resources.I18n.format(cacheMsgKey);
            this.drawCenteredString(this.fontRendererObj, cacheMsg, this.width / 2, panelTop + 62,
                    CrossTieUiTheme.RGB_TEXT_MUTED);
        } else if (!this.isFinished && this.totalModels > 0) {
            int barWidth = Math.min(260, panelWidth - 36);
            int barHeight = 12;
            int x = (this.width - barWidth) / 2;
            int y = panelTop + 58;

            float targetProgress = Math.min(1.0f, (float) this.loadedModels / this.totalModels);
            this.displayedProgress += (targetProgress - this.displayedProgress) * 0.15f;
            if (Math.abs(targetProgress - this.displayedProgress) < 0.002f) {
                this.displayedProgress = targetProgress;
            }

            drawRect(x - 1, y - 1, x + barWidth + 1, y + barHeight + 1, CrossTieUiTheme.ARGB_BORDER);
            drawRect(x, y, x + barWidth, y + barHeight, CrossTieUiTheme.ARGB_BG_DARK);

            int filledWidth = (int) (barWidth * this.displayedProgress);
            if (filledWidth > 0) {
                this.drawGradientRect(x, y, x + filledWidth, y + barHeight,
                        CrossTieUiTheme.ARGB_ACCENT_SECONDARY, CrossTieUiTheme.ARGB_ACCENT_PRIMARY);
            }

            int shownLoaded = Math.min(this.loadedModels, this.totalModels);
            String pctStr = String.format("%.1f", targetProgress * 100.0f);
            String progressText = I18n.format("crosstie.gui.reloadPacks.progress", shownLoaded, this.totalModels, pctStr);
            this.drawCenteredString(this.fontRendererObj, progressText, this.width / 2, y + barHeight + 7,
                    CrossTieUiTheme.RGB_TEXT_PRIMARY);
        } else if (this.isFinished) {
            String subInfo;
            if (this.hasError) {
                subInfo = I18n.format("crosstie.gui.reloadPacks.rolled_back");
            } else if (RTMReloadPacksLogic.lastReloadMode == RTMReloadPacksLogic.ReloadMode.NO_CHANGES) {
                subInfo = I18n.format("crosstie.gui.reloadPacks.no_changes", RTMReloadPacksLogic.lastElapsedMs);
            } else if (RTMReloadPacksLogic.lastReloadMode == RTMReloadPacksLogic.ReloadMode.DIFFERENTIAL) {
                subInfo = I18n.format("crosstie.gui.reloadPacks.done_diff",
                        RTMReloadPacksLogic.lastChangedPackCount,
                        RTMReloadPacksLogic.lastReloadedModelCount,
                        String.format("%.2f", RTMReloadPacksLogic.lastElapsedMs / 1000.0));
            } else {
                subInfo = I18n.format("crosstie.gui.reloadPacks.done_full",
                        String.format("%.2f", RTMReloadPacksLogic.lastElapsedMs / 1000.0));
            }
            this.drawCenteredString(this.fontRendererObj, subInfo, this.width / 2, panelTop + 62,
                    this.hasError ? CrossTieUiTheme.RGB_DANGER : CrossTieUiTheme.RGB_TEXT_PRIMARY);
        } else if (!this.isFinished && this.totalModels == -1) {
            String calculatingText = I18n.format("crosstie.gui.reloadPacks.calculating");
            this.drawCenteredString(this.fontRendererObj, calculatingText, this.width / 2, panelTop + 62,
                    CrossTieUiTheme.RGB_TEXT_MUTED);
        }

        super.drawScreen(mouseX, mouseY, partialTicks);
    }

    @Override
    protected void actionPerformed(GuiButton button) {
        if (button.id == 0 && this.isFinished) {
            finishAndReturnToMainMenu();
        }
    }

    private void finishAndReturnToMainMenu() {
        // テクスチャ再アップロードは finishReloadOnMainThread() 内で差分実行済み・不要な System.gc() も廃止
        this.mc.displayGuiScreen(new net.minecraft.client.gui.GuiMainMenu());
    }

    @SuppressWarnings("unchecked")
    private void reloadRTMTexturesFast() {
        try {
            net.minecraft.client.renderer.texture.TextureManager tm = this.mc.getTextureManager();
            java.lang.reflect.Field mapField = null;
            for (java.lang.reflect.Field f : net.minecraft.client.renderer.texture.TextureManager.class.getDeclaredFields()) {
                if (f.getType() == java.util.Map.class) {
                    mapField = f;
                    break;
                }
            }
            if (mapField != null) {
                mapField.setAccessible(true);
                java.util.Map<net.minecraft.util.ResourceLocation, net.minecraft.client.renderer.texture.ITextureObject> map = 
                    (java.util.Map<net.minecraft.util.ResourceLocation, net.minecraft.client.renderer.texture.ITextureObject>) mapField.get(tm);
                
                int count = 0;
                java.util.List<net.minecraft.util.ResourceLocation> rtmTextures = new java.util.ArrayList<net.minecraft.util.ResourceLocation>();
                for (java.util.Map.Entry<net.minecraft.util.ResourceLocation, net.minecraft.client.renderer.texture.ITextureObject> entry : map.entrySet()) {
                    net.minecraft.util.ResourceLocation res = entry.getKey();
                    net.minecraft.client.renderer.texture.ITextureObject tex = entry.getValue();
                    
                    if (res != null && tex != null && !(tex instanceof net.minecraft.client.renderer.texture.TextureMap)) {
                        String domain = res.getResourceDomain();
                        String path = res.getResourcePath();
                        
                        boolean isRTM = false;
                        if (!domain.equals("minecraft") && !domain.equals("realms") && !domain.equals("forge")) {
                            isRTM = true;
                        } else if (domain.equals("minecraft") && (path.startsWith("textures/train/") || path.startsWith("models/") || path.contains("rtm"))) {
                            isRTM = true;
                        }

                        if (isRTM) {
                            rtmTextures.add(res);
                        }
                    }
                }

                for (net.minecraft.util.ResourceLocation res : rtmTextures) {
                    try {
                        net.minecraft.client.renderer.texture.ITextureObject oldTex = map.get(res);
                        int glId = -1;
                        if (oldTex != null) {
                            glId = oldTex.getGlTextureId();
                        }
                        
                        java.io.InputStream is = null;
                        try {
                            is = jp.ngt.ngtlib.io.NGTFileLoader.getInputStream(res);
                        } catch (Exception e) {
                            try {
                                net.minecraft.client.resources.IResource iresource = this.mc.getResourceManager().getResource(res);
                                is = iresource.getInputStream();
                            } catch (Exception ex) {}
                        }

                        if (is != null) {
                            java.awt.image.BufferedImage bufferedimage = javax.imageio.ImageIO.read(is);
                            is.close();
                            if (bufferedimage != null) {
                                if (glId == -1) {
                                    net.minecraft.client.renderer.texture.SimpleTexture simpleTex = new net.minecraft.client.renderer.texture.SimpleTexture(res);
                                    glId = simpleTex.getGlTextureId();
                                    map.put(res, simpleTex);
                                }
                                net.minecraft.client.renderer.texture.TextureUtil.uploadTextureImageAllocate(glId, bufferedimage, false, false);
                                count++;
                            }
                        }
                    } catch (Exception e) {}
                }
                net.suzumiya.crosstie.CrossTie.LOGGER.info("Fast reloaded " + count + " RTM textures.");
            }
        } catch (Exception e) {
            net.suzumiya.crosstie.CrossTie.LOGGER.error("Failed to fast-reload RTM textures", e);
        }
    }

    @Override
    protected void keyTyped(char typedChar, int keyCode) {
        // Disable ESC to prevent closing while loading
        if (this.isFinished && keyCode == 1) {
            finishAndReturnToMainMenu();
        }
    }
}
