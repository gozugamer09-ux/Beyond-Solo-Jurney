package com.beyondsolo.client.tower;

import com.beyondsolo.BeyondSolo;
import com.beyondsolo.client.gate.GateFx;
import com.beyondsolo.client.render.ModRenderTypes;
import com.beyondsolo.tower.BloodObeliskEntity;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.block.BlockRenderDispatcher;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

/**
 * A blood obelisk: built of blocks (a blackstone foot, a crying-obsidian spire narrowing as it rises, a cap) with its
 * heart, a block of redstone, turning over it in its own light. It shakes at every blow, and as it cracks its heart
 * shrinks and beats faster.
 */
public class BloodObeliskRenderer extends EntityRenderer<BloodObeliskEntity> {
    private static final ResourceLocation GLOW = BeyondSolo.id("textures/effect/glow.png");
    private static final BlockState FOOT = Blocks.POLISHED_BLACKSTONE.defaultBlockState();
    private static final BlockState BODY = Blocks.CRYING_OBSIDIAN.defaultBlockState();
    private static final BlockState CAP = Blocks.POLISHED_BLACKSTONE_BRICKS.defaultBlockState();
    private static final BlockState HEART = Blocks.REDSTONE_BLOCK.defaultBlockState();
    private static final int RED = 0xFF2E3F;

    private final BlockRenderDispatcher blocks;

    public BloodObeliskRenderer(EntityRendererProvider.Context context) {
        super(context);
        this.blocks = context.getBlockRenderDispatcher();
        this.shadowRadius = 0.75f;
    }

    @Override
    public void render(BloodObeliskEntity ob, float yaw, float partial, PoseStack pose, MultiBufferSource buffers, int light) {
        float time = ob.tickCount + partial;
        float cracked = 1 - ob.left();
        float shake = ob.hurtTime > 0 ? (ob.hurtTime - partial) / 10f * 0.07f : 0;
        pose.pushPose();
        if (shake > 0) pose.translate(Mth.sin(time * 3.1f) * shake, 0, Mth.cos(time * 2.7f) * shake);
        block(pose, buffers, FOOT, 1.3f, 0.45f, 0f, light);
        block(pose, buffers, BODY, 0.85f, 0.75f, 0.45f, light);
        block(pose, buffers, BODY, 0.8f, 0.75f, 1.2f, light);
        block(pose, buffers, BODY, 0.62f, 0.45f, 1.95f, light);
        block(pose, buffers, BODY, 0.52f, 0.45f, 2.4f, light);
        block(pose, buffers, CAP, 0.7f, 0.12f, 2.85f, light);

        // the heart, turning and bobbing over it: smaller as it cracks
        float s = 0.42f - 0.14f * cracked;
        float hy = 3.3f + 0.08f * Mth.sin(time * 0.12f);
        pose.pushPose();
        pose.translate(0, hy, 0);
        pose.mulPose(Axis.YP.rotationDegrees(time * (3f + 5f * cracked)));
        pose.mulPose(Axis.XP.rotationDegrees(45));
        pose.mulPose(Axis.ZP.rotationDegrees(35));
        pose.scale(s, s, s);
        pose.translate(-0.5f, -0.5f, -0.5f);
        blocks.renderSingleBlock(HEART, pose, buffers, LightTexture.FULL_BRIGHT, OverlayTexture.NO_OVERLAY);
        pose.popPose();

        // its light, beating faster as it cracks
        Camera camera = Minecraft.getInstance().gameRenderer.getMainCamera();
        float beat = 0.75f + 0.25f * Mth.sin(time * (0.15f + 0.35f * cracked));
        GateFx.dot(buffers.getBuffer(ModRenderTypes.lightTexture(GLOW)), pose, camera, 0, hy, 0, (0.9f + 0.5f * cracked) * beat, RED, 0.55f);
        GateFx.dot(buffers.getBuffer(ModRenderTypes.lightTexture(GLOW)), pose, camera, 0, 0.3f, 0, 1.4f, RED, 0.18f);
        pose.popPose();
        super.render(ob, yaw, partial, pose, buffers, light);
    }

    /** A block {@code w} wide and {@code h} high, its foot's middle {@code y} up. */
    private void block(PoseStack pose, MultiBufferSource buffers, BlockState state, float w, float h, float y, int light) {
        pose.pushPose();
        pose.translate(-w / 2f, y, -w / 2f);
        pose.scale(w, h, w);
        blocks.renderSingleBlock(state, pose, buffers, light, OverlayTexture.NO_OVERLAY);
        pose.popPose();
    }

    @Override
    public ResourceLocation getTextureLocation(BloodObeliskEntity ob) {
        return InventoryMenu.BLOCK_ATLAS;
    }
}
