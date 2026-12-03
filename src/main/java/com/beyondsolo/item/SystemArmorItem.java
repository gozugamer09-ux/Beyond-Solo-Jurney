package com.beyondsolo.item;

import com.beyondsolo.BeyondSolo;
import com.beyondsolo.system.PlayerClass;
import com.beyondsolo.system.Stat;
import net.minecraft.ChatFormatting;
import net.minecraft.core.Holder;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.EquipmentSlotGroup;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ArmorItem;
import net.minecraft.world.item.ArmorMaterial;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.Level;
import net.minecraft.world.item.component.ItemAttributeModifiers;

import java.util.List;
import java.util.Map;

/**
 * A piece of a System armor set: vanilla armor values plus element resistances, a weight that makes sprinting
 * more tiring, and a set bonus when all four pieces are worn (see {@link ArmorSets}).
 */
public class SystemArmorItem extends ArmorItem {
    private final ArmorSets.Set set;
    private final Map<Holder<Attribute>, Double> extras;
    private ItemAttributeModifiers modifiers;

    public SystemArmorItem(Holder<ArmorMaterial> material, Type type, ArmorSets.Set set, Map<Holder<Attribute>, Double> extras, Properties props) {
        super(material, type, props);
        this.set = set;
        this.extras = extras;
    }

    public ArmorSets.Set set() {
        return set;
    }

    @Override
    @SuppressWarnings("deprecation")
    public ItemAttributeModifiers getDefaultAttributeModifiers() {
        if (modifiers == null) {
            ItemAttributeModifiers base = super.getDefaultAttributeModifiers();
            ItemAttributeModifiers.Builder builder = ItemAttributeModifiers.builder();
            base.modifiers().forEach(e -> builder.add(e.attribute(), e.modifier(), e.slot()));
            EquipmentSlotGroup slot = EquipmentSlotGroup.bySlot(type.getSlot());
            extras.forEach((attribute, amount) -> builder.add(attribute, new AttributeModifier(
                    BeyondSolo.id("armor." + type.getName() + "." + attribute.unwrapKey().orElseThrow().location().getPath()),
                    amount, AttributeModifier.Operation.ADD_VALUE), slot));
            modifiers = builder.build();
        }
        return modifiers;
    }

    /** The set's own grade (a dropped piece can be higher, see the stack's grade component). */
    public ItemGrade grade() {
        return set.grade;
    }

    /**
     * System stat points a worn piece adds by its grade, common..monarch: a little help (+4 for a full epic set, +12 for
     * a divine one). With six accessories of the same grade, a whole kit stays under 3/10 of the points a hunter has at
     * the home level of the rank whose gates drop that grade, and under what climbing one rank gives (EquipGameTests).
     */
    private static final int[] POINTS = {1, 1, 1, 2, 2, 3, 3};

    /** The System stat points a worn piece of this grade adds. */
    public static int points(ItemGrade grade) {
        return POINTS[Math.min(grade.tier(), POINTS.length - 1)];
    }

    /** The System stat points this piece adds while worn (by the stack's grade: a dropped piece can be higher). */
    public int points(ItemStack stack) {
        return points(com.beyondsolo.item.arsenal.ArsenalTooltip.gradeOf(stack, grade()));
    }

    /** The stat its points go to: the one its set's class leans on most, VIT for a set made for anyone. */
    public Stat pointStat() {
        PlayerClass cls = set.playerClass;
        Stat best = Stat.VIT;
        if (cls == null) return best;
        for (Stat s : Stat.values()) if (cls.statWeight(s) > cls.statWeight(best)) best = s;
        return best;
    }

    /** True when this piece's points count for the wearer: a hunter it is made for who has the level it needs. */
    public boolean givesPoints(LivingEntity wearer) {
        return wearer instanceof Player p && ArmorSets.attuned(p, set) && ArmorSets.refusal(p, set) == null;
    }

    @Override
    public Component getName(ItemStack stack) {
        return com.beyondsolo.item.arsenal.ArsenalTooltip.gradedName(super.getName(stack), stack, grade());
    }

    /** Mythic and divine pieces shine; monarch armor doesn't, its own aura is its light (and the glint would hide it). */
    @Override
    public boolean isFoil(ItemStack stack) {
        ItemGrade g = com.beyondsolo.item.arsenal.ArsenalTooltip.gradeOf(stack, grade());
        if (g == ItemGrade.MONARCH) return false;
        return g.atLeast(ItemGrade.MYTHIC) || super.isFoil(stack);
    }

    /** Pieces a hunter is not ready for (too low a level, or a divine piece of another class) won't go on. */
    @Override
    public boolean canEquip(ItemStack stack, EquipmentSlot armorType, LivingEntity entity) {
        if (!super.canEquip(stack, armorType, entity)) return false;
        return !(entity instanceof Player p) || ArmorSets.refusal(p, set) == null;
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        Component why = ArmorSets.refusal(player, set);
        if (why != null) {
            if (!level.isClientSide) player.displayClientMessage(why.copy().withStyle(ChatFormatting.RED), true);
            return InteractionResultHolder.fail(player.getItemInHand(hand));
        }
        return super.use(level, player, hand);
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> lines, TooltipFlag flag) {
        ItemGrade g = com.beyondsolo.item.arsenal.ArsenalTooltip.gradeOf(stack, grade());
        lines.add(Component.literal("◆ ").append(g.displayName()).withStyle(s -> s.withColor(net.minecraft.network.chat.TextColor.fromRgb(g.color()))));
        // its System stat points, grey for a hunter they don't count for (the set's lines below say why)
        LivingEntity wearer = com.beyondsolo.gear.GearTooltip.clientWearer.get();
        boolean counts = wearer == null || givesPoints(wearer);
        lines.add(Component.literal(" ✦ ").append(Component.translatable("accessory.beyondsolo.stat_line", "+" + points(stack), pointStat().displayName()))
                .withStyle(s -> counts ? s.withColor(net.minecraft.network.chat.TextColor.fromRgb(com.beyondsolo.equip.AccessoryItem.STAT_COLOR)).withBold(true)
                        : s.withColor(ChatFormatting.DARK_GRAY)));
        com.beyondsolo.gear.GearTooltip.extras(stack, lines);
        com.beyondsolo.gear.GearTooltip.set(set, lines);
        if (set.weight > 0.09f) lines.add(Component.translatable("tooltip.beyondsolo.armor_weight").withStyle(ChatFormatting.DARK_GRAY));
    }
}
