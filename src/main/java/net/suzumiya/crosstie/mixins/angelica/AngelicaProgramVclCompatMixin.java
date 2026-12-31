package net.suzumiya.crosstie.mixins.angelica;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import net.suzumiya.crosstie.compat.angelica.VariableColorLightAngelicaBridge;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Angelica 2.2.x+ ({@code Program#use()} が {@code bindManaged(getGlId())} 経由に変更された環境) で
 * VariableColorLight (BBCL) の {@code ShaderLightRegistry.onProgramBound(int)} を呼び出す互換 Mixin。
 *
 * <p>{@code ProgramImages#update()} の直後（{@code try} ブロック末尾、
 * {@code GLStateManager.resumeExitCapture(suspended)} の前）に注入することで、
 * プログラムバインドおよび Iris 標準 uniform 更新完了後かつ exitCapture 停止中に
 * 安全に BBCL の uniform をアップロードする。
 */
@SideOnly(Side.CLIENT)
@Mixin(targets = "net.coderbot.iris.gl.program.Program", remap = false)
public abstract class AngelicaProgramVclCompatMixin {

    @Shadow
    public abstract int getProgramId();

    @Inject(
            method = "use",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/coderbot/iris/gl/program/ProgramImages;update()V",
                    shift = At.Shift.AFTER
            ),
            remap = false,
            require = 0
    )
    private void crosstie$uploadVariableColorLightUniforms(CallbackInfo ci) {
        VariableColorLightAngelicaBridge.onProgramBound(this.getProgramId());
    }
}
