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
 * rings (two) and bracelets in six designs each, then the armor pieces, a cloak, capelet or scarf on the back and
 * gloves, bracers or hand wraps on the hands (slot sizes in {@code data/beyondsolo/curios/slots}, Curios' own for back
 * and hands).
 *
 * <p>Jewelry carries System stat points ({@link AccessoryRolls}); any design can carry any of the five, and what sets the
 * designs of one slot apart is the extra stats each can roll. The back and hands pieces are armor: armor points by grade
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
    /** A hunter's trophy of fangs: the blow, the critical's weight and the blood it draws. */
    FANG_NECKLACE("necklace", "fang_necklace", 2, List.of(DAMAGE, CRIT_DAMAGE, LIFE_STEAL, ATTACK_SPEED, MAX_HEALTH)),
    /** A carved tablet on a cord: the warder's, skills and resistance to every element. */
    TALISMAN("necklace", "talisman", 2, List.of(SPELL_POWER, ELEMENTAL_POWER, FIRE_RES, POISON_RES, CRIMSON_RES, BLOOD_RES)),
    /** A crystal shard: the caster's focus. */
    SHARD_PENDANT("necklace", "shard_pendant", 2, List.of(SPELL_POWER, ELEMENTAL_POWER, CRIT_CHANCE, STAMINA)),
    /** A single stud: the assassin's, the critical eye and the opening. */
    STUD("earring", "stud", 3, List.of(CRIT_CHANCE, CRIT_DAMAGE, ARMOR_PIERCE, DODGE)),
    /** A feather on a hook: the light-footed archer's. */
    FEATHER_EARRING("earring", "feather_earring", 3, List.of(MOVE_SPEED, DODGE, DRAW_SPEED, ARROW_DAMAGE)),
    /** Strands of beads: the chanter's, the elements and the breath. */
    TASSEL_EARRING("earring", "tassel_earring", 3, List.of(ELEMENTAL_POWER, SPELL_POWER, STAMINA, DODGE)),
    /** A coiled serpent: venom's ward, the critical eye and the quick strike. */
    SERPENT_RING("ring", "serpent_ring", 3, List.of(POISON_RES, CRIT_CHANCE, LIFE_STEAL, ATTACK_SPEED)),
    /** A talon gripping a stone: the beast's blow. */
    CLAW_RING("ring", "claw_ring", 3, List.of(DAMAGE, CRIT_DAMAGE, LIFE_STEAL, ARMOR_PIERCE)),
    /** A band of thorns: the one who takes the blows. */
    THORN_RING("ring", "thorn_ring", 3, List.of(ARMOR, TOUGHNESS, MAX_HEALTH, BLOOD_RES)),
    /** Prayer beads: the enduring, health, stamina and skills. */
    BEAD_BRACELET("bracelet", "bead_bracelet", 2, List.of(MAX_HEALTH, STAMINA, SPELL_POWER, POISON_RES)),
    /** An open cuff of spikes: the brawler's. */
    SPIKED_CUFF("bracelet", "spiked_cuff", 2, List.of(DAMAGE, ARMOR_PIERCE, TOUGHNESS, ATTACK_SPEED)),
    /** A chain of small charms: the wanderer's luck, the stride and the dodge. */
    CHARM_BRACELET("bracelet", "charm_bracelet", 2, List.of(MOVE_SPEED, CRIT_CHANCE, DODGE, STAMINA, FIRE_RES)),
    /** Armor for the back: the guard, the stride and the elements. */
    CLOAK("back", "cloak", 4, List.of(ARMOR, TOUGHNESS, MOVE_SPEED, DODGE, FIRE_RES, CRIMSON_RES), new int[]{1, 1, 2, 2, 3, 3}),
    /** A short cape over a mantle: the guard and the blood's ward. */
    CAPELET("back", "capelet", 4, List.of(ARMOR, TOUGHNESS, MAX_HEALTH, CRIMSON_RES, BLOOD_RES), new int[]{1, 1, 2, 2, 3, 3}),
    /** A scarf trailing in the wind: light armor, the stride and the dodge. */
    SCARF("back", "scarf", 4, List.of(MOVE_SPEED, DODGE, STAMINA, FIRE_RES), new int[]{1, 1, 1, 2, 2, 2}),
    /** Armor for the hands: the grip, the blow and the draw. */
    GLOVES("hands", "gloves", 4, List.of(ATTACK_SPEED, DAMAGE, CRIT_CHANCE, DRAW_SPEED, ARMOR_PIERCE), new int[]{1, 1, 1, 2, 2, 2}),
    /** Forearm guards, the hand bare: the guard and the blow. */
    BRACERS("hands", "bracers", 4, List.of(ARMOR, TOUGHNESS, ATTACK_SPEED, DAMAGE), new int[]{1, 1, 2, 2, 3, 3}),
    /** Cloth wound over the knuckles: the fighter's, quick fists and stamina. */
    HAND_WRAPS("hands", "hand_wraps", 4, List.of(ATTACK_SPEED, DAMAGE, CRIT_CHANCE, STAMINA), new int[]{1, 1, 1, 1, 2, 2});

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

    /** A back or hands piece: armor points instead of stat points. */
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
