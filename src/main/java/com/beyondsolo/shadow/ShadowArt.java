package com.beyondsolo.shadow;

import com.beyondsolo.gate.BossKind;
import com.beyondsolo.skill.SkillElement;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

/**
 * A boss shadow's signature move: the move it was known for while it lived, which it keeps in the dark (how
 * {@link ShadowArts} plays each one). Every boss of ours has its own, the world's great threats and the vanilla bosses
 * too; a boss the System doesn't know (another mod's) brings its weight down round it, the {@link #DREAD_SLAM} every boss
 * shadow used to share.
 *
 * <p>Its body acts the move out with the boss's own animation of it ({@link #anim}), timed to land as the living boss's
 * did. Its blows carry the boss's element ({@link #element}), so its weaknesses and reactions count. Each is worth about
 * what the Dread Slam was: one to two of its blows on its main foe every eight to eleven seconds, spread over a ring, a
 * line or a few foes.</p>
 */
public enum ShadowArt {
    /** Any boss the System has no move for: its weight brought down on everything round it. */
    DREAD_SLAM("dread_slam", null, SkillElement.SHADOW, 16, 160, 4.5f),
    /** The brute: both fists down, the floor cracking out round it. */
    QUAKE_SLAM("quake_slam", "slam", SkillElement.SHADOW, 30, 160, 4.5f),
    /** The broodmother: a spray of black silk that binds what it falls on. */
    SILK_SNARE("silk_snare", "spray", SkillElement.NATURE, 32, 180, 7.5f),
    /** The alpha: a leap onto its foe, frost bursting where it lands. */
    RIME_POUNCE("rime_pounce", "pounce", SkillElement.WATER, 24, 160, 12f),
    /** The knight: a charge through its foe, cutting everything on the way. */
    SHADE_CHARGE("shade_charge", "charge", SkillElement.SHADOW, 28, 160, 10f),
    /** The magus: sigils under up to three foes, then lightning. */
    STORM_SIGIL("storm_sigil", "sigil", SkillElement.LIGHTNING, 36, 180, 16f),
    /** The wyrm: a held breath of black fire. */
    BLACKFLAME_BREATH("blackflame_breath", "breath", SkillElement.FIRE, 52, 200, 7.5f),
    /** The serpent: its whole length thrown along a line, venom in the bite. */
    VENOM_LUNGE("venom_lunge", "lunge", SkillElement.NATURE, 26, 160, 8f),
    /** The warchief: a roar that turns the monsters on it and drives the army on. */
    WAR_CRY("war_cry", "warcry", SkillElement.SHADOW, 40, 240, 8f),
    /** The titan: a stomp that splits the ground in burning cracks. */
    MOLTEN_STOMP("molten_stomp", "stomp", SkillElement.FIRE, 40, 180, 5f),
    /** The behemoth: horns down and through everything in a line. */
    GORE_CHARGE("gore_charge", "charge", SkillElement.SHADOW, 40, 200, 12f),
    /** The frost monarch: three spears of ice thrown at its foes. */
    ICE_SPEARS("ice_spears", "ice_spears", SkillElement.WATER, 44, 180, 16f),
    /** The beast monarch: four dashes, from foe to foe. */
    BLOOD_FRENZY("blood_frenzy", "blood_frenzy", SkillElement.SHADOW, 72, 220, 14f),
    /** The storm monarch: up into the air, and down on its foe in a bolt. */
    SKYFALL("skyfall", "skyfall", SkillElement.LIGHTNING, 46, 220, 14f),
    /** The ruler of verdicts: pillars falling on up to three foes. */
    PILLARS("pillars", "pillars", SkillElement.SHADOW, 36, 180, 16f),
    /** The winged ruler: three volleys of blade feathers. */
    FEATHER_STORM("feather_storm", "feather_storm", SkillElement.SHADOW, 44, 180, 14f),
    /** The ruler of the hand: foes dragged in by a hand nobody sees, then crushed. */
    UNSEEN_GRASP("unseen_grasp", "pull", SkillElement.SHADOW, 44, 200, 10f),
    /** The hive queen: globs of acid lobbed at up to three foes. */
    ACID_SPIT("acid_spit", "spit", SkillElement.NATURE, 40, 180, 14f),
    /** The hive king: three rushes faster than the eye, a rake of claws each. */
    KINGS_RUSH("kings_rush", "rush", SkillElement.NATURE, 30, 160, 12f),
    /** The citadel's lord: spears out of the ground along a line. */
    SPEAR_LANCE("spear_lance", "lance", SkillElement.SHADOW, 40, 180, 12f),
    /** The Arbiter: a great blade falling on its foe. */
    SENTENCE("sentence", "judgment", SkillElement.SHADOW, 26, 200, 14f),
    /** The wither: black skulls at up to three foes. */
    WITHER_VOLLEY("wither_volley", null, SkillElement.SHADOW, 24, 180, 14f),
    /** The warden: a blast of sound through everything in a line. */
    SONIC_BOOM("sonic_boom", null, SkillElement.SHADOW, 40, 200, 14f),
    /** The elder guardian: a beam held on its foe, then the blow. */
    ABYSSAL_GAZE("abyssal_gaze", null, SkillElement.WATER, 34, 180, 14f),
    /** The dragon: a cloud of its breath where its foe stands. */
    DRAGON_BREATH("dragon_breath", null, SkillElement.ARCANE, 16, 220, 14f);

