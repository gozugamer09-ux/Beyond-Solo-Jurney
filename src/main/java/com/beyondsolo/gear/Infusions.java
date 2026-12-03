package com.beyondsolo.gear;

import com.beyondsolo.BeyondSolo;
import com.beyondsolo.combat.ArsenalHits;
import com.beyondsolo.combat.DamageElement;
import com.beyondsolo.combat.ElementalHits;
import com.beyondsolo.combat.Statuses;
import com.beyondsolo.skill.SkillCombat;
import com.beyondsolo.skill.SkillElement;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import org.jetbrains.annotations.Nullable;

/**
 * Weapon element infusions: any class can carry an element on its weapon. An infused weapon's hits (and its bow's
 * arrows) strike with that element through the skill system's {@link SkillCombat#strike}: they leave the element on
 * the creature and set off element reactions with whatever it already carries (a water blade after a lightning
 * spell is a Surge). Each hit adds {@link #STRIKE} of its damage as element damage, more if it reacts. Fire, nature
 * and shadow also add a little burn, venom or crimson buildup.
 *
 * <p>A weapon can also be coated for a while: an affinity core right-clicked onto it in the inventory
 * ({@code crafting.MonsterCoreItem}) gives its hits the core's element for so many hits ({@link #coat}), over any
 * infusion it has. A bow's coat wears an arrow at a time.
 */
@EventBusSubscriber(modid = BeyondSolo.MOD_ID)
public final class Infusions {
    public static final String ARROW_TAG = "beyondsolo.infusion";
    /** Share of a hit added as element damage. */
    public static final float STRIKE = 0.15f;

    /** Hits of coat a core gives, by its rank E..S. */
    public static final int[] COAT_HITS = {30, 45, 60, 75, 90, 105};
    /** The most hits of one coat a weapon holds. */
    public static final int MAX_COAT = 200;

    /** A weapon's coat: its element and the hits it has left. */
    public record Coating(SkillElement element, int hits) {
        public static final Codec<Coating> CODEC = RecordCodecBuilder.create(i -> i.group(
                Codec.STRING.xmap(SkillElement::valueOf, SkillElement::name).fieldOf("element").forGetter(Coating::element),
                Codec.INT.fieldOf("hits").forGetter(Coating::hits)).apply(i, Coating::new));
        public static final StreamCodec<ByteBuf, Coating> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.idMapper(i -> SkillElement.values()[i], Enum::ordinal), Coating::element,
                ByteBufCodecs.VAR_INT, Coating::hits, Coating::new);
    }

    public static @Nullable SkillElement of(ItemStack stack) {
        return stack.get(GearModule.INFUSION.get());
    }

    public static @Nullable Coating coating(ItemStack stack) {
        return stack.get(GearModule.COATING.get());
    }

    /** The element a weapon's hits strike with: its coat while it lasts, else its infusion; null for neither. */
    public static @Nullable SkillElement striking(ItemStack stack) {
        Coating c = coating(stack);
        return c != null ? c.element() : of(stack);
    }

    /**
     * Coats a System weapon (melee or bow) with an element for so many hits: more of the same coat adds up to
     * {@link #MAX_COAT}, another element replaces it. False if it is not a weapon, or already holds all it can.
     */
    public static boolean coat(ItemStack weapon, SkillElement element, int hits) {
        GearKind kind = GearKind.of(weapon);
        if (kind == null || !kind.weapon() || element == SkillElement.PHYSICAL || hits <= 0) return false;
        Coating c = coating(weapon);
        int have = c != null && c.element() == element ? c.hits() : 0;
        if (have >= MAX_COAT) return false;
        weapon.set(GearModule.COATING.get(), new Coating(element, Math.min(MAX_COAT, have + hits)));
        return true;
    }

    /** One hit (or arrow) off a weapon's coat; the coat is gone with its last. */
    public static void wearCoat(ItemStack weapon) {
        Coating c = coating(weapon);
        if (c == null) return;
        if (c.hits() <= 1) weapon.remove(GearModule.COATING.get());
        else weapon.set(GearModule.COATING.get(), new Coating(c.element(), c.hits() - 1));
    }

    public static void set(ItemStack stack, @Nullable SkillElement element) {
        if (element == null || element == SkillElement.PHYSICAL) stack.remove(GearModule.INFUSION.get());
        else stack.set(GearModule.INFUSION.get(), element);
    }

    /**
     * Called when a System bow looses an arrow: the arrow carries the bow's coat or infusion. A coat wears an arrow at a
     * time, off the bow in the archer's hands (the arrow only holds a copy of it).
     */
    public static void tagArrow(AbstractArrow arrow, ItemStack bow, LivingEntity archer) {
        SkillElement e = striking(bow);
        if (e == null) return;
        arrow.getPersistentData().putString(ARROW_TAG, e.name());
        if (coating(bow) == null) return;
        for (ItemStack held : new ItemStack[]{archer.getMainHandItem(), archer.getOffhandItem()}) {
            if (held.is(bow.getItem()) && coating(held) != null) {
                wearCoat(held);
                return;
            }
        }
    }

    public static void copyTag(AbstractArrow from, AbstractArrow to) {
        if (from.getPersistentData().contains(ARROW_TAG)) to.getPersistentData().putString(ARROW_TAG, from.getPersistentData().getString(ARROW_TAG));
    }

    /** The element a weapon hit carries, or null. */
    static @Nullable SkillElement elementOf(DamageSource source) {
        if (source.is(DamageTypes.INDIRECT_MAGIC) || source.is(DamageTypes.MAGIC)) return null;
        Entity attacker = source.getEntity();
        Entity direct = source.getDirectEntity();
        if (!(attacker instanceof LivingEntity living)) return null;
        if (direct == attacker && !source.is(DamageTypeTags.IS_PROJECTILE)) {
            ItemStack held = living.getMainHandItem();
            return GearKind.of(held) == GearKind.MELEE ? striking(held) : null;
        }
        if (direct instanceof AbstractArrow arrow && arrow.getPersistentData().contains(ARROW_TAG)) {
            try {
                return SkillElement.valueOf(arrow.getPersistentData().getString(ARROW_TAG));
            } catch (IllegalArgumentException e) {
                return null;
            }
        }
        return null;
    }

    @SubscribeEvent
    static void afterHit(LivingDamageEvent.Post event) {
        LivingEntity target = event.getEntity();
        if (target.level().isClientSide || ArsenalHits.inProc() || event.getNewDamage() <= 0) return;
        DamageSource source = event.getSource();
        if (!(source.getEntity() instanceof ServerPlayer player) || player == target || !target.isAlive()) return;
        SkillElement element = elementOf(source);
        if (element == null) return;
        // a blow wears its blade's coat (an arrow wore its bow's when it was loosed)
        if (source.getDirectEntity() == player) wearCoat(player.getMainHandItem());
        strike(player, target, element, event.getNewDamage());
    }

    /** One infused hit's element part. Returns the element damage dealt. */
    public static float strike(ServerPlayer player, LivingEntity target, SkillElement element, float hit) {
        float extra = SkillCombat.strike(player, target, element, Math.max(0.5f, hit * STRIKE));
        if (target.isAlive()) ArsenalHits.magicHit(player, target, extra);
        DamageElement buildup = switch (element) {
            case FIRE -> DamageElement.FIRE;
            case NATURE -> DamageElement.POISON;
            case SHADOW -> DamageElement.CRIMSON;
            default -> null;
        };
        if (buildup != null && target.isAlive()) Statuses.apply(target, buildup, 8f * ElementalHits.power(player), player);
        return extra;
    }

    private Infusions() {}
}
