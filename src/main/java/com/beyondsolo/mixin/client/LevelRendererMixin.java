package com.beyondsolo.mixin.client;

import com.beyondsolo.client.render.LateFx;
import com.beyondsolo.client.skill.SkillImpacts;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * A creature that hangs on a skill's blow is drawn at the moment it was struck (its ticks are held, see
 * {@link ClientLevelMixin}), shuddering along the line of the blow. And under a shader pack, skill effects are kept
 * from the start of the level to be drawn after the pack's last pass ({@link LateFx}).
 */
@Mixin(LevelRenderer.class)
public abstract class LevelRendererMixin {
    @Inject(method = "renderLevel", at = @At("HEAD"))
    private void beyondsolo$levelStart(CallbackInfo ci) {
        LateFx.levelStart();
    }

    @WrapMethod(method = "renderEntity")
    private void beyondsolo$skillHold(Entity entity, double camX, double camY, double camZ, float partialTick, PoseStack pose,
                                      MultiBufferSource buffers, Operation<Void> original) {
        if (!SkillImpacts.active()) {
            original.call(entity, camX, camY, camZ, partialTick, pose, buffers);
            return;
        }
        Vec3 shudder = SkillImpacts.shudder(entity);
        original.call(entity, camX - shudder.x, camY - shudder.y, camZ - shudder.z, SkillImpacts.partial(entity, partialTick), pose, buffers);
    }
}
