package net.suzumiya.crosstie.client;

import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import jp.ngt.mcte.editor.EntityEditor;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.entity.Render;
import net.minecraft.client.renderer.entity.RenderManager;
import net.minecraft.entity.EntityLivingBase;
import net.minecraftforge.client.event.RenderWorldLastEvent;
import net.minecraftforge.event.entity.EntityJoinWorldEvent;
import net.minecraftforge.event.world.WorldEvent;
import org.lwjgl.opengl.GL11;

import java.util.ArrayList;
import java.util.List;

/**
 * MCTE の {@link EntityEditor} 選択範囲オーバーレイを {@link RenderWorldLastEvent}
 * で描画するハンドラ。
 *
 * <p>
 * 通常パス (Pass 0 の Entity 描画フェーズ) で描画すると、後続の RTM TileEntity 等に
 * カラーバッファ上で上書きされて選択オーバーレイが消えるため、 全ブロック・Entity・TileEntity の描画完了後に
 * {@code glDepthMask(false)} で重畳描画する。
 * </p>
 */
@SideOnly(Side.CLIENT)
public final class McteEditorWorldLastRenderer {

    public static final McteEditorWorldLastRenderer INSTANCE = new McteEditorWorldLastRenderer();

    private static boolean renderingInWorldLast = false;
    private final List<EntityEditor> activeEditors = new ArrayList<EntityEditor>(4);

    private McteEditorWorldLastRenderer() {
    }

    public static boolean isRenderingInWorldLast() {
        return renderingInWorldLast;
    }

    @SubscribeEvent
    public void onEntityJoinWorld(EntityJoinWorldEvent event) {
        if (event.world != null && event.world.isRemote && event.entity instanceof EntityEditor) {
            EntityEditor editor = (EntityEditor) event.entity;
            if (!activeEditors.contains(editor)) {
                activeEditors.add(editor);
            }
        }
    }

    @SubscribeEvent
    public void onWorldUnload(WorldEvent.Unload event) {
        if (event.world != null && event.world.isRemote) {
            activeEditors.clear();
        }
    }

    @SubscribeEvent
    public void onRenderWorldLast(RenderWorldLastEvent event) {
        if (activeEditors.isEmpty()) {
            return;
        }
        Minecraft mc = Minecraft.getMinecraft();
        if (mc == null || mc.theWorld == null || mc.renderViewEntity == null) {
            return;
        }

        EntityLivingBase view = mc.renderViewEntity;
        float pt = event.partialTicks;
        double camX = view.lastTickPosX + (view.posX - view.lastTickPosX) * pt;
        double camY = view.lastTickPosY + (view.posY - view.lastTickPosY) * pt;
        double camZ = view.lastTickPosZ + (view.posZ - view.lastTickPosZ) * pt;

        for (int i = activeEditors.size() - 1; i >= 0; i--) {
            EntityEditor editor = activeEditors.get(i);
            if (editor == null || !editor.isEntityAlive() || editor.worldObj != mc.theWorld) {
                activeEditors.remove(i);
                continue;
            }
            Render renderer = RenderManager.instance.getEntityRenderObject(editor);
            if (renderer == null) {
                continue;
            }

            double ex = editor.lastTickPosX + (editor.posX - editor.lastTickPosX) * pt;
            double ey = editor.lastTickPosY + (editor.posY - editor.lastTickPosY) * pt;
            double ez = editor.lastTickPosZ + (editor.posZ - editor.lastTickPosZ) * pt;

            renderingInWorldLast = true;
            GL11.glPushAttrib(
                    GL11.GL_ENABLE_BIT | GL11.GL_COLOR_BUFFER_BIT | GL11.GL_DEPTH_BUFFER_BIT | GL11.GL_LIGHTING_BIT);
            try {
                renderer.doRender(editor, ex - camX, ey - camY, ez - camZ, 0.0F, pt);
            } finally {
                GL11.glPopAttrib();
                renderingInWorldLast = false;
            }
        }
    }
}
