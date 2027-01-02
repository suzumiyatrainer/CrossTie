package net.suzumiya.crosstie.client;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import java.util.Map;
import java.util.WeakHashMap;
import jp.ngt.mcte.item.ItemMiniature;
import jp.ngt.ngtlib.block.NGTObject;
import jp.ngt.ngtlib.renderer.DisplayList;
import jp.ngt.ngtlib.renderer.GLHelper;
import jp.ngt.ngtlib.renderer.NGTRenderer;
import jp.ngt.ngtlib.util.NGTUtil;
import jp.ngt.ngtlib.util.NGTUtilClient;
import jp.ngt.ngtlib.world.NGTWorld;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.OpenGlHelper;
import net.minecraft.client.renderer.texture.TextureMap;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraftforge.client.MinecraftForgeClient;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;

/**
 * MCTE ミニチュアをプレイヤー／モブの防具スロットへ装備した際の描画および明るさ同期を管理するクライアントヘルパー。
 *
 * <p>
 * 元の {@code RenderItemMiniature} では、ダミーワールド {@code NGTWorld} の {@code posY = -1} によって
 * 強制的に最大輝度 {@code (15, 15)} が DisplayList へ焼き込まれ、さらに描画末尾で
 * {@code GLHelper.setLightmapMaxBrightness()} を呼んでライトマップを破壊していた。
 * 本クラスは装備中のエンティティ輝度（A-8 による車両内補正後を含む）を同期し、
 * 輝度変化時のみ装備専用の DisplayList を再コンパイルすることで、バニラ・Angelica・OptiFine すべてで
 * 周囲と一致した自然な明るさを実現する。
 * </p>
 */
@SideOnly(Side.CLIENT)
public final class MiniatureArmorLightContext {

    private static boolean active = false;
    private static boolean compilingBlocks = false;
    private static int currentBrightness = 0x00F000F0;
    private static int currentSkyLight = 15;
    private static int currentBlockLight = 15;
    private static float savedLightmapX = 240.0F;
    private static float savedLightmapY = 240.0F;

    private static final Map<ItemStack, ArmorProp> ARMOR_PROP_CACHE = new WeakHashMap<>();

    private MiniatureArmorLightContext() {
    }

    public static void beginArmorRender(int entityBrightness) {
        savedLightmapX = OpenGlHelper.lastBrightnessX;
        savedLightmapY = OpenGlHelper.lastBrightnessY;
        int effective = entityBrightness;
        if (effective == 0 && (savedLightmapX > 0.0F || savedLightmapY > 0.0F)) {
            int bx = Math.min(15, Math.max(0, Math.round(savedLightmapX / 16.0F)));
            int sy = Math.min(15, Math.max(0, Math.round(savedLightmapY / 16.0F)));
            effective = (sy << 20) | (bx << 4);
        }
        currentBrightness = effective;
        currentSkyLight = (effective >> 20) & 0xF;
        currentBlockLight = (effective >> 4) & 0xF;
        active = true;
    }

    public static void endArmorRender() {
        active = false;
        compilingBlocks = false;
        OpenGlHelper.setLightmapTextureCoords(OpenGlHelper.lightmapTexUnit, savedLightmapX, savedLightmapY);
    }

    public static boolean isActive() {
        return active;
    }

    public static boolean isCompilingBlocks() {
        return compilingBlocks;
    }

    public static int getSkyLight() {
        return currentSkyLight;
    }

    public static int getBlockLight() {
        return currentBlockLight;
    }

    public static int getCurrentBrightness() {
        return currentBrightness;
    }

