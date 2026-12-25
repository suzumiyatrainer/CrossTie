package net.suzumiya.crosstie.mixins.lwjgl3ify;

import java.lang.reflect.Method;

import org.lwjglx.opengl.Display;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** Supplies the Win32 HWND expected by White-Chat's IME from lwjgl3ify's SDL3 window. */
@Mixin(targets = "dev.whitejpn.chatime.WindowIme", remap = false)
public abstract class WhiteChatWindowHandleMixin {

    private static volatile boolean crosstie$sdlInitialized;
    private static Method crosstie$getWindowProperties;
    private static Method crosstie$getPointerProperty;

    @Shadow @Final private Method getWindow;

    @Redirect(
            method = "attach()Z",
            at = @At(
                    value = "INVOKE",
                    target = "Ljava/lang/reflect/Method;invoke(Ljava/lang/Object;[Ljava/lang/Object;)Ljava/lang/Object;"),
            remap = false)
    private Object crosstie$useSdlWindowHwnd(Method method, Object instance, Object[] arguments) throws Exception {
        if (method != getWindow) {
            return method.invoke(instance, arguments);
        }

        long window = Display.getWindow();
        if (window == 0L) {
            return Long.valueOf(0L);
        }
        // Resolve org.lwjgl.sdl.* via reflection so LwjglRedirectTransformer never remaps
        // direct bytecode references to non-existent org.lwjglx.sdl.* classes.
        crosstie$ensureSdlMethods();
        if (crosstie$getWindowProperties == null || crosstie$getPointerProperty == null) {
            return Long.valueOf(0L);
        }
        int properties = ((Integer) crosstie$getWindowProperties.invoke(null, Long.valueOf(window))).intValue();
        long hwnd = ((Long) crosstie$getPointerProperty.invoke(
                null, Integer.valueOf(properties), "SDL.window.win32.hwnd", Long.valueOf(0L))).longValue();
        return Long.valueOf(hwnd);
    }

    private static void crosstie$ensureSdlMethods() {
        if (crosstie$sdlInitialized) {
            return;
        }
        synchronized (WhiteChatWindowHandleMixin.class) {
            if (crosstie$sdlInitialized) {
                return;
            }
            try {
                Class<?> sdlVideo = Class.forName("org.lwjgl.sdl.SDLVideo");
                Class<?> sdlProperties = Class.forName("org.lwjgl.sdl.SDLProperties");
                crosstie$getWindowProperties = sdlVideo.getMethod("SDL_GetWindowProperties", long.class);
                crosstie$getPointerProperty = sdlProperties.getMethod(
                        "SDL_GetPointerProperty", int.class, CharSequence.class, long.class);
            } catch (Throwable ignored) {
                crosstie$getWindowProperties = null;
                crosstie$getPointerProperty = null;
            } finally {
                crosstie$sdlInitialized = true;
            }
        }
    }
}
