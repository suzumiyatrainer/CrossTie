package net.suzumiya.crosstie.client.reload;

import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.InputEvent;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import jp.ngt.ngtlib.io.ScriptUtil;
import jp.ngt.ngtlib.renderer.model.TextureSet;
import jp.ngt.rtm.block.tileentity.TileEntityFlag;
import jp.ngt.rtm.block.tileentity.TileEntityMachineBase;
import jp.ngt.rtm.block.tileentity.TileEntityOrnament;
import jp.ngt.rtm.block.tileentity.TileEntityRailroadSign;
import jp.ngt.rtm.block.tileentity.TileEntitySignBoard;
import jp.ngt.rtm.electric.TileEntityConnectorBase;
import jp.ngt.rtm.electric.TileEntitySignal;
import jp.ngt.rtm.entity.EntityInstalledObject;
import jp.ngt.rtm.entity.train.parts.EntityCargoWithModel;
import jp.ngt.rtm.entity.vehicle.EntityVehicleBase;
import jp.ngt.rtm.modelpack.IModelSelector;
import jp.ngt.rtm.modelpack.ModelPackManager;
import jp.ngt.rtm.modelpack.cfg.ModelConfig;
import jp.ngt.rtm.modelpack.modelset.ModelSetBase;
import jp.ngt.rtm.modelpack.texture.ITextureHolder;
import jp.ngt.rtm.modelpack.texture.TextureProperty;
import jp.ngt.rtm.render.ModelObject;
import jp.ngt.rtm.render.PartsRenderer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.I18n;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.AxisAlignedBB;
import net.minecraft.util.ChatComponentText;
import net.minecraft.util.EnumChatFormatting;
import net.minecraft.util.MovingObjectPosition;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.Vec3;
import net.minecraft.world.World;
import net.suzumiya.crosstie.CrossTie;
import net.suzumiya.crosstie.CrossTieConfig;
import net.suzumiya.crosstie.client.CrossTieKeyBindings;
import net.suzumiya.crosstie.script.ScriptCrashReportWriter;
import net.suzumiya.crosstie.script.ScriptOriginMeta;
import org.lwjgl.input.Keyboard;

import javax.script.ScriptEngine;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Tier 1（旧 D-6）: ワールド内に居たまま視線先の 1 モデルの JS スクリプトおよびテクスチャのみを
 * 0.1〜0.5 秒で安全にホットリロードするクライアント専用ハンドラ。
 *
 * <p>JS 再コンパイル／初期化に失敗した場合は直前の正常状態へ自動ロールバックし、
 * クラッシュさせずに D-1 診断レポートを出力する。</p>
 */
@SideOnly(Side.CLIENT)
public final class SingleModelHotReloader {

    public static final SingleModelHotReloader INSTANCE = new SingleModelHotReloader();

    private static final int CHAT_LINE_ID = 777306;
    private static final double RAYCAST_RANGE = 24.0D;

    private SingleModelHotReloader() {
    }

    @SubscribeEvent
    public void onKeyInput(InputEvent.KeyInputEvent event) {
        if (!CrossTieConfig.enableSingleModelHotReload) {
            return;
        }
        if (CrossTieKeyBindings.hotReloadModelKey == null
                || CrossTieKeyBindings.hotReloadModelKey.getKeyCode() == Keyboard.KEY_NONE) {
            return;
        }
        if (!CrossTieKeyBindings.hotReloadModelKey.isPressed()) {
            return;
        }
        Minecraft mc = Minecraft.getMinecraft();
        if (mc == null || mc.theWorld == null || mc.renderViewEntity == null || mc.currentScreen != null) {
            return;
        }
        hotReloadLookedTarget(mc);
    }