    /**
     * 装備中ミニチュアをエンティティの現在輝度と同期して描画する。
     */
    public static void renderArmorMiniature(ItemStack item) {
        if (item == null || !item.hasTagCompound()) {
            return;
        }
        ArmorProp prop = ARMOR_PROP_CACHE.get(item);
        if (prop == null) {
            NGTObject ngto = ItemMiniature.getNGTObject(item.getTagCompound());
            if (ngto == null) {
                return;
            }
            prop = new ArmorProp(ngto, item);
            ARMOR_PROP_CACHE.put(item, prop);
        }

        float lightX = (float) (currentBrightness % 65536);
        float lightY = (float) (currentBrightness / 65536);
        OpenGlHelper.setLightmapTextureCoords(OpenGlHelper.lightmapTexUnit, lightX, lightY);

        GL11.glPushMatrix();
        GL11.glEnable(GL12.GL_RESCALE_NORMAL);

        GL11.glTranslatef(prop.offsetX, prop.offsetY, prop.offsetZ);
        GL11.glScalef(prop.scale, prop.scale, prop.scale);
        GL11.glTranslatef(-prop.corX, 0.0F, -prop.corZ);

        int pass = MinecraftForgeClient.getRenderPass();
        if (pass < 0 || pass > 1) {
            pass = 0;
        }

        NGTRenderer.renderTileEntities(prop.world, 0.0F, pass);
        NGTRenderer.renderEntities(prop.world, 0.0F, pass);
        renderArmorBlocks(prop, pass, lightX, lightY);

        GL11.glPopMatrix();

        // 後続スロットや本体装飾へ影響しないよう現在エンティティ輝度を維持
        OpenGlHelper.setLightmapTextureCoords(OpenGlHelper.lightmapTexUnit, lightX, lightY);
    }

    private static void renderArmorBlocks(ArmorProp prop, int pass, float lightX, float lightY) {
        GLHelper.disableLighting();
        GLHelper.setBrightness(currentBrightness);
        GL11.glColor4f(1.0F, 1.0F, 1.0F, 1.0F);
        // RenderBlocks は頂点法線を出力しないため、直前のエンティティ法線が残留して
        // シェーダー(gbuffers_entities)で逆光・下向き判定になり暗くなるのを防ぐ
        GL11.glNormal3f(0.0F, 1.0F, 0.0F);
        Minecraft mc = NGTUtilClient.getMinecraft();
        mc.getTextureManager().bindTexture(TextureMap.locationBlocksTexture);

        boolean needsCompile = !GLHelper.isValid(prop.glLists[pass])
                || prop.compiledBrightness[pass] != currentBrightness;
        if (needsCompile) {
            if (!GLHelper.isValid(prop.glLists[pass])) {
                prop.glLists[pass] = GLHelper.generateGLList();
            }
            // 小型ミニチュアの密集ブロック同士で AO が過剰に暗化するのを防ぐためコンパイル時のみ AO を無効化
            int prevAo = mc.gameSettings.ambientOcclusion;
            mc.gameSettings.ambientOcclusion = 0;
            compilingBlocks = true;
            try {
                GLHelper.startCompile(prop.glLists[pass]);
                NGTRenderer.renderNGTObject(prop.world, prop.ngto, false, prop.mode, pass);
                GLHelper.endCompile();
                prop.compiledBrightness[pass] = currentBrightness;
            } finally {
                compilingBlocks = false;
                mc.gameSettings.ambientOcclusion = prevAo;
            }
        }
        GLHelper.callList(prop.glLists[pass]);

        GL11.glColor4f(1.0F, 1.0F, 1.0F, 1.0F);
        GLHelper.enableLighting();
    }

    private static final class ArmorProp {
        final NGTObject ngto;
        final NGTWorld world;
        final float offsetX;
        final float offsetY;
        final float offsetZ;
        final float scale;
        final int mode;
        final float corX;
        final float corZ;
        final DisplayList[] glLists = new DisplayList[2];
        final int[] compiledBrightness = new int[] { Integer.MIN_VALUE, Integer.MIN_VALUE };

        ArmorProp(NGTObject ngto, ItemStack item) {
            this.ngto = ngto;
            this.world = new NGTWorld(NGTUtil.getClientWorld(), ngto);
            this.corX = (float) ngto.xSize * 0.5F;
            this.corZ = (float) ngto.zSize * 0.5F;
            NBTTagCompound nbt = item.getTagCompound();
            float[] fa = ItemMiniature.getOffset(nbt);
            this.offsetX = fa[0];
            this.offsetY = fa[1];
            this.offsetZ = fa[2];
            this.scale = ItemMiniature.getScale(nbt);
            this.mode = ItemMiniature.getMode(nbt).id;
        }
    }
}
