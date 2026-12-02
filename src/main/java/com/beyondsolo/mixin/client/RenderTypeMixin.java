package com.beyondsolo.mixin.client;

import com.beyondsolo.client.render.LateFx;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.vertex.MeshData;
import net.minecraft.client.renderer.RenderType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Under a shader pack the mod's effect types are kept back and drawn after the pack's last pass (see {@link LateFx}).
 * Both the level's own batches and Iris's batched entity buffers draw a batch through here.
 */
@Mixin(RenderType.class)
public abstract class RenderTypeMixin {
    @WrapOperation(method = "draw", at = @At(value = "INVOKE",
            target = "Lcom/mojang/blaze3d/vertex/BufferUploader;drawWithShader(Lcom/mojang/blaze3d/vertex/MeshData;)V"))
    private void beyondsolo$late(MeshData mesh, Operation<Void> original) {
        if (!LateFx.capture(mesh)) original.call(mesh);
    }
}
