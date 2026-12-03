package net.suzumiya.crosstie.mixins.lwjgl3ify;

import java.lang.reflect.Method;

import org.lwjgl.sdl.SDLProperties;
import org.lwjgl.sdl.SDLVideo;
import org.lwjglx.opengl.Display;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** Supplies the Win32 HWND expected by White-Chat's IME from lwjgl3ify's SDL3 window. */
@Mixin(targets = "dev.whitejpn.chatime.WindowIme", remap = false)
public abstract class WhiteChatWindowHandleMixin {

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
        int properties = SDLVideo.SDL_GetWindowProperties(window);
        long hwnd = SDLProperties.SDL_GetPointerProperty(properties, "SDL.window.win32.hwnd", 0L);
        return Long.valueOf(hwnd);
    }
}
