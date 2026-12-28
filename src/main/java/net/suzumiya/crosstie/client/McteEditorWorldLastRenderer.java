package net.suzumiya.crosstie.client;

import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import jp.ngt.mcte.editor.EntityEditor;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.entity.Render;
import net.minecraft.client.renderer.entity.RenderManager;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLivingBase;
import net.minecraftforge.client.event.RenderWorldLastEvent;
import org.lwjgl.opengl.GL11;

import java.util.List;

/**
 * MCTE の {@link EntityEditor} 選択範囲オーバーレイを {@link RenderWorldLastEvent} で描画するハンドラ。
 *
 * <p>
 * 通常パス (Pass 0 の Entity 描画フェーズ) で描画すると、後続の RTM TileEntity 等に
 * カラーバッファ上で上書きされて選択オーバーレイが消えるため、
 * 全ブロック・Entity・TileEntity の描画完了後に {@code glDepthMask(false)} で重畳描画する。
 * </p>
 */
@SideOnly(Side.CLIENT)
public final class McteEditorWorldLastRenderer {

    public static final McteEditorWorldLastRenderer INSTANCE = new McteEditorWorldLastRenderer();

    private static boolean renderingInWorldLast = false;

    private McteEditorWorldLastRenderer() {
    }

    public static boolean isRenderingInWorldLast() {
        return renderingInWorldLast;
    }

    @SuppressWarnings("unchecked")
    @SubscribeEvent
    public void onRenderWorldLast(RenderWorldLastEvent event) {
        Minecraft mc = Minecraft.getMinecraft();
        if (mc == null || mc.theWorld == null || mc.renderViewEntity == null) {
            return;
        }

        List<Entity> entities = mc.theWorld.loadedEntityList;
        if (entities == null || entities.isEmpty()) {
            return;
        }

        EntityLivingBase view = mc.renderViewEntity;
        float pt = event.partialTicks;
        double camX = view.lastTickPosX + (view.posX - view.lastTickPosX) * pt;
        double camY = view.lastTickPosY + (view.posY - view.lastTickPosY) * pt;
        double camZ = view.lastTickPosZ + (view.posZ - view.lastTickPosZ) * pt;

        for (int i = 0, size = entities.size(); i < size; i++) {
            Entity entity = entities.get(i);
            if (!(entity instanceof EntityEditor) || !entity.isEntityAlive()) {
                continue;
            }
            EntityEditor editor = (EntityEditor) entity;
            Render renderer = RenderManager.instance.getEntityRenderObject(editor);
            if (renderer == null) {
                continue;
            }

            double ex = editor.lastTickPosX + (editor.posX - editor.lastTickPosX) * pt;
            double ey = editor.lastTickPosY + (editor.posY - editor.lastTickPosY) * pt;
            double ez = editor.lastTickPosZ + (editor.posZ - editor.lastTickPosZ) * pt;

            renderingInWorldLast = true;
            GL11.glPushAttrib(GL11.GL_ENABLE_BIT | GL11.GL_COLOR_BUFFER_BIT | GL11.GL_DEPTH_BUFFER_BIT
                    | GL11.GL_LIGHTING_BIT);
            try {
                renderer.doRender(editor, ex - camX, ey - camY, ez - camZ, 0.0F, pt);
            } finally {
                GL11.glPopAttrib();
                renderingInWorldLast = false;
            }
        }
    }
}