    public static void hotReloadLookedTarget(Minecraft mc) {
        long startNs = System.nanoTime();
        Object target = raycastTarget(mc.theWorld, mc.renderViewEntity);
        if (target == null) {
            sendChat(EnumChatFormatting.YELLOW, I18n.format("crosstie.hotreload.no_target"));
            return;
        }

        // 1. 看板・旗・停止位置目標（テクスチャ単体）
        if (target instanceof ITextureHolder) {
            Object propObj = ((ITextureHolder<?>) target).getProperty();
            if (propObj instanceof TextureProperty) {
                TextureProperty prop = (TextureProperty) propObj;
                int reloaded = SmartTextureReloader.reloadResources(Collections.singletonList(prop.getTexture()));
                long ms = Math.max(1L, (System.nanoTime() - startNs) / 1_000_000L);
                String name = prop.displayName != null ? prop.displayName : prop.texture;
                sendChat(EnumChatFormatting.AQUA, I18n.format("crosstie.hotreload.done", name, 0, reloaded, ms));
                return;
            }
        }

        // 2. モデル系（IModelSelector）
        if (target instanceof IModelSelector) {
            ModelSetBase modelSet = ((IModelSelector) target).getModelSet();
            if (modelSet == null || modelSet.getConfig() == null) {
                sendChat(EnumChatFormatting.YELLOW, I18n.format("crosstie.hotreload.no_target"));
                return;
            }
            String modelName = modelSet.getConfig().getName();
            List<ModelObject> modelObjects = collectModelObjects(modelSet);
            Set<ResourceLocation> textures = new HashSet<>();
            for (int i = 0; i < modelObjects.size(); i++) {
                collectTextures(modelObjects.get(i), textures);
            }

            int reloadedTex = SmartTextureReloader.reloadResources(textures);
            int reloadedJs = 0;
            Throwable jsError = null;
            String failedScriptPath = null;

            List<String> rendererPaths = collectRendererPaths(modelSet.getConfig());
            if (!rendererPaths.isEmpty()) {
                ReloadCacheInvalidator.invalidateScripts(rendererPaths);
                for (int i = 0; i < modelObjects.size(); i++) {
                    ModelObject mo = modelObjects.get(i);
                    if (mo == null || mo.renderer == null || mo.renderer.getScript() == null) {
                        continue;
                    }
                    String scriptPath = (i < rendererPaths.size()) ? rendererPaths.get(i) : rendererPaths.get(0);
                    try {
                        reloadPartsRendererSafely(mo.renderer, modelSet, mo, scriptPath);
                        reloadedJs++;
                    } catch (Throwable t) {
                        jsError = t;
                        failedScriptPath = scriptPath;
                        break;
                    }
                }
            }

            long ms = Math.max(1L, (System.nanoTime() - startNs) / 1_000_000L);
            if (jsError != null) {
                CrossTie.LOGGER.warn("[HotReload] Failed to reload JS for {} ({}): {}",
                        modelName, failedScriptPath, jsError.getMessage());
                try {
                    ScriptOriginMeta meta = ScriptOriginMeta.forRtm(
                            failedScriptPath != null ? failedScriptPath : modelName,
                            modelName, null, 0);
                    ScriptCrashReportWriter.report(meta, "init", jsError, false);
                } catch (Throwable ignored) {
                }
                sendChat(EnumChatFormatting.RED,
                        I18n.format("crosstie.hotreload.js_failed", modelName, reloadedTex, ms));
            } else {
                sendChat(EnumChatFormatting.AQUA,
                        I18n.format("crosstie.hotreload.done", modelName, reloadedJs, reloadedTex, ms));
            }
            return;
        }

        sendChat(EnumChatFormatting.YELLOW, I18n.format("crosstie.hotreload.no_target"));
    }

    @SuppressWarnings({ "rawtypes", "unchecked" })
    private static void reloadPartsRendererSafely(PartsRenderer renderer, ModelSetBase modelSet,
            ModelObject modelObj, String scriptPath) throws Exception {
        // 旧状態をスナップショット（失敗時ロールバック用）
        ScriptEngine oldScript = renderer.getScript();
        List oldParts = cloneListField(renderer, "partsList");
        List oldTargets = cloneListField(renderer, "targetsList");
        Map oldDataMap = cloneMapField(renderer, "dataMap");

        try {
            String source = ModelPackManager.INSTANCE.getScript(scriptPath);
            ScriptEngine newEngine = ScriptUtil.doScript(source);
            clearListField(renderer, "partsList");
            clearListField(renderer, "targetsList");
            clearMapField(renderer, "dataMap");
            renderer.setScript(newEngine, ModelPackManager.INSTANCE.getResource(scriptPath));
            renderer.init(modelSet, modelObj);
        } catch (Throwable t) {
            // ロールバック: ワールドを壊さず直前の正常なレンダラーへ復帰
            renderer.setScript(oldScript, ModelPackManager.INSTANCE.getResource(scriptPath));
            restoreListField(renderer, "partsList", oldParts);
            restoreListField(renderer, "targetsList", oldTargets);
            restoreMapField(renderer, "dataMap", oldDataMap);
            if (t instanceof Exception) {
                throw (Exception) t;
            }
            throw new RuntimeException(t);
        }
    }

