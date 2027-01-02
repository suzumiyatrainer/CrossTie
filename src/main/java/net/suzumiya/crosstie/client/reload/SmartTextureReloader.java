package net.suzumiya.crosstie.client.reload;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import jp.ngt.ngtlib.io.NGTFileLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.ITextureObject;
import net.minecraft.client.renderer.texture.SimpleTexture;
import net.minecraft.client.renderer.texture.TextureManager;
import net.minecraft.client.renderer.texture.TextureMap;
import net.minecraft.client.renderer.texture.TextureUtil;
import net.minecraft.client.resources.IResource;
import net.minecraft.util.ResourceLocation;
import net.suzumiya.crosstie.CrossTie;
import net.suzumiya.crosstie.client.texture.SpngTextureUploader;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.InputStream;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * D-3 / D-6 共通基盤: 変更された RTM テクスチャのみ既存 GLID へ直接上書きアップロードするリローダ。
 *
 * <p>全 RTM テクスチャの盲目的な {@code ImageIO.read} を廃止し、Tier 1（対象モデルのみ）および
 * Tier 2（変更パック配下のみ）で超高速・低 GC にテクスチャを更新する。</p>
 */
@SideOnly(Side.CLIENT)
public final class SmartTextureReloader {

    private static volatile Field textureMapField = null;
    private static volatile boolean fieldLookedUp = false;

    private SmartTextureReloader() {
    }

    /**
     * 指定された {@link ResourceLocation} 群のみ GL テクスチャを再読み込みして上書きする（メインスレッド専用）。
     */
    public static int reloadResources(Collection<ResourceLocation> targets) {
        if (targets == null || targets.isEmpty()) {
            return 0;
        }
        Minecraft mc = Minecraft.getMinecraft();
        if (mc == null || mc.getTextureManager() == null) {
            return 0;
        }
        Map<ResourceLocation, ITextureObject> map = getTextureObjectMap(mc.getTextureManager());
        if (map == null) {
            return 0;
        }

        Set<ResourceLocation> unique = new HashSet<>(targets);
        int count = 0;
        for (ResourceLocation res : unique) {
            if (res == null) {
                continue;
            }
            if (reloadSingle(mc, map, res)) {
                count++;
            }
        }
        return count;
    }

    /**
     * 指定された正規化パス集合（またはドメイン集合）に該当するロード済み RTM テクスチャのみ再読み込みする。
     */
    public static int reloadMatchingPaths(Set<String> normalizedAssetPaths) {
        if (normalizedAssetPaths == null || normalizedAssetPaths.isEmpty()) {
            return 0;
        }
        Minecraft mc = Minecraft.getMinecraft();
        if (mc == null || mc.getTextureManager() == null) {
            return 0;
        }
        Map<ResourceLocation, ITextureObject> map = getTextureObjectMap(mc.getTextureManager());
        if (map == null) {
            return 0;
        }

        List<ResourceLocation> matched = new ArrayList<>();
        for (Map.Entry<ResourceLocation, ITextureObject> entry : map.entrySet()) {
            ResourceLocation res = entry.getKey();
            ITextureObject tex = entry.getValue();
            if (res == null || tex == null || tex instanceof TextureMap) {
                continue;
            }
            String normPath = normalize(res.getResourcePath());
            String domainPath = normalize(res.getResourceDomain() + "/" + res.getResourcePath());
            if (normalizedAssetPaths.contains(normPath) || normalizedAssetPaths.contains(domainPath)) {
                matched.add(res);
            }
        }

        int count = 0;
        for (int i = 0; i < matched.size(); i++) {
            if (reloadSingle(mc, map, matched.get(i))) {
                count++;
            }
        }
        return count;
    }

