package com.beyondsolo.equip;

import com.beyondsolo.gear.BonusStat;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Locale;

/**
 * The four kinds of accessory and the Curios slot each is worn in: one necklace, two earrings, two rings and one
 * bracelet (slot sizes in {@code data/beyondsolo/curios/slots}). Any kind can carry any of the five stats; what sets
 * them apart is the extra stats each can roll.
 *
 * @param slot   the Curios slot identifier (also the item tag {@code curios:<slot>})
 * @param word   the item id's word for the kind ({@code azure_pendant})
 * @param weight how often a dropped accessory is this kind (rings and earrings come in pairs, so they drop more)
 * @param extras the extra stats this kind can roll
 */
public enum AccessoryKind {
    /** The heart and the mind: health, skills and resistances. */
    NECKLACE("necklace", "pendant", 2, List.of(BonusStat.MAX_HEALTH, BonusStat.SPELL_POWER, BonusStat.ELEMENTAL_POWER, BonusStat.STAMINA,
            BonusStat.FIRE_RES, BonusStat.POISON_RES, BonusStat.CRIMSON_RES, BonusStat.BLOOD_RES)),
    /** The senses: the critical eye, the dodge, the bow. */
    EARRING("earring", "earring", 3, List.of(BonusStat.CRIT_CHANCE, BonusStat.DODGE, BonusStat.ARROW_DAMAGE, BonusStat.DRAW_SPEED,
            BonusStat.ELEMENTAL_POWER)),
    /** The blow: damage, the critical's weight, armor pierce and skills. */
    RING("ring", "ring", 3, List.of(BonusStat.DAMAGE, BonusStat.CRIT_DAMAGE, BonusStat.CRIT_CHANCE, BonusStat.ARMOR_PIERCE,
            BonusStat.SPELL_POWER)),
    /** The body in motion: speed of hand and foot, guard and stamina. */
    BRACELET("bracelet", "bracelet", 2, List.of(BonusStat.ATTACK_SPEED, BonusStat.MOVE_SPEED, BonusStat.ARMOR, BonusStat.TOUGHNESS,
            BonusStat.STAMINA, BonusStat.DODGE));

    public final String slot;
    public final String word;
    public final int weight;
    public final List<BonusStat> extras;

    AccessoryKind(String slot, String word, int weight, List<BonusStat> extras) {
        this.slot = slot;
        this.word = word;
        this.weight = weight;
        this.extras = extras;
    }

    public String id() {
        return name().toLowerCase(Locale.ROOT);
    }

    /** "Ring", "Earring"... (the kind, for slots and tooltips). */
    public Component displayName() {
        return Component.translatable("accessory.beyondsolo.kind." + id());
    }

    public static @Nullable AccessoryKind bySlot(String slot) {
        for (AccessoryKind k : values()) if (k.slot.equals(slot)) return k;
        return null;
    }

    public static @Nullable AccessoryKind byId(String id) {
        for (AccessoryKind k : values()) if (k.id().equalsIgnoreCase(id) || k.word.equalsIgnoreCase(id)) return k;
        return null;
    }
}
