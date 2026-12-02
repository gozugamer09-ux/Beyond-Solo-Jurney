package com.beyondsolo.client.render;

import com.beyondsolo.BeyondSolo;
import com.mojang.blaze3d.shaders.FogShape;
import com.mojang.blaze3d.systems.RenderSystem;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ViewportEvent;

/**
 * The mod's own fog (a gate dungeon's, the Penalty Zone's, the Citadel's, the Depths', a red gate's storm, a domain's)
 * is part of how those places look. Distant Horizons turns vanilla fog off by pushing it out to 10^19 blocks at the
 * very end of {@code FogRenderer.setupFog}, after the fog event, so with it installed that fog was gone. A fog handler
 * of the mod calls {@link #claim} as it sets the fog, and the values the event ends with are put back after Distant
 * Horizons ({@code FogRendererMixin}). Fog the mod leaves alone stays as Distant Horizons wants it.
 */
@EventBusSubscriber(modid = BeyondSolo.MOD_ID, value = Dist.CLIENT)
public final class ModFog {
    private static boolean claimed, held;
    private static float near, far;
    private static FogShape shape = FogShape.SPHERE;

    /** Called by a handler of the mod that sets the fog (and cancels the event so it applies). */
    public static void claim() {
        claimed = true;
    }

    @SubscribeEvent(priority = EventPriority.LOWEST, receiveCanceled = true)
    static void settle(ViewportEvent.RenderFog event) {
        held = claimed && event.isCanceled();
        claimed = false;
        if (!held) return;
        near = event.getNearPlaneDistance();
        far = event.getFarPlaneDistance();
        shape = event.getFogShape();
    }

    /** Called at the end of {@code FogRenderer.setupFog}, after any other mod's change: the mod's fog stands. */
    public static void reapply() {
        if (!held) return;
        held = false;
        RenderSystem.setShaderFogStart(near);
        RenderSystem.setShaderFogEnd(far);
        RenderSystem.setShaderFogShape(shape);
    }

    private ModFog() {}
}
