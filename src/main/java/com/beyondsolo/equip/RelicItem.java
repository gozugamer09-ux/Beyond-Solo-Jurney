package com.beyondsolo.equip;

import com.beyondsolo.BeyondSolo;
import com.beyondsolo.combat.ModAttributes;
import com.beyondsolo.gear.GearTooltip;
import com.beyondsolo.item.ItemGrade;
import com.beyondsolo.system.Stat;
import com.google.common.collect.Multimap;
import net.minecraft.ChatFormatting;
import net.minecraft.core.Holder;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.TextColor;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;
import top.theillusivec4.curios.api.SlotContext;

import java.util.List;

/**
 * A relic ({@link Relic}): an accessory of its design and grade with a name of its own, a main stat that never
 * changes, and a power, which its tooltip spells out under the stats.
 */
public class RelicItem extends AccessoryItem {
    private final Relic relic;

    public RelicItem(Relic relic, Properties properties) {
        super(relic.kind, relic.grade, properties);
        this.relic = relic;
    }

    public Relic relic() {
        return relic;
    }

    @Override
    protected @Nullable Stat fixedMain() {
        return relic.main;
    }

    @Override
    protected Component headLine(ItemGrade g) {
        return Component.translatable("accessory.beyondsolo.relic_kind", g.displayName(), kind().displayName());
    }

    @Override
    protected void power(ItemStack stack, List<Component> lines) {
        String key = relic.langKey();
        lines.add(Component.literal(" ✪ ").append(relic.powerName()).withStyle(s -> s.withColor(TextColor.fromRgb(relic.color)).withBold(true)));
        if (relic.regalia()) {
            LivingEntity wearer = GearTooltip.clientWearer.get();
            int n = wearer == null ? 0 : Relic.regalia(Relic.worn(wearer));
            lines.add(Component.literal("   ").append(Component.translatable("relic.beyondsolo.crimson_king.set", n))
                    .withStyle(ChatFormatting.GRAY));
            lines.add(Component.literal("   ").append(Component.translatable("relic.beyondsolo.crimson_king.two"))
                    .withStyle(n >= 2 ? ChatFormatting.WHITE : ChatFormatting.DARK_GRAY));
            lines.add(Component.literal("   ").append(Component.translatable("relic.beyondsolo.crimson_king.three"))
                    .withStyle(n >= 3 ? ChatFormatting.WHITE : ChatFormatting.DARK_GRAY));
        } else {
            lines.add(Component.literal("   ").append(Component.translatable(key + ".desc")).withStyle(ChatFormatting.GRAY));
        }
        lines.add(Component.literal("   ").append(Component.translatable(key + ".lore")).withStyle(ChatFormatting.DARK_GRAY, ChatFormatting.ITALIC));
    }

    /** The Serpent Saint's cuff adds its resistances as attributes (as high as any resistance goes). */
    @Override
    public Multimap<Holder<Attribute>, AttributeModifier> getAttributeModifiers(SlotContext slotContext, ResourceLocation id, ItemStack stack) {
        Multimap<Holder<Attribute>, AttributeModifier> out = super.getAttributeModifiers(slotContext, id, stack);
        LivingEntity e = slotContext.entity();
        if (relic == Relic.SERPENT_SAINT_CUFF && (e == null || wearableBy(e))) {
            String base = "accessory/" + id.getNamespace() + "/" + id.getPath().replace(':', '/') + "/purity_";
            out.put(ModAttributes.POISON_RESISTANCE, new AttributeModifier(ResourceLocation.fromNamespaceAndPath(BeyondSolo.MOD_ID, base + "poison"),
                    RelicPowers.PURITY, AttributeModifier.Operation.ADD_VALUE));
            out.put(ModAttributes.BLOOD_RESISTANCE, new AttributeModifier(ResourceLocation.fromNamespaceAndPath(BeyondSolo.MOD_ID, base + "blood"),
                    RelicPowers.PURITY, AttributeModifier.Operation.ADD_VALUE));
        }
        return out;
    }
}
