package com.beyondsolo.client.equip;

import com.beyondsolo.BeyondSolo;
import com.beyondsolo.client.armor.ArmorModels;
import com.beyondsolo.equip.AccessoryItem;
import com.beyondsolo.equip.AccessoryKind;
import com.beyondsolo.equip.EquipModule;
import com.beyondsolo.equip.Relic;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.model.EntityModel;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.RenderLayerParent;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ElytraItem;
import net.minecraft.world.item.ItemStack;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;
import net.neoforged.neoforge.registries.DeferredItem;
import top.theillusivec4.curios.api.CuriosApi;
import top.theillusivec4.curios.api.SlotContext;
import top.theillusivec4.curios.api.client.CuriosRendererRegistry;
import top.theillusivec4.curios.api.client.ICurioRenderer;
import top.theillusivec4.curios.api.type.inventory.ICurioStacksHandler;

import java.util.HashMap;
import java.util.Map;

/**
 * Cloaks and gloves on the hunter (relics among them). Each is an armor model of its own ({@code models/armor/<item>.json} and its
 * {@code textures/models/armor/<item>_layer_1.png}, drawn by {@code tools/gen_cloaks_gloves.py} with the armor sets'
 * painter), loaded by {@link ArmorModels}: only its extra parts are drawn, posed like the body under it. A cloak swings
 * as the hunter moves, as Minecraft's own capes do, and hides the cape of the chestplate under it; none is drawn over
 * an elytra.
 */
@EventBusSubscriber(modid = BeyondSolo.MOD_ID, value = Dist.CLIENT)
public final class WornPieces {
    private static final String CAPE = "x_cape";
    private static final Map<String, ResourceLocation> TEXTURES = new HashMap<>();

    private WornPieces() {
    }

    static final ICurioRenderer RENDERER = new ICurioRenderer() {
        @Override
        @SuppressWarnings({"unchecked", "rawtypes"})
        public <T extends LivingEntity, M extends EntityModel<T>> void render(ItemStack stack, SlotContext slot, PoseStack pose,
                RenderLayerParent<T, M> parent, MultiBufferSource buffers, int light, float limbSwing, float limbSwingAmount,
                float partialTick, float ageInTicks, float netHeadYaw, float headPitch) {
            if (!(stack.getItem() instanceof AccessoryItem item) || !(parent.getModel() instanceof HumanoidModel body)) return;
            LivingEntity entity = slot.entity();
            String name = BuiltInRegistries.ITEM.getKey(item).getPath();
            HumanoidModel<LivingEntity> model = ArmorModels.model(name, false);
            if (model == null || entity == null) return;
            boolean cloak = item.kind() == AccessoryKind.CLOAK;
            if (cloak && entity.getItemBySlot(EquipmentSlot.CHEST).getItem() instanceof ElytraItem) return;
            body.copyPropertiesTo(model);
            // the vanilla boxes are there (the model is an armor model) but carry no paint: only the parts are drawn
            for (ModelPart part : new ModelPart[]{model.head, model.hat, model.body, model.rightArm, model.leftArm, model.rightLeg, model.leftLeg}) {
                part.skipDraw = true;
            }
            if (cloak && model.body.hasChild(CAPE)) swing(model.body.getChild(CAPE), entity, partialTick);
            ResourceLocation texture = TEXTURES.computeIfAbsent(name, n -> BeyondSolo.id("textures/models/armor/" + n + "_layer_1.png"));
            model.renderToBuffer(pose, buffers.getBuffer(RenderType.armorCutoutNoCull(texture)), light, OverlayTexture.NO_OVERLAY);
            if (stack.hasFoil()) model.renderToBuffer(pose, buffers.getBuffer(RenderType.armorEntityGlint()), light, OverlayTexture.NO_OVERLAY);
        }
    };

    /**
     * The cape hangs back from the shoulders and swings out behind as its wearer runs, falls and turns, as Minecraft's
     * capes do (CapeLayer's numbers). It is a part of the body, so it already leans with a crouch.
     */
    static void swing(ModelPart cape, LivingEntity entity, float partialTick) {
        float back = 6f, side = 0f;
        if (entity instanceof AbstractClientPlayer p) {
            double dx = Mth.lerp(partialTick, p.xCloakO, p.xCloak) - Mth.lerp(partialTick, p.xo, p.getX());
            double dy = Mth.lerp(partialTick, p.yCloakO, p.yCloak) - Mth.lerp(partialTick, p.yo, p.getY());
            double dz = Mth.lerp(partialTick, p.zCloakO, p.zCloak) - Mth.lerp(partialTick, p.zo, p.getZ());
            float yaw = Mth.rotLerp(partialTick, p.yBodyRotO, p.yBodyRot) * Mth.DEG_TO_RAD;
            double sin = Mth.sin(yaw), cos = -Mth.cos(yaw);
            float fall = Mth.clamp((float) dy * 10f, -6f, 32f);
            float behind = Mth.clamp((float) (dx * sin + dz * cos) * 100f, 0f, 150f);
            side = Mth.clamp((float) (dx * cos - dz * sin) * 100f, -20f, 20f);
            float bob = Mth.lerp(partialTick, p.oBob, p.bob);
            fall += Mth.sin(Mth.lerp(partialTick, p.walkDistO, p.walkDist) * 6f) * 32f * bob;
            back += behind / 2f + fall;
        }
        cape.xRot = back * Mth.DEG_TO_RAD;
        cape.zRot = side / 2f * Mth.DEG_TO_RAD;
    }

    /** Is a cloak drawn on this entity (worn or as a cosmetic, its render switch on)? */
    public static boolean showsCloak(LivingEntity entity) {
        return CuriosApi.getCuriosInventory(entity).flatMap(inv -> inv.getStacksHandler("back")).map(h -> {
            for (int i = 0; i < h.getSlots(); i++) if (shown(h, i).getItem() instanceof AccessoryItem a && a.kind() == AccessoryKind.CLOAK) return true;
            return false;
        }).orElse(false);
    }

    /** What Curios draws for a place: its cosmetic stack, or the worn one while its render switch is on. */
    private static ItemStack shown(ICurioStacksHandler h, int i) {
        ItemStack cosmetic = h.hasCosmetic() && i < h.getCosmeticStacks().getSlots() ? h.getCosmeticStacks().getStackInSlot(i) : ItemStack.EMPTY;
        if (!cosmetic.isEmpty()) return cosmetic;
        boolean on = i >= h.getRenders().size() || h.getRenders().get(i);
        return on ? h.getStacks().getStackInSlot(i) : ItemStack.EMPTY;
    }

    /** A chestplate's own cape (some sets wear one) stays hidden under a cloak. Called with the chestplate's model. */
    public static void chestplate(HumanoidModel<?> model, LivingEntity entity) {
        if (model.body.hasChild(CAPE)) model.body.getChild(CAPE).visible = !showsCloak(entity);
    }

    @SubscribeEvent
    static void setup(FMLClientSetupEvent event) {
        event.enqueueWork(() -> {
            for (AccessoryKind kind : new AccessoryKind[]{AccessoryKind.CLOAK, AccessoryKind.GLOVES}) {
                for (DeferredItem<AccessoryItem> item : EquipModule.ACCESSORIES.get(kind).values()) {
                    CuriosRendererRegistry.register(item.get(), () -> RENDERER);
                }
            }
            for (Relic relic : Relic.values()) {
                if (relic.kind.isArmor()) CuriosRendererRegistry.register(relic.item(), () -> RENDERER);
            }
        });
    }
}
