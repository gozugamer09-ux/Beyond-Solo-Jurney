package com.beyondsolo.equip;

import com.beyondsolo.BeyondSolo;
import com.beyondsolo.gear.BonusStats;
import com.beyondsolo.gear.GearModule;
import com.beyondsolo.gear.GearTooltip;
import com.beyondsolo.item.ItemGrade;
import com.beyondsolo.item.arsenal.ArsenalTooltip;
import com.beyondsolo.system.Stat;
import com.beyondsolo.system.SystemAPI;
import com.google.common.collect.HashMultimap;
import com.google.common.collect.Multimap;
import net.minecraft.ChatFormatting;
import net.minecraft.core.Holder;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.TextColor;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;
import top.theillusivec4.curios.api.SlotContext;
import top.theillusivec4.curios.api.type.capability.ICurio;
import top.theillusivec4.curios.api.type.capability.ICurioItem;

import java.util.List;

/**
 * A piece worn in a Curios slot (on the GEAR page, or by using it). Jewelry (necklaces, earrings, rings, bracelets)
 * adds the System stat points it rolled to the hunter's own ({@link AccessoryStatsSync}); cloaks and gloves add armor
 * points instead ({@link AccessoryKind#armor}); all add their extra stats as attributes. Each grade needs a level to be
 * worn ({@link AccessoryRolls#requiredLevel}). A piece that was never rolled (from a command or the creative menu)
 * rolls itself the first time it sits in an inventory.
 */
public class AccessoryItem extends Item implements ICurioItem {
    public static final int STAT_COLOR = 0xFFD98C;

    private final AccessoryKind kind;
    private final ItemGrade grade;

    public AccessoryItem(AccessoryKind kind, ItemGrade grade, Properties properties) {
        super(properties.stacksTo(1));
        this.kind = kind;
        this.grade = grade;
    }

    public AccessoryKind kind() {
        return kind;
    }

    public ItemGrade grade() {
        return grade;
    }

    public int requiredLevel() {
        return AccessoryRolls.requiredLevel(grade);
    }

    public static AccessoryStats stats(ItemStack stack) {
        AccessoryStats s = stack.get(EquipModule.ACCESSORY_STATS.get());
        return s == null ? AccessoryStats.NONE : s;
    }

    /** Has it rolled its stats (armor pieces roll no stat points, so the component being there is what counts)? */
    public static boolean rolled(ItemStack stack) {
        return stack.has(EquipModule.ACCESSORY_STATS.get());
    }

    /** Can this entity wear it now? Creative players always can; the System's level gate holds for everyone else. */
    public boolean wearableBy(LivingEntity entity) {
        if (!(entity instanceof Player p) || p.isCreative()) return true;
        return SystemAPI.get(p).level() >= requiredLevel();
    }

    // ------------------------------------------------------------------ name and tooltip

    /** "Azure Ring of Vigor": the grade's colour, and the main stat it rolled (a relic keeps its own name). */
    @Override
    public Component getName(ItemStack stack) {
        Component base = super.getName(stack);
        Stat main = stats(stack).main();
        Component named = main == null || fixedMain() != null ? base
                : Component.translatable("accessory.beyondsolo.named", base, Component.translatable("accessory.beyondsolo.affix." + main.key()));
        return ArsenalTooltip.gradedName(named, stack, grade);
    }

    /** The main stat this piece always rolls, or null for any (relics have one of their own). */
    protected @Nullable Stat fixedMain() {
        return null;
    }

    /** The tooltip's first line: "Divine Amulet". */
    protected Component headLine(ItemGrade g) {
        return Component.translatable("tooltip.beyondsolo.grade_kind", g.displayName(), kind.displayName());
    }

    /** Lines a piece adds under its stats (a relic's power). */
    protected void power(ItemStack stack, List<Component> lines) {
    }

    @Override
    public boolean isFoil(ItemStack stack) {
        return ArsenalTooltip.gradeOf(stack, grade).atLeast(ItemGrade.MYTHIC) || super.isFoil(stack);
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> lines, TooltipFlag flag) {
        ItemGrade g = ArsenalTooltip.gradeOf(stack, grade);
        lines.add(Component.literal("◆ ").append(headLine(g)).withStyle(s -> s.withColor(TextColor.fromRgb(g.color()))));
        AccessoryStats stats = stats(stack);
        if (!rolled(stack)) {
            lines.add(Component.translatable("accessory.beyondsolo.unrolled").withStyle(ChatFormatting.DARK_GRAY, ChatFormatting.ITALIC));
        }
        if (kind.isArmor()) {
            lines.add(Component.literal(" ✦ ").append(Component.translatable("accessory.beyondsolo.stat_line", "+" + kind.armor(g),
                    Component.translatable(Attributes.ARMOR.value().getDescriptionId()))).withStyle(s -> s.withColor(TextColor.fromRgb(STAT_COLOR)).withBold(true)));
        }
        for (AccessoryStats.Points p : stats.points()) {
            lines.add(Component.literal(" ✦ ").append(Component.translatable("accessory.beyondsolo.stat_line", "+" + p.amount(), p.stat().displayName()))
                    .withStyle(s -> s.withColor(TextColor.fromRgb(STAT_COLOR)).withBold(true)));
        }
        GearTooltip.extras(stack, lines);
        power(stack, lines);
        LivingEntity wearer = GearTooltip.clientWearer.get();
        boolean ready = wearer == null || wearableBy(wearer);
        if (requiredLevel() > 1) {
            lines.add(Component.translatable("accessory.beyondsolo.level", requiredLevel()).withStyle(ready ? ChatFormatting.GRAY : ChatFormatting.RED));
        }
        lines.add(Component.translatable("accessory.beyondsolo.worn", kind.slotName()).withStyle(ChatFormatting.DARK_GRAY));
    }

