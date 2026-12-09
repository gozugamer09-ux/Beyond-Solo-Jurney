package com.beyondsolo.tower;

import com.beyondsolo.gate.BossKind;
import com.beyondsolo.system.PlayerRank;
import net.minecraft.network.chat.Component;
import net.minecraft.util.RandomSource;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * What the floors of the Crimson Citadel hold, worked out from their number alone where the number decides it (no
 * world needed, so tests and the System window ask the same table the climb uses), and the doors the System offers
 * between them.
 *
 * <ul>
 *   <li>Floors 1 to {@link #TOP} are the castle: ten wings of ten floors, each wing its own hall style. A gatekeeper
 *       guards every tenth floor (beating one is a checkpoint) and the lord waits on the last.</li>
 *   <li>Past the castle the stair climbs on into the Endless Spire: the wings come round again, every floor a little
 *       stronger than the last ({@link #healthScale}, {@link #damageScale}), with a gatekeeper every ten floors.</li>
 *   <li>Between gatekeepers the hunter picks the way: after every floor won the System offers up to three
 *       {@link Door doors}, each a kind of floor (waves, elites, a siege, a commander to hunt, blood obelisks to break,
 *       a gauntlet of traps, a treasury, a sanctum), sometimes a {@link Twist}, the floors its stair climbs (the harder,
 *       the higher) and what clearing it gives ({@link Reward}). A stair never climbs past a gatekeeper: when one is in
 *       reach, one door leads straight to it.</li>
 * </ul>
 *
 * <p>All numbers are first guesses for the balancing pass.</p>
 */
public final class TowerFloors {
    /** The castle's last floor: the lord's. */
    public static final int TOP = 100;
    public static final int KEEPER_EVERY = 10;
    /** The first floor of the Endless Spire. */
    public static final int SPIRE = TOP + 1;
    /** How long a siege floor must be held (ticks). */
    public static final int SIEGE_TICKS = 20 * 30;
    /** The most floors one stair climbs. */
    public static final int MAX_CLIMB = 3;
    /** Doors the System offers at most. */
    public static final int MAX_DOORS = 3;

    public enum Kind {
        /** Clear the hall: a few waves. */
        BATTLE,
        /** A champion and its elites. */
        ELITE,
        /** Hold the hall until the time runs out. */
        SIEGE,
        /** A gatekeeper: one of the gate bosses, named, on every tenth floor. */
        KEEPER,
        /** The lord of the Citadel, on its last floor. */
        LORD,
        /** Slay the commander: its crowd keeps coming for as long as it stands. */
        HUNT,
        /** Break the blood obelisks: each keeps raising creatures while it stands. */
        OBELISKS,
        /** No creatures: cross the hall through its traps to the seal before the stair. */
        GAUNTLET,
        /** Three sealed caches: open one, and the others close. One of them may be a mimic. */
        TREASURY,
        /** A quiet hall: health and mana back, and a blessing. */
        SANCTUM;

        public String id() {
            return name().toLowerCase(Locale.ROOT);
        }

        /** What the floor asks ("Slay the commander"), under its title card. */
        public Component title() {
            return Component.translatable("tower.beyondsolo.kind." + id());
        }

        /** Its short name, on its door ("The Hunt"). */
        public Component label() {
            return Component.translatable("tower.beyondsolo.kind." + id() + ".name");
        }

        /** Creatures to beat: a twist can go on it. */
        public boolean fight() {
            return this == BATTLE || this == ELITE || this == SIEGE || this == HUNT || this == OBELISKS;
        }

        /** A rest on the climb: nothing to fight (unless the treasury bites). */
        public boolean rest() {
            return this == TREASURY || this == SANCTUM;
        }

        public boolean boss() {
            return this == KEEPER || this == LORD;
        }

        /** Floors its stair climbs (a twist adds one): the easy floors one, the hard ones two. */
        int climb() {
            return switch (this) {
                case BATTLE, TREASURY, SANCTUM -> 1;
                default -> 2;
            };
        }

        /** How often it is behind a door, next to the others. */
        int weight() {
            return switch (this) {
                case BATTLE -> 20;
                case ELITE -> 12;
                case SIEGE -> 10;
                case HUNT, OBELISKS -> 14;
                case GAUNTLET -> 12;
                case TREASURY, SANCTUM -> 8;
                default -> 0;
            };
        }

        public static Kind byIndex(int i) {
            Kind[] all = values();
            return all[Math.max(0, Math.min(all.length - 1, i))];
        }
    }

    /** What makes a fight floor harder than it looks, and pays for it ({@link #reward} on its XP and gold). */
    public enum Twist {
        NONE(1f),
        /** Half again as many creatures, each a little frailer. */
        HORDE(1.3f),
        /** The creatures are faster and hit harder. */
        FRENZY(1.4f),
        /** The creatures are far tougher. */
        IRONHIDE(1.35f),
        /** Every blow is heavier: theirs and the hunter's. */
        BLOOD_PACT(1.3f),
        /** The fallen burst a moment after they fall. */
        VOLATILE(1.35f),
        /** Every creature is a pack leader (veterans, elites, champions). */
        VETERANS(1.35f);

        public final float reward;

        Twist(float reward) {
            this.reward = reward;
        }

        public String id() {
            return name().toLowerCase(Locale.ROOT);
        }

        public Component title() {
            return Component.translatable("tower.beyondsolo.twist." + id());
        }

        public Component description() {
            return Component.translatable("tower.beyondsolo.twist." + id() + ".desc");
        }

        public static Twist byIndex(int i) {
            Twist[] all = values();
            return all[Math.max(0, Math.min(all.length - 1, i))];
        }

        static Twist roll(RandomSource r) {
            Twist[] all = values();
            return all[1 + r.nextInt(all.length - 1)];
        }
    }

    /** What clearing a door's floor gives on top of its XP and gold. */
    public enum Reward {
        NONE,
        /** A pick of three blessings for the rest of the climb. */
        BLESSING,
        /** A reward cache in the hall. */
        CACHE,
        /** The floor's gold three times over. */
        GOLD;

        public String id() {
            return name().toLowerCase(Locale.ROOT);
        }

        public Component title() {
            return Component.translatable("tower.beyondsolo.reward." + id());
        }

        public static Reward byIndex(int i) {
            Reward[] all = values();
            return all[Math.max(0, Math.min(all.length - 1, i))];
        }
    }

    /** One door of the System's offer: the floor behind it, its twist, the floors its stair climbs, what it gives. */
    public record Door(Kind kind, Twist twist, int climb, Reward reward) {
        public int landing(int from) {
            return from + climb;
        }
    }

    /** The ten wings of the castle, each with its own look ({@code CitadelHalls}). */
    public enum Wing {
        OUTER_GATE, BARRACKS, OSSUARY, FORGE, ARCHIVE, CLOISTER, GARDEN, COURT, RAMPARTS, THRONE;

        public String id() {
            return name().toLowerCase(Locale.ROOT);
        }

        public Component title() {
            return Component.translatable("tower.beyondsolo.wing." + id());
        }
    }

    /** The castle's gatekeepers, floors 10 to 90 (every boss keeps one; the low ranks' own bosses the low floors). */
    private static final BossKind[] KEEPERS = {BossKind.ALPHA, BossKind.CHIEFTAIN, BossKind.SERPENT, BossKind.KNIGHT, BossKind.MAGUS,
            BossKind.BRUTE, BossKind.BROODMOTHER, BossKind.KNIGHT, BossKind.WYRM};

    public static boolean endless(int floor) {
        return floor > TOP;
    }

    /**
     * What a floor holds where its number decides it: the lord on the last floor, a gatekeeper on every tenth, and the
     * hall a climb starts in (waves, to warm up). Every other floor is what the door the hunter took leads to.
     */
    public static Kind kind(int floor) {
        if (floor == TOP) return Kind.LORD;
        if (floor % KEEPER_EVERY == 0) return Kind.KEEPER;
        return Kind.BATTLE;
    }

    /** The next gatekeeper's floor (or the lord's) above a floor: no stair climbs past it. */
    public static int nextKeeper(int floor) {
        return (Math.max(0, floor) / KEEPER_EVERY + 1) * KEEPER_EVERY;
    }

    /** How likely a fight door is to carry a twist: more so the higher up, half the time in the spire. */
    public static float twistChance(int floor) {
        return endless(floor) ? 0.5f : 0.2f + 0.3f * Math.min(floor, TOP) / TOP;
    }

    /**
     * The doors the System offers once {@code floor} is won ({@code last}: what it was). One door, straight to the
     * gatekeeper, when it is the next floor; with it in reach (three floors or fewer), a door to it and up to two
     * others that stop short of it; otherwise three, each a different kind (one rest at most, none after a rest, the
     * floor just won not again unless it was waves), climbing one floor for an easy floor and two for a hard one, one
     * more with a twist. At least one door gives a blessing when any fight is on offer. Sorted by how far they climb,
     * the gatekeeper's last.
     */
    public static List<Door> doors(int floor, Kind last, RandomSource r) {
        int keeper = nextKeeper(floor);
        int gap = keeper - floor;
        List<Door> out = new ArrayList<>();
        Door straight = gap <= MAX_CLIMB ? new Door(kind(keeper), Twist.NONE, gap, Reward.NONE) : null;
        if (gap <= 1) {
            out.add(straight);
            return out;
        }
        int reach = Math.min(MAX_CLIMB, gap - 1);
        int wanted = straight != null ? MAX_DOORS - 1 : MAX_DOORS;
        float twist = twistChance(floor);
        List<Kind> taken = new ArrayList<>();
        boolean rest = last.rest();
        for (int tries = 0; out.size() < wanted && tries < 64; tries++) {
            Kind k = pick(r);
            if (taken.contains(k) || k == last && k != Kind.BATTLE || k.rest() && rest) continue;
            Twist t = k.fight() && r.nextFloat() < twist ? Twist.roll(r) : Twist.NONE;
            int climb = Math.max(1, Math.min(reach, k.climb() + (t == Twist.NONE ? 0 : 1)));
            Reward reward = k == Kind.TREASURY ? Reward.CACHE : k == Kind.SANCTUM ? Reward.BLESSING : rollReward(r);
            out.add(new Door(k, t, climb, reward));
            taken.add(k);
            rest |= k.rest();
        }
        // a fight that pays in blessings: the climb's power comes from them
        if (out.stream().noneMatch(d -> d.reward() == Reward.BLESSING)) {
            for (int i = 0; i < out.size(); i++) {
                Door d = out.get(i);
                if (d.kind().fight() || d.kind() == Kind.GAUNTLET) {
                    out.set(i, new Door(d.kind(), d.twist(), d.climb(), Reward.BLESSING));
                    break;
                }
            }
        }
        out.sort(Comparator.comparingInt(Door::climb));
        if (straight != null) out.add(straight);
        return out;
    }

    private static Kind pick(RandomSource r) {
        int total = 0;
        for (Kind k : Kind.values()) total += k.weight();
        int roll = r.nextInt(total);
        for (Kind k : Kind.values()) {
            roll -= k.weight();
            if (roll < 0) return k;
        }
        return Kind.BATTLE;
    }

    private static Reward rollReward(RandomSource r) {
        float roll = r.nextFloat();
        return roll < 0.45f ? Reward.BLESSING : roll < 0.75f ? Reward.CACHE : Reward.GOLD;
    }

    /** Which wing a floor is in. The spire goes round the wings again, ten floors each. */
    public static Wing wing(int floor) {
        int f = Math.max(1, floor);
        int i = endless(f) ? ((f - SPIRE) / KEEPER_EVERY) % 10 : Math.min(9, (f - 1) / KEEPER_EVERY);
        return Wing.values()[i];
    }

    /** The rank of a floor's creatures and gatekeeper. */
    public static PlayerRank rank(int floor) {
        if (floor <= 10) return PlayerRank.E;
        if (floor <= 20) return PlayerRank.D;
        if (floor <= 35) return PlayerRank.C;
        if (floor <= 50) return PlayerRank.B;
        if (floor <= 70) return PlayerRank.A;
        return PlayerRank.S;
    }

    /** How much tougher than their rank the spire's creatures are (1 in the castle). */
    public static float healthScale(int floor) {
        return endless(floor) ? 1f + 0.05f * (floor - TOP) : 1f;
    }

    public static float damageScale(int floor) {
        return endless(floor) ? 1f + 0.03f * (floor - TOP) : 1f;
    }

    /** Waves on an ordinary floor. */
    public static int waves(int floor) {
        return 2 + (floor >= 30 ? 1 : 0) + (floor >= 70 ? 1 : 0);
    }

    /** Creatures in one wave. */
    public static int waveSize(int floor) {
        return Math.min(8, 3 + floor / 15);
    }

    /** Creatures a siege (or a commander's crowd) keeps in the hall at once. */
    public static int siegeCrowd(int floor) {
        return Math.min(9, 4 + floor / 20);
    }

    /** Blood obelisks on an obelisk floor. */
    public static int obelisks(int floor) {
        return floor >= 50 ? 4 : 3;
    }

    /** Blows that break one blood obelisk (any blow counts as one: it is reaching it that matters). */
    public static int obeliskBlows(int floor) {
        return 6 + Math.min(6, floor / 15);
    }

    /** A creature on this floor rolls a leader's variant this often (veterans, elites, champions climb with the floors). */
    public static float leaderChance(int floor) {
        return Math.min(0.45f, 0.08f + floor * 0.0035f);
    }

    /** The boss guarding a gatekeeper floor. */
    public static BossKind keeper(int floor) {
        if (floor == TOP) return BossKind.KNIGHT;
        if (!endless(floor)) return KEEPERS[Math.max(0, Math.min(KEEPERS.length - 1, floor / KEEPER_EVERY - 1))];
        return BossKind.values()[RandomSource.create(floor * 7919L + 0xC17ADE1L).nextInt(BossKind.values().length)];
    }

    public static boolean keeperAscended(int floor) {
        return endless(floor) || floor >= 60;
    }

    /** A castle gatekeeper's own name ("Garmhal, Hound of the Outer Gate"); the spire's go by their kind's name. */
    public static Component keeperName(int floor) {
        if (floor == TOP) return Component.translatable("tower.beyondsolo.lord.name");
        if (!endless(floor)) return Component.translatable("tower.beyondsolo.keeper." + floor);
        return keeper(floor).name(rank(floor));
    }

    /** The line under a gatekeeper's name: "Gatekeeper of the 30th Floor". */
    public static Component keeperTitle(int floor) {
        if (floor == TOP) return Component.translatable("tower.beyondsolo.lord.title");
        return Component.translatable("tower.beyondsolo.keeper.title", floor);
    }

    /** The checkpoint a floor's climb is safe from once its gatekeeper is beaten (castle floors only). */
    public static int checkpointOf(int floor) {
        return floor - floor % KEEPER_EVERY;
    }

    /**
     * System XP for clearing a floor of this kind, reached by a stair of {@code climb} floors (a gatekeeper's is a whole
     * gate's worth, the lord's three S-rank gates'). The floors a stair climbed past are paid with the one it led to,
     * so a climb pays about the same whichever doors it takes; a twist pays more. Rests pay with their cache or blessing.
     */
    public static long xp(int floor, Kind kind, int climb, Twist twist) {
        PlayerRank r = rank(floor);
        double gate = 300.0 * (1 + r.tier()) * (1 + r.tier());
        double base = switch (kind) {
            case LORD -> gate * 3;
            case KEEPER -> gate * healthScale(floor);
            case ELITE, SIEGE, HUNT, OBELISKS -> gate / 8.0 * healthScale(floor);
            case GAUNTLET -> gate / 10.0 * healthScale(floor);
            case TREASURY, SANCTUM -> 0;
            default -> gate / 12.0 * healthScale(floor);
        };
        if (!kind.boss()) base *= Math.max(1, climb);
        return Math.round(base * twist.reward);
    }

    /** Gold for clearing a floor (same rules as {@link #xp}). */
    public static long gold(int floor, Kind kind, int climb, Twist twist) {
        double gate = com.beyondsolo.economy.EconomyHooks.GATE_GOLD[rank(floor).tier()];
        double base = switch (kind) {
            case LORD -> gate * 3;
            case KEEPER -> gate * healthScale(floor);
            case ELITE, SIEGE, HUNT, OBELISKS -> gate / 6.0 * healthScale(floor);
            case GAUNTLET -> gate / 8.0 * healthScale(floor);
            case TREASURY, SANCTUM -> 0;
            default -> gate / 10.0 * healthScale(floor);
        };
        if (!kind.boss()) base *= Math.max(1, climb);
        return Math.round(base * twist.reward);
    }

    /** "Floor 37" with an ordinal where the language wants one. */
    public static Component floorLabel(int floor) {
        return Component.translatable("tower.beyondsolo.floor", floor);
    }

    private TowerFloors() {}
}