    /** Saved with its shadow (never the ordinal). */
    public final String id;
    /** The boss's own animation of the move, played by the shadow's body (null: the body has none). */
    public final @Nullable String anim;
    /** What its blows carry. */
    public final SkillElement element;
    /** Ticks it takes, start to end: the shadow does nothing else meanwhile (a cloud it leaves lingers on after). */
    public final int length;
    /** Ticks after it ends before it can come again. */
    public final int cooldown;
    /** How far off (blocks, from its edge) its foe may be for it to start. */
    public final float reach;

    ShadowArt(String id, @Nullable String anim, SkillElement element, int length, int cooldown, float reach) {
        this.id = id;
        this.anim = anim;
        this.element = element;
        this.length = length;
        this.cooldown = cooldown;
        this.reach = reach;
    }

    public Component displayName() {
        return Component.translatable("shadow_art.beyondsolo." + id);
    }

    /** What it does, in a sentence. */
    public Component description() {
        return Component.translatable("shadow_art.beyondsolo." + id + ".desc");
    }

    public static @Nullable ShadowArt byId(@Nullable String id) {
        if (id == null || id.isEmpty()) return null;
        for (ShadowArt a : values()) if (a.id.equals(id)) return a;
        return null;
    }

    public static ShadowArt byOrdinal(int i) {
        ShadowArt[] all = values();
        return all[Math.max(0, Math.min(all.length - 1, i))];
    }

    /**
     * The move a boss's shadow keeps: by its kind ({@code type}, an entity type id) and, for a gate boss, by the kind of
     * boss its look keeps ({@link ShadowForm#look}, which it saved as {@code Kind}). A gate boss whose look is gone (raised
     * before looks were kept) is drawn as the first kind, the brute, and keeps the brute's move.
     */
    public static ShadowArt of(ResourceLocation type, @Nullable ShadowForm form) {
        String key = "beyondsolo".equals(type.getNamespace()) ? type.getPath() : type.toString();
        return switch (key) {
            case "gate_boss" -> {
                BossKind kind = form == null ? null : BossKind.byId(form.look().getString("Kind"));
                yield ofGateBoss(kind == null ? BossKind.BRUTE : kind);
            }
            case "titan" -> MOLTEN_STOMP;
            case "behemoth" -> GORE_CHARGE;
            case "monarch_stillness" -> ICE_SPEARS;
            case "monarch_hunger" -> BLOOD_FRENZY;
            case "monarch_storms" -> SKYFALL;
            case "ruler_verdict" -> PILLARS;
            case "ruler_wings" -> FEATHER_STORM;
            case "ruler_hand" -> UNSEEN_GRASP;
            case "hive_queen" -> ACID_SPIT;
            case "hive_king" -> KINGS_RUSH;
            case "citadel_lord" -> SPEAR_LANCE;
            case "arbiter", "throne_arbiter" -> SENTENCE;
            case "minecraft:wither" -> WITHER_VOLLEY;
            case "minecraft:warden" -> SONIC_BOOM;
            case "minecraft:elder_guardian" -> ABYSSAL_GAZE;
            case "minecraft:ender_dragon" -> DRAGON_BREATH;
            default -> DREAD_SLAM;
        };
    }

    /** A gate boss's move, by its kind. */
    public static ShadowArt ofGateBoss(BossKind kind) {
        return switch (kind) {
            case BRUTE -> QUAKE_SLAM;
            case BROODMOTHER -> SILK_SNARE;
            case ALPHA -> RIME_POUNCE;
            case KNIGHT -> SHADE_CHARGE;
            case MAGUS -> STORM_SIGIL;
            case WYRM -> BLACKFLAME_BREATH;
            case SERPENT -> VENOM_LUNGE;
            case CHIEFTAIN -> WAR_CRY;
        };
    }
}
