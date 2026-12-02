package com.beyondsolo.mixin.client;

import com.beyondsolo.client.render.ModFog;
import net.minecraft.client.renderer.FogRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Puts the mod's own fog back at the end of fog setup ({@link ModFog}). The high priority applies this after other
 * mods' changes at the same spot (Distant Horizons', which turns all fog off), so it runs after them.
 */
@Mixin(value = FogRenderer.class, priority = 1500)
public abstract class FogRendererMixin {
    @Inject(method = "setupFog", at = @At("RETURN"))
    private static void beyondsolo$keepModFog(CallbackInfo ci) {
        ModFog.reapply();
    }
}
