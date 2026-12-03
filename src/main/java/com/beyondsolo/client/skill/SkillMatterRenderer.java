package com.beyondsolo.client.skill;

import com.beyondsolo.skill.SkillMatterEntity;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.resources.ResourceLocation;

/** Draws what skills tear out of the ground ({@link SkillMatter}) from its anchor, in the entity pass. */
public class SkillMatterRenderer extends EntityRenderer<SkillMatterEntity> {
    public SkillMatterRenderer(EntityRendererProvider.Context context) {
        super(context);
        shadowRadius = 0;
    }

    @Override
    public boolean shouldRender(SkillMatterEntity entity, Frustum frustum, double x, double y, double z) {
        return SkillMatter.any();
    }

    @Override
    public void render(SkillMatterEntity entity, float yaw, float partial, PoseStack pose, MultiBufferSource buffers, int light) {
        // no name, no fire: only the pieces
        SkillMatter.render(entity, partial, pose, buffers);
    }

    @Override
    public ResourceLocation getTextureLocation(SkillMatterEntity entity) {
        return TextureAtlas.LOCATION_BLOCKS;
    }
}