    private static List<ModelObject> collectModelObjects(ModelSetBase modelSet) {
        List<ModelObject> result = new ArrayList<>();
        Class<?> cls = modelSet.getClass();
        while (cls != null && cls != Object.class) {
            for (Field f : cls.getDeclaredFields()) {
                try {
                    f.setAccessible(true);
                    Object val = f.get(modelSet);
                    if (val instanceof ModelObject) {
                        result.add((ModelObject) val);
                    } else if (val instanceof ModelObject[]) {
                        for (ModelObject mo : (ModelObject[]) val) {
                            if (mo != null) {
                                result.add(mo);
                            }
                        }
                    }
                } catch (Throwable ignored) {
                }
            }
            cls = cls.getSuperclass();
        }
        return result;
    }

    private static void collectTextures(ModelObject mo, Set<ResourceLocation> out) {
        if (mo == null || mo.textures == null) {
            return;
        }
        for (TextureSet ts : mo.textures) {
            if (ts == null) {
                continue;
            }
            if (ts.material != null && ts.material.texture != null) {
                out.add(ts.material.texture);
            }
            if (ts.subTextures != null) {
                for (ResourceLocation sub : ts.subTextures) {
                    if (sub != null) {
                        out.add(sub);
                    }
                }
            }
        }
    }

    private static List<String> collectRendererPaths(ModelConfig cfg) {
        List<String> paths = new ArrayList<>();
        if (cfg == null) {
            return paths;
        }
        Class<?> cls = cfg.getClass();
        while (cls != null && cls != Object.class) {
            for (Field f : cls.getDeclaredFields()) {
                try {
                    f.setAccessible(true);
                    Object val = f.get(cfg);
                    if (val instanceof ModelConfig.ModelSource) {
                        String rp = ((ModelConfig.ModelSource) val).rendererPath;
                        if (rp != null && !rp.isEmpty() && !paths.contains(rp)) {
                            paths.add(rp);
                        }
                    } else if (val instanceof ModelConfig.ModelSource[]) {
                        for (ModelConfig.ModelSource ms : (ModelConfig.ModelSource[]) val) {
                            if (ms != null && ms.rendererPath != null && !ms.rendererPath.isEmpty()
                                    && !paths.contains(ms.rendererPath)) {
                                paths.add(ms.rendererPath);
                            }
                        }
                    }
                } catch (Throwable ignored) {
                }
            }
            cls = cls.getSuperclass();
        }
        return paths;
    }

    @SuppressWarnings("unchecked")
    private static Object raycastTarget(World world, EntityLivingBase viewer) {
        Vec3 eye = viewer.getPosition(1.0F);
        Vec3 look = viewer.getLook(1.0F);
        Vec3 end = eye.addVector(look.xCoord * RAYCAST_RANGE, look.yCoord * RAYCAST_RANGE, look.zCoord * RAYCAST_RANGE);

        MovingObjectPosition blockHit = world.rayTraceBlocks(
                Vec3.createVectorHelper(eye.xCoord, eye.yCoord, eye.zCoord),
                Vec3.createVectorHelper(end.xCoord, end.yCoord, end.zCoord),
                false);
        double bestDistSq = RAYCAST_RANGE * RAYCAST_RANGE;
        if (blockHit != null && blockHit.hitVec != null) {
            bestDistSq = eye.squareDistanceTo(blockHit.hitVec);
        }

        Entity bestEntity = null;
        AxisAlignedBB searchBox = viewer.boundingBox
                .addCoord(look.xCoord * RAYCAST_RANGE, look.yCoord * RAYCAST_RANGE, look.zCoord * RAYCAST_RANGE)
                .expand(1.0D, 1.0D, 1.0D);
        List<Entity> entities = world.getEntitiesWithinAABBExcludingEntity(viewer, searchBox);
        for (int i = 0; i < entities.size(); i++) {
            Entity e = entities.get(i);
            if (e.isDead || e.boundingBox == null) {
                continue;
            }
            if (!(e instanceof EntityVehicleBase || e instanceof EntityInstalledObject
                    || e instanceof EntityCargoWithModel)) {
                continue;
            }
            MovingObjectPosition mop = e.boundingBox.expand(0.25D, 0.25D, 0.25D).calculateIntercept(eye, end);
            if (mop != null && mop.hitVec != null) {
                double dSq = eye.squareDistanceTo(mop.hitVec);
                if (dSq < bestDistSq) {
                    bestDistSq = dSq;
                    bestEntity = e;
                }
            }
        }
        if (bestEntity != null) {
            return bestEntity;
        }
        if (blockHit != null && blockHit.typeOfHit == MovingObjectPosition.MovingObjectType.BLOCK) {
            TileEntity te = world.getTileEntity(blockHit.blockX, blockHit.blockY, blockHit.blockZ);
            if (te instanceof TileEntitySignBoard || te instanceof TileEntityFlag
                    || te instanceof TileEntityRailroadSign || te instanceof TileEntityMachineBase
                    || te instanceof TileEntityOrnament || te instanceof TileEntitySignal
                    || te instanceof TileEntityConnectorBase) {
                return te;
            }
        }
        return null;
    }

