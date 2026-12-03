package com.beyondsolo.equip;

import com.beyondsolo.gear.BonusStat;
import com.beyondsolo.item.ItemGrade;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import static com.beyondsolo.gear.BonusStat.*;

/**
 * Every kind of piece worn on the GEAR page's Curios places, and the slot each is worn in: necklaces, earrings (two),
 * rings (two) and bracelets in three designs each, then the two armor pieces, a cloak on the back and gloves on the
 * hands (slot sizes in {@code data/beyondsolo/curios/slots}, Curios' own for back and hands).
 *
 * <p>Jewelry carries System stat points ({@link AccessoryRolls}); any design can carry any of the five, and what sets the
 * designs of one slot apart is the extra stats each can roll. Cloaks and gloves are armor: armor points by grade
 * ({@link #armor}) and extras, never stat points, so the points a full set adds stay where the power curve put them.</p>
 *
 * @param slot   the Curios slot identifier (also the item tag {@code curios:<slot>})
 * @param word   the item id's word for the kind ({@code azure_pendant})
 * @param weight how often a dropped piece is this kind (rings and earrings come in pairs, so they drop more)
 * @param extras the extra stats this kind can roll
 */
public enum AccessoryKind {
    /** The heart and the mind: health, skills and resistances. */
    NECKLACE("necklace", "pendant", 2, List.of(MAX_HEALTH, SPELL_POWER, ELEMENTAL_POWER, STAMINA, FIRE_RES, POISON_RES, CRIMSON_RES, BLOOD_RES)),
    /** The senses: the critical eye, the dodge, the bow. */
    EARRING("earring", "earring", 3, List.of(CRIT_CHANCE, DODGE, ARROW_DAMAGE, DRAW_SPEED, ELEMENTAL_POWER)),
    /** The blow: damage, the critical's weight, armor pierce and skills. */
    RING("ring", "ring", 3, List.of(DAMAGE, CRIT_DAMAGE, CRIT_CHANCE, ARMOR_PIERCE, SPELL_POWER)),
    /** The body in motion: speed of hand and foot, guard and stamina. */
    BRACELET("bracelet", "bracelet", 2, List.of(ATTACK_SPEED, MOVE_SPEED, ARMOR, TOUGHNESS, STAMINA, DODGE)),
    /** A medallion: the caster's, skills and the critical eye. */
    AMULET("necklace", "amulet", 2, List.of(SPELL_POWER, ELEMENTAL_POWER, CRIT_CHANCE, STAMINA)),
    /** An open neck ring: the vanguard's, health, guard and the blow. */
    TORC("necklace", "torc", 2, List.of(MAX_HEALTH, ARMOR, TOUGHNESS, DAMAGE, BLOOD_RES)),
    /** A great hoop: the archer's. */
    HOOP("earring", "hoop", 3, List.of(ARROW_DAMAGE, DRAW_SPEED, CRIT_DAMAGE, MOVE_SPEED)),
    /** A cuff up the ear: the duelist's, the dodge and the quick hand. */
    EAR_CUFF("earring", "ear_cuff", 3, List.of(DODGE, CRIT_CHANCE, ATTACK_SPEED, POISON_RES)),
    /** A seal ring: the commander's, skills and the critical's weight. */
    SIGNET("ring", "signet", 3, List.of(SPELL_POWER, ELEMENTAL_POWER, CRIT_DAMAGE, MAX_HEALTH)),
    /** A broad band: the brawler's, the blow and its speed. */
    BAND("ring", "band", 3, List.of(DAMAGE, ATTACK_SPEED, ARMOR_PIERCE, TOUGHNESS)),
    /** Light bangles: the runner's, the stride, stamina and the elements. */
    BANGLE("bracelet", "bangle", 2, List.of(MOVE_SPEED, STAMINA, DODGE, FIRE_RES, CRIMSON_RES)),
    /** Heavy links: the guard's. */
    CHAIN("bracelet", "chain", 2, List.of(ARMOR, TOUGHNESS, MAX_HEALTH, ATTACK_SPEED)),
    /** Armor for the back: the guard, the stride and the elements. */
    CLOAK("back", "cloak", 6, List.of(ARMOR, TOUGHNESS, MOVE_SPEED, DODGE, FIRE_RES, CRIMSON_RES), new int[]{1, 1, 2, 2, 3, 3}),
    /** Armor for the hands: the grip, the blow and the draw. */
    GLOVES("hands", "gloves", 6, List.of(ATTACK_SPEED, DAMAGE, CRIT_CHANCE, DRAW_SPEED, ARMOR_PIERCE), new int[]{1, 1, 1, 2, 2, 2});

    public final String slot;
    public final String word;
    public final int weight;
    public final List<BonusStat> extras;
    /** Armor points by grade (common..divine) for the armor pieces; null for jewelry. */
    private final int @Nullable [] armor;

    AccessoryKind(String slot, String word, int weight, List<BonusStat> extras) {
        this(slot, word, weight, extras, null);
    }

    AccessoryKind(String slot, String word, int weight, List<BonusStat> extras, int @Nullable [] armor) {
        this.slot = slot;
        this.word = word;
        this.weight = weight;
        this.extras = extras;
        this.armor = armor;
    }

    public String id() {
        return name().toLowerCase(Locale.ROOT);
    }

    /** A cloak or gloves: armor points instead of stat points. */
    public boolean isArmor() {
        return armor != null;
    }

    /** The armor points a piece of this kind gives at a grade (0 for jewelry). */
    public int armor(ItemGrade grade) {
        return armor == null ? 0 : armor[AccessoryRolls.clamp(grade).tier()];
    }

    /** "Ring", "Torc", "Cloak"... (the kind, for tooltips). */
    public Component displayName() {
        return Component.translatable("accessory.beyondsolo.kind." + id());
    }

    /** "Necklace", "Cloak"... (the place it is worn in, as the GEAR page names it). */
    public Component slotName() {
        return Component.translatable("gear.beyondsolo.slot." + slot);
    }

    /** Every kind worn in a Curios slot. */
    public static List<AccessoryKind> forSlot(String slot) {
        List<AccessoryKind> out = new ArrayList<>();
        for (AccessoryKind k : values()) if (k.slot.equals(slot)) out.add(k);
        return out;
    }

    public static @Nullable AccessoryKind byId(String id) {
        for (AccessoryKind k : values()) if (k.id().equalsIgnoreCase(id) || k.word.equalsIgnoreCase(id)) return k;
        return null;
    }
}
