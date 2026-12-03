package com.beyondsolo.client.enemy;

import com.beyondsolo.BeyondSolo;
import com.beyondsolo.skill.PackWolf;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.resources.ResourceLocation;
import software.bernie.geckolib.animation.AnimationState;
import software.bernie.geckolib.model.GeoModel;
import software.bernie.geckolib.renderer.GeoEntityRenderer;
import software.bernie.geckolib.renderer.layer.AutoGlowingGeoLayer;

/**
 * A wolf of a wildcaller's pack: the gate hound's model and moves, in the pack's own tawny coat with the wildcaller's
 * green in its eyes and markings (tools/gen_pack_wolf.py), so it is never taken for one of the gate's hounds.
 */
public class PackWolfRenderer extends GeoEntityRenderer<PackWolf> {
    public PackWolfRenderer(EntityRendererProvider.Context context) {
        super(context, new Model());
        addRenderLayer(new AutoGlowingGeoLayer<>(this));
        this.shadowRadius = 0.45f;
    }

    @Override
    protected float getDeathMaxRotation(PackWolf wolf) {
        // it falls with the hound's own death
        return 0f;
    }

    static final class Model extends GeoModel<PackWolf> {
        private static final ResourceLocation MODEL = BeyondSolo.id("geo/entity/gloomfang.geo.json");
        private static final ResourceLocation ANIMATION = BeyondSolo.id("animations/entity/gloomfang.animation.json");
        private static final ResourceLocation TEXTURE = BeyondSolo.id("textures/entity/pack_wolf.png");

        @Override
        public ResourceLocation getModelResource(PackWolf wolf) {
            return MODEL;
        }

        @Override
        public ResourceLocation getTextureResource(PackWolf wolf) {
            return TEXTURE;
        }

        @Override
        public ResourceLocation getAnimationResource(PackWolf wolf) {
            return ANIMATION;
        }

        @Override
        public void setCustomAnimations(PackWolf wolf, long instanceId, AnimationState<PackWolf> state) {
            super.setCustomAnimations(wolf, instanceId, state);
            if (!wolf.isDeadOrDying()) EnemyModels.turnHead(this, state, 1f);
        }
    }
}