    private static void sendChat(EnumChatFormatting color, String message) {
        Minecraft mc = Minecraft.getMinecraft();
        if (mc != null && mc.ingameGUI != null && mc.ingameGUI.getChatGUI() != null) {
            String full = EnumChatFormatting.DARK_AQUA + "[CrossTie] " + color + message;
            mc.ingameGUI.getChatGUI().printChatMessageWithOptionalDeletion(
                    new ChatComponentText(full), CHAT_LINE_ID);
        }
    }

    @SuppressWarnings({ "rawtypes", "unchecked" })
    private static List cloneListField(Object target, String name) {
        Field f = findField(target.getClass(), name);
        if (f != null) {
            try {
                Object v = f.get(target);
                if (v instanceof List) {
                    return new ArrayList((List) v);
                }
            } catch (Throwable ignored) {
            }
        }
        return new ArrayList();
    }

    @SuppressWarnings({ "rawtypes", "unchecked" })
    private static Map cloneMapField(Object target, String name) {
        Field f = findField(target.getClass(), name);
        if (f != null) {
            try {
                Object v = f.get(target);
                if (v instanceof Map) {
                    return new HashMap((Map) v);
                }
            } catch (Throwable ignored) {
            }
        }
        return new HashMap();
    }

    private static void clearListField(Object target, String name) {
        Field f = findField(target.getClass(), name);
        if (f != null) {
            try {
                Object v = f.get(target);
                if (v instanceof List) {
                    ((List<?>) v).clear();
                }
            } catch (Throwable ignored) {
            }
        }
    }

    private static void clearMapField(Object target, String name) {
        Field f = findField(target.getClass(), name);
        if (f != null) {
            try {
                Object v = f.get(target);
                if (v instanceof Map) {
                    ((Map<?, ?>) v).clear();
                }
            } catch (Throwable ignored) {
            }
        }
    }

    @SuppressWarnings({ "rawtypes", "unchecked" })
    private static void restoreListField(Object target, String name, List backup) {
        Field f = findField(target.getClass(), name);
        if (f != null) {
            try {
                Object v = f.get(target);
                if (v instanceof List) {
                    ((List) v).clear();
                    ((List) v).addAll(backup);
                }
            } catch (Throwable ignored) {
            }
        }
    }

    @SuppressWarnings({ "rawtypes", "unchecked" })
    private static void restoreMapField(Object target, String name, Map backup) {
        Field f = findField(target.getClass(), name);
        if (f != null) {
            try {
                Object v = f.get(target);
                if (v instanceof Map) {
                    ((Map) v).clear();
                    ((Map) v).putAll(backup);
                }
            } catch (Throwable ignored) {
            }
        }
    }

    private static Field findField(Class<?> cls, String name) {
        Class<?> c = cls;
        while (c != null && c != Object.class) {
            try {
                Field f = c.getDeclaredField(name);
                f.setAccessible(true);
                return f;
            } catch (NoSuchFieldException ignored) {
                c = c.getSuperclass();
            }
        }
        return null;
    }
}