    // ------------------------------------------------------------------ rolls

    @Override
    public void inventoryTick(ItemStack stack, Level level, Entity entity, int slot, boolean selected) {
        if (!level.isClientSide && !rolled(stack)) AccessoryRolls.roll(stack, fixedMain(), level.random);
    }

    // ------------------------------------------------------------------ Curios

    @Override
    public void curioTick(SlotContext slotContext, ItemStack stack) {
        LivingEntity e = slotContext.entity();
        if (e != null && !e.level().isClientSide && !rolled(stack)) AccessoryRolls.roll(stack, fixedMain(), e.level().random);
    }

    @Override
    public boolean canEquip(SlotContext slotContext, ItemStack stack) {
        LivingEntity e = slotContext.entity();
        return e == null || wearableBy(e);
    }

    @Override
    public boolean canEquipFromUse(SlotContext slotContext, ItemStack stack) {
        return true;
    }

    @Override
    public ICurio.SoundInfo getEquipSound(SlotContext slotContext, ItemStack stack) {
        return switch (kind.slot) {
            case "back" -> new ICurio.SoundInfo(SoundEvents.ARMOR_EQUIP_LEATHER.value(), 1.0f, 0.85f);
            case "hands" -> new ICurio.SoundInfo(SoundEvents.ARMOR_EQUIP_LEATHER.value(), 1.0f, 1.25f);
            case "earring" -> new ICurio.SoundInfo(SoundEvents.ARMOR_EQUIP_CHAIN.value(), 0.9f, 1.6f);
            case "ring" -> new ICurio.SoundInfo(SoundEvents.ARMOR_EQUIP_CHAIN.value(), 0.9f, 1.4f);
            case "bracelet" -> new ICurio.SoundInfo(SoundEvents.ARMOR_EQUIP_CHAIN.value(), 0.9f, 1.15f);
            default -> new ICurio.SoundInfo(SoundEvents.ARMOR_EQUIP_CHAIN.value(), 0.9f, 1.0f);
        };
    }

    /** The extra stats (and a cloak's or gloves' armor), while worn. The System stat points are added on their own (see {@link AccessoryStatsSync}). */
    @Override
    public Multimap<Holder<Attribute>, AttributeModifier> getAttributeModifiers(SlotContext slotContext, ResourceLocation id, ItemStack stack) {
        Multimap<Holder<Attribute>, AttributeModifier> out = HashMultimap.create();
        LivingEntity e = slotContext.entity();
        if (e != null && !wearableBy(e)) return out;
        if (kind.isArmor()) {
            out.put(Attributes.ARMOR, new AttributeModifier(ResourceLocation.fromNamespaceAndPath(BeyondSolo.MOD_ID,
                    "accessory/" + id.getNamespace() + "/" + id.getPath().replace(':', '/') + "/armor"),
                    kind.armor(ArsenalTooltip.gradeOf(stack, grade)), AttributeModifier.Operation.ADD_VALUE));
        }
        BonusStats extras = stack.get(GearModule.BONUS_STATS.get());
        if (extras == null) return out;
        int i = 0;
        for (BonusStats.Roll r : extras.rolls()) {
            ResourceLocation key = ResourceLocation.fromNamespaceAndPath(BeyondSolo.MOD_ID,
                    "accessory/" + id.getNamespace() + "/" + id.getPath().replace(':', '/') + "/" + r.stat().id() + "_" + i++);
            out.put(r.stat().attribute(), new AttributeModifier(key, r.stat().amount(r.value()), r.stat().operation));
        }
        return out;
    }

    /** The tooltip already lists the extras in the System's style; Curios' own attribute lines would repeat them. */
    @Override
    public List<Component> getAttributesTooltip(List<Component> tooltips, TooltipContext context, ItemStack stack) {
        return List.of();
    }

    /** And it says where it is worn ("Worn as a ring"), so Curios' slot line would repeat that too. */
    @Override
    public List<Component> getSlotsTooltip(List<Component> tooltips, TooltipContext context, ItemStack stack) {
        return List.of();
    }
}