    /**
     * フルリロード用: ロード済みの全 RTM 関連テクスチャを再読み込みする（メインスレッド専用）。
     */
    public static int reloadAllRtmTextures() {
        Minecraft mc = Minecraft.getMinecraft();
        if (mc == null || mc.getTextureManager() == null) {
            return 0;
        }
        Map<ResourceLocation, ITextureObject> map = getTextureObjectMap(mc.getTextureManager());
        if (map == null) {
            return 0;
        }

        List<ResourceLocation> rtmTextures = new ArrayList<>();
        for (Map.Entry<ResourceLocation, ITextureObject> entry : map.entrySet()) {
            ResourceLocation res = entry.getKey();
            ITextureObject tex = entry.getValue();
            if (res == null || tex == null || tex instanceof TextureMap) {
                continue;
            }
            String domain = res.getResourceDomain();
            String path = res.getResourcePath();
            boolean isRtm = (!"minecraft".equals(domain) && !"realms".equals(domain) && !"forge".equals(domain))
                    || ("minecraft".equals(domain)
                            && (path.startsWith("textures/train/") || path.startsWith("textures/signboard/")
                                    || path.startsWith("textures/flag/") || path.startsWith("textures/rrs/")
                                    || path.startsWith("models/") || path.contains("rtm")));
            if (isRtm) {
                rtmTextures.add(res);
            }
        }

        int count = 0;
        for (int i = 0; i < rtmTextures.size(); i++) {
            if (reloadSingle(mc, map, rtmTextures.get(i))) {
                count++;
            }
        }
        CrossTie.LOGGER.info("[SmartTextureReloader] Reloaded {} RTM textures.", count);
        return count;
    }

    private static boolean reloadSingle(Minecraft mc, Map<ResourceLocation, ITextureObject> map, ResourceLocation res) {
        InputStream is = null;
        try {
            try {
                is = NGTFileLoader.getInputStream(res);
            } catch (Throwable ignored) {
                try {
                    IResource ires = mc.getResourceManager().getResource(res);
                    if (ires != null) {
                        is = ires.getInputStream();
                    }
                } catch (Throwable ignored2) {
                }
            }
            if (is == null) {
                return false;
            }
            if (SpngTextureUploader.isAvailable()) {
                byte[] bytes = SpngTextureUploader.readAllBytes(is);
                final ITextureObject existing = map.get(res);
                final int[] createdGlId = new int[] { existing != null ? existing.getGlTextureId() : -1 };
                boolean uploaded = SpngTextureUploader.tryDecodeAndUploadPng(
                        bytes,
                        bytes.length,
                        () -> {
                            if (createdGlId[0] == -1) {
                                SimpleTexture simpleTex = new SimpleTexture(res);
                                createdGlId[0] = simpleTex.getGlTextureId();
                                map.put(res, simpleTex);
                            }
                            return createdGlId[0];
                        },
                        false,
                        false);
                if (uploaded) {
                    return true;
                }
                BufferedImage biFallback = ImageIO.read(new java.io.ByteArrayInputStream(bytes, 0, bytes.length));
                if (biFallback == null) {
                    return false;
                }
                int glId = createdGlId[0];
                if (glId == -1) {
                    SimpleTexture simpleTex = new SimpleTexture(res);
                    glId = simpleTex.getGlTextureId();
                    map.put(res, simpleTex);
                }
                TextureUtil.uploadTextureImageAllocate(glId, biFallback, false, false);
                return true;
            }
            BufferedImage bi = ImageIO.read(is);
            if (bi == null) {
                return false;
            }
            ITextureObject oldTex = map.get(res);
            int glId = oldTex != null ? oldTex.getGlTextureId() : -1;
            if (glId == -1) {
                SimpleTexture simpleTex = new SimpleTexture(res);
                glId = simpleTex.getGlTextureId();
                map.put(res, simpleTex);
            }
            TextureUtil.uploadTextureImageAllocate(glId, bi, false, false);
            return true;
        } catch (Throwable ignored) {
            return false;
        } finally {
            if (is != null) {
                try {
                    is.close();
                } catch (Throwable ignored) {
                }
            }
        }
    }

    @SuppressWarnings("unchecked")
    private static Map<ResourceLocation, ITextureObject> getTextureObjectMap(TextureManager tm) {
        if (!fieldLookedUp) {
            fieldLookedUp = true;
            for (Field f : TextureManager.class.getDeclaredFields()) {
                if (Map.class.isAssignableFrom(f.getType())) {
                    f.setAccessible(true);
                    textureMapField = f;
                    break;
                }
            }
        }
        if (textureMapField == null) {
            return null;
        }
        try {
            return (Map<ResourceLocation, ITextureObject>) textureMapField.get(tm);
        } catch (Throwable ignored) {
            return null;
        }
    }

    public static String normalize(String path) {
        if (path == null) {
            return "";
        }
        String s = path.replace('\\', '/').toLowerCase(Locale.ROOT);
        while (s.startsWith("/")) {
            s = s.substring(1);
        }
        return s;
    }
}
