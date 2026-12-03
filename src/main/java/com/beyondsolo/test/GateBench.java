package com.beyondsolo.test;

import com.beyondsolo.enemy.Enemies;
import com.beyondsolo.enemy.EnemyRoster;
import com.beyondsolo.gate.BossKind;
import com.beyondsolo.gate.GateBossEntity;
import com.beyondsolo.gate.GateTheme;
import com.beyondsolo.job.JobAPI;
import com.beyondsolo.job.Subclass;
import com.beyondsolo.registry.ModEntities;
import com.beyondsolo.skill.Skill;
import com.beyondsolo.skill.SkillAPI;
import com.beyondsolo.skill.Skills;
import com.beyondsolo.system.PlayerClass;
import com.beyondsolo.system.PlayerRank;
import com.beyondsolo.system.Stat;
import com.beyondsolo.system.SystemAPI;
import com.beyondsolo.system.SystemEvent;
import net.minecraft.commands.arguments.EntityAnchorArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BowItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.event.entity.living.LivingHealEvent;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;

/**
 * A gate fought for real on the bench: hunters built for a level and a subclass ({@link BalanceLab}) stand in an open
 * hall ({@link #HALL}) and a gate's packs, then its boss, come at them with their own minds. The hunters tick like players
 * (effects, food, mana, fatigue, their skills' own clocks), press every skill of their class and subclass as it comes
 * ready (one press every half second) and swing their weapon whenever it is ready, hitting what stands in front of them
 * the way a sweep does (or loose full draws, for a bow). Nobody walks, kites or dodges: it is the fight a hunter who
 * stands and trades blows gets. A hunter who falls is counted and stands again at full health, so a run reads as "how
 * long, and how many deaths on the way".
 */
public final class GateBench {
    /** The hall: a 33 x 33 stone floor walled with barriers. Relative y 1 is the floor, so hunters stand at y 2. */
    public static final String HALL = "bench_hall";
    /** The middle of the hall's floor, relative. */
    public static final BlockPos MIDDLE = new BlockPos(16, 2, 16);
    /** How long a room or the boss may take before the run calls it stalled. */
    public static final int ROOM_CAP = 20 * 120, BOSS_CAP = 20 * 240;
    /** How long a great threat may take. */
    public static final int THREAT_CAP = 20 * 60 * 25;
    /** How many chunks round the hall a great threat's run keeps ticking (its dashes reach about 45 blocks out). */
    public static final int THREAT_CHUNKS = 3;
    /** The walk to the next room: the hunters' own regeneration runs meanwhile. */
    public static final int WALK = 20 * 8;

    /** The hunters on the bench now: their kills give no XP (a level up would restore them). */
    private static final Set<Player> BENCH = Collections.newSetFromMap(new java.util.WeakHashMap<>());

    static {
        NeoForge.EVENT_BUS.addListener(EventPriority.HIGHEST, SystemEvent.XpGain.class, e -> {
            if (BENCH.contains(e.getPlayer())) e.setCanceled(true);
        });
        NeoForge.EVENT_BUS.addListener(EventPriority.HIGHEST, LivingDamageEvent.Pre.class, e -> {
            if (e.getEntity() instanceof Player p && BENCH.contains(p)) {
                Run.of(p).preIn += e.getNewDamage();
                Run.of(p).preHits++;
            }
        });
        NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, LivingDamageEvent.Pre.class, e -> {
            if (e.getEntity() instanceof Player p && BENCH.contains(p)) Run.of(p).preOut += e.getNewDamage();
        });
        NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, LivingDamageEvent.Post.class, e -> {
            if (e.getEntity() instanceof Player p && BENCH.contains(p)) {
                Run run = Run.of(p);
                run.armorRed += e.getReduction(net.neoforged.neoforge.common.damagesource.DamageContainer.Reduction.ARMOR);
                run.enchRed += e.getReduction(net.neoforged.neoforge.common.damagesource.DamageContainer.Reduction.ENCHANTMENTS);
                run.effectRed += e.getReduction(net.neoforged.neoforge.common.damagesource.DamageContainer.Reduction.MOB_EFFECTS);
                run.invulRed += e.getReduction(net.neoforged.neoforge.common.damagesource.DamageContainer.Reduction.INVULNERABILITY);
                run.absorbRed += e.getReduction(net.neoforged.neoforge.common.damagesource.DamageContainer.Reduction.ABSORPTION);
                run.blockedRed += e.getBlockedDamage();
                run.taken += e.getNewDamage();
                run.takenBy.merge(kindOf(e.getSource()), (double) e.getNewDamage(), Double::sum);
            } else if (e.getSource().getEntity() instanceof Player p && BENCH.contains(p)) Run.of(p).dealt += e.getNewDamage();
            else if (e.getSource().getEntity() instanceof net.minecraft.world.entity.OwnableEntity pet
                    && pet.getOwner() instanceof Player p && BENCH.contains(p)) Run.of(p).dealt += e.getNewDamage();
        });
        NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent.class, e -> {
            if (e.getEntity() instanceof Player p && BENCH.contains(p) && !e.isCanceled()) {
                Run run = Run.of(p);
                run.incoming += e.getAmount();
                run.hits++;
                run.inBy.merge(kindOf(e.getSource()), (double) e.getAmount(), Double::sum);
            }
        });
        NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, LivingHealEvent.class, e -> {
            if (e.getEntity() instanceof Player p && BENCH.contains(p) && !e.isCanceled()) {
                Run.of(p).healed += Math.min(e.getAmount(), Math.max(0, p.getMaxHealth() - p.getHealth()));
            }
        });
    }

    /**
     * A bench hunter of a subclass at {@code level}: {@link BalanceLab#hunter} (rank, points, armour, weapon), the job
     * change from its level, every skill it knows at full level, and six accessories' worth of points for the grade a
     * hunter of that level wears.
     */
    public static BalanceLab.Hunter hunter(GameTestHelper helper, Subclass sub, int level) {
        BalanceLab.Hunter p = BalanceLab.hunter(helper, sub.base(), level, true);
        if (level >= JobAPI.unlockLevel()) JobAPI.changeJob(p, sub);
        SkillAPI.grantUnlocked(p);
        for (Skill s : new ArrayList<>(Skills.known(SkillAPI.get(p)))) SkillAPI.addLevels(p, s, Skill.MAX_LEVEL);
        SystemAPI.setGearStats(p, accessories(sub, level));
        BalanceLab.wear(p);
        p.setHealth(p.getMaxHealth());
        SystemAPI.restoreMana(p, 1_000_000);
        return p;
    }

    /**
     * Six accessories of the grade a hunter of this level wears (epic from 25, legendary from 40, mythic from 55, divine
     * from 70; {@code equip.AccessoryRolls}), their main points on the subclass's main stat and the second on its next.
     */
    public static int[] accessories(Subclass sub, int level) {
        int[] main = {1, 2, 3, 4, 5, 6}, second = {0, 1, 1, 2, 2, 3};
        int t = level >= 70 ? 5 : level >= 55 ? 4 : level >= 40 ? 3 : level >= 25 ? 2 : level >= 10 ? 1 : 0;
        Stat first = Stat.STR, next = Stat.STR;
        for (Stat s : Stat.values()) if (sub.statWeight(s) > sub.statWeight(first)) first = s;
        for (Stat s : Stat.values()) if (s != first && (next == first || sub.statWeight(s) > sub.statWeight(next))) next = s;
        int[] out = new int[Stat.values().length];
        out[first.ordinal()] += 6 * main[t];
        out[next.ordinal()] += 6 * second[t];
        return out;
    }

    /** The class and subclass skills a hunter presses in a fight, in the order it tries them. */
    public static List<Skill> rotation(Player p, boolean sovereign) {
        List<Skill> out = new ArrayList<>();
        for (Skill s : Skills.known(SkillAPI.get(p))) {
            if (!s.isActive() || s.rune() || (s.sovereign() ? !sovereign : s.owner() == null)) continue;
            out.add(s);
        }
        return out;
    }

    /** One gate run on the bench. Tick it every game tick until it says it is over. */
    public static final class Run {
        public final PlayerRank rank;
        public final boolean red;
        /** A great threat fought instead of a gate (null for a gate), and the level it is sized for. */
        public final @org.jetbrains.annotations.Nullable com.beyondsolo.worldboss.WorldBossKind threat;
        public final int threatLevel;
        public float bulk = 1;
        public int crowd = 1;
        public final List<BalanceLab.Hunter> hunters;
        /** Pack rooms actually fought (a whole gate's other rooms are counted from these). */
        public final int rooms;
        public final int[] roomTicks, roomDeaths;
        public int bossTicks, bossDeaths;
        public boolean bossDown;
        public int stalled;
        public double taken, healed, dealt, incoming;
        /** Where the blows that came in went: armour, enchantments, effects (Resistance), hurt time, the Pre hooks' share, absorption, shields. */
        public double armorRed, enchRed, effectRed, invulRed, preIn, preOut, absorbRed, blockedRed;
        public int preHits;
        public int hits;
        public final java.util.Map<String, Double> takenBy = new java.util.HashMap<>(), inBy = new java.util.HashMap<>();
        /** What the creatures were: how many, their health and their blows all told, and the skills pressed. */
        public int foeCount, casts;
        public double foeHealth, foeDamage, bossHealth, bossDamage;

        private final GameTestHelper helper;
        private final List<List<Skill>> rotations = new ArrayList<>();
        private final List<Vec3> spots = new ArrayList<>();
        private final List<Mob> foes = new ArrayList<>();
        /** The chunks this run forced round a great threat's hall ({@link #THREAT_CHUNKS}). */
        private final List<Long> forced = new ArrayList<>();
        private final RandomSource r;
        private final Vec3 middle;
        private int room, clock, walk = 40, tick;
        private final int[] lastSwing;
        private boolean fighting, over;

        private static final java.util.Map<Player, Run> RUNS = new java.util.WeakHashMap<>();

        static Run of(Player p) {
            return RUNS.get(p);
        }

        public Run(GameTestHelper helper, PlayerRank rank, boolean red, int rooms, List<BalanceLab.Hunter> hunters, long seed) {
            this(helper, rank, red, rooms, hunters, seed, null, 0);
        }

        /** A great threat sized for {@code level} on the bench: fought until it falls or {@link #THREAT_CAP}. */
        public Run(GameTestHelper helper, com.beyondsolo.worldboss.WorldBossKind threat, int level, List<BalanceLab.Hunter> hunters, long seed) {
            this(helper, PlayerRank.S, false, 0, hunters, seed, threat, level);
        }

        private Run(GameTestHelper helper, PlayerRank rank, boolean red, int rooms, List<BalanceLab.Hunter> hunters, long seed,
                    @org.jetbrains.annotations.Nullable com.beyondsolo.worldboss.WorldBossKind threat, int threatLevel) {
            this.helper = helper;
            this.threat = threat;
            this.threatLevel = threatLevel;
            this.rank = rank;
            this.red = red;
            this.rooms = rooms;
            this.hunters = hunters;
            this.roomTicks = new int[rooms];
            this.roomDeaths = new int[rooms];
            this.r = RandomSource.create(seed);
            this.lastSwing = new int[hunters.size()];
            this.middle = Vec3.atBottomCenterOf(helper.absolutePos(MIDDLE));
            ServerLevel level = helper.getLevel();
            for (int i = 0; i < hunters.size(); i++) {
                BalanceLab.Hunter p = hunters.get(i);
                double a = i * Math.PI * 2 / Math.max(1, hunters.size());
                Vec3 spot = hunters.size() == 1 ? middle : middle.add(Math.cos(a) * 1.6, 0, Math.sin(a) * 1.6);
                p.moveTo(spot.x, spot.y, spot.z, 0, 0);
                spots.add(spot);
                rotations.add(rotation(p, threat != null));
                level.addNewPlayer(p);
                BENCH.add(p);
                RUNS.put(p, this);
            }
            // a great threat's dashes and leaps can end well past the hall, where the test's chunks stop: it would freeze
            // there mid-move, its health held at the next phase until the run times out
            if (threat != null) {
                int cx = BlockPos.containing(middle).getX() >> 4, cz = BlockPos.containing(middle).getZ() >> 4;
                for (int x = cx - THREAT_CHUNKS; x <= cx + THREAT_CHUNKS; x++) {
                    for (int z = cz - THREAT_CHUNKS; z <= cz + THREAT_CHUNKS; z++) {
                        if (level.getForcedChunks().contains(net.minecraft.world.level.ChunkPos.asLong(x, z))) continue;
                        level.setChunkForced(x, z, true);
                        forced.add(net.minecraft.world.level.ChunkPos.asLong(x, z));
                    }
                }
            }
        }

        /** Advances the run a tick. Returns true once the boss is down (or it stalled). */
        public boolean tick() {
            if (over) return true;
            tick++;
            for (int i = 0; i < hunters.size(); i++) act(i);
            for (var f : foes) if (f instanceof com.beyondsolo.worldboss.ColossalBoss cb) crowd = Math.max(crowd, cb.crowd());
            for (BalanceLab.Hunter p : hunters) {
                if (p.getHealth() > 0 && p.isAlive()) continue;
                // fallen: counted, and up again where it stood
                if (room < rooms) roomDeaths[room]++;
                else bossDeaths++;
                p.deathTime = 0;
                p.setHealth(p.getMaxHealth());
                p.removeAllEffects();
            }
            if (!fighting) {
                if (--walk > 0) return false;
                spawn();
                fighting = true;
                clock = 0;
                return false;
            }
            clock++;
            foes.removeIf(m -> !m.isAlive() || m.isRemoved());
            boolean boss = room >= rooms;
            int cap = boss ? threat != null ? THREAT_CAP : BOSS_CAP : ROOM_CAP;
            if (!foes.isEmpty() && clock < cap) return false;
            if (!foes.isEmpty()) {
                stalled++;
                for (Mob m : foes) m.discard();
                foes.clear();
            }
            if (boss) {
                bossTicks = clock;
                bossDown = clock < cap;
                over = true;
                return true;
            }
            roomTicks[room] = clock;
            room++;
            fighting = false;
            walk = WALK;
            return false;
        }

        /** Takes the hunters off the bench and clears what is left of the fight. */
        public void end() {
            for (Mob m : foes) m.discard();
            foes.clear();
            // whatever else the fight brought (a monarch's army, a ruler's heralds)
            helper.killAllEntitiesOfClass(Mob.class);
            for (BalanceLab.Hunter p : hunters) {
                BENCH.remove(p);
                RUNS.remove(p);
                BalanceLab.release(p);
            }
            for (long c : forced) helper.getLevel().setChunkForced(net.minecraft.world.level.ChunkPos.getX(c), net.minecraft.world.level.ChunkPos.getZ(c), false);
            forced.clear();
        }

        private void spawn() {
            ServerLevel level = helper.getLevel();
            GateTheme theme = GateTheme.of(rank);
            if (room >= rooms && threat != null) {
                com.beyondsolo.worldboss.ColossalBoss boss = com.beyondsolo.worldboss.WorldBossModule.create(level, threat);
                Vec3 at = middle.add(0, 0, 9);
                boss.moveTo(at.x, at.y, at.z, 180, 0);
                boss.setThreatLevel(threatLevel);
                boss.setupStats();
                level.addFreshEntity(boss);
                boss.wakeNow();
                foes.add(boss);
                bulk = boss.bulk();
                bossHealth = boss.getMaxHealth() * bulk;
                bossDamage = boss.getAttributeValue(net.minecraft.world.entity.ai.attributes.Attributes.ATTACK_DAMAGE);
                return;
            }
            if (room >= rooms) {
                GateBossEntity boss = ModEntities.GATE_BOSS.get().create(level);
                boss.configure(rank, BossKind.roll(rank, r), false);
                Vec3 at = middle.add(0, 0, 9);
                boss.moveTo(at.x, at.y, at.z, 180, 0);
                if (red) fury(boss);
                level.addFreshEntity(boss);
                boss.wake();
                foes.add(boss);
                bossHealth = boss.getMaxHealth();
                bossDamage = boss.getAttributeValue(net.minecraft.world.entity.ai.attributes.Attributes.ATTACK_DAMAGE);
                return;
            }
            EnemyRoster.Mix mix = EnemyRoster.random(rank, r);
            int count = theme.packSize + r.nextInt(2) + (r.nextFloat() < 0.4f ? 1 : 0);
            boolean late = room > rooms / 2;
            for (int i = 0; i < count; i++) {
                double a = r.nextDouble() * Math.PI * 2, d = 6 + r.nextDouble() * 5;
                BlockPos p = BlockPos.containing(middle.x + Math.cos(a) * d, middle.y, middle.z + Math.sin(a) * d);
                EntityType<?> type = mix.pick(r);
                Mob mob = Enemies.spawn(level, rank, type, p, Enemies.roll(rank, mix, type, r, i == 0, late), theme.ordinal());
                if (mob == null) continue;
                if (red) fury(mob);
                foes.add(mob);
                foeCount++;
                foeHealth += mob.getMaxHealth();
                var bite = mob.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.ATTACK_DAMAGE);
                foeDamage += bite == null ? 0 : bite.getValue();
            }
        }

        /** A red gate's creatures: a quarter more health, a sixth more bite ({@code redgate.RedGates}). */
        private static void fury(Mob mob) {
            var hp = mob.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.MAX_HEALTH);
            hp.addPermanentModifier(new net.minecraft.world.entity.ai.attributes.AttributeModifier(
                    com.beyondsolo.BeyondSolo.id("bench_fury_health"), 0.25, net.minecraft.world.entity.ai.attributes.AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL));
            var dmg = mob.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.ATTACK_DAMAGE);
            if (dmg != null) dmg.addPermanentModifier(new net.minecraft.world.entity.ai.attributes.AttributeModifier(
                    com.beyondsolo.BeyondSolo.id("bench_fury_damage"), 0.15, net.minecraft.world.entity.ai.attributes.AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL));
            mob.setHealth(mob.getMaxHealth());
        }

        private void act(int i) {
            BalanceLab.Hunter p = hunters.get(i);
            p.doTick();
            // a player's hurt time runs down in ServerPlayer.tick, which a fake player skips: without this, the first blow's
            // hurt time would never end and every later blow no bigger than it would glance off
            if (p.invulnerableTime > 0) p.invulnerableTime--;
            if (p.getHealth() <= 0) return;
            Vec3 spot = spots.get(i);
            if (p.position().distanceToSqr(spot) > 4) p.moveTo(spot.x, spot.y, spot.z, p.getYRot(), p.getXRot());
            // eats when it gets hungry, as anyone would between blows
            if (p.getFoodData().getFoodLevel() < 14) p.getFoodData().setFoodLevel(20);
            LivingEntity foe = null;
            double best = Double.MAX_VALUE;
            for (Mob m : foes) {
                if (!m.isAlive()) continue;
                double d = m.distanceToSqr(p);
                if (d < best) {
                    best = d;
                    foe = m;
                }
            }
            if (foe == null) return;
            boolean bow = p.getMainHandItem().getItem() instanceof BowItem;
            // nothing in reach for a while: walk at the nearest (inside the hall)
            if (!bow && best > 16 && tick - lastSwing[i] > 60) {
                Vec3 step = foe.position().subtract(p.position()).multiply(1, 0, 1).normalize().scale(0.22);
                Vec3 next = p.position().add(step);
                if (next.distanceTo(middle) < 14) {
                    spots.set(i, next);
                    p.moveTo(next.x, next.y, next.z, p.getYRot(), p.getXRot());
                }
            }
            Vec3 look = bow ? foe.position().add(0, foe.getBbHeight() * 0.5, 0) : foe.position();
            p.lookAt(EntityAnchorArgument.Anchor.EYES, look);
            p.setYHeadRot(p.getYRot());
            p.setYBodyRot(p.getYRot());
            if ((tick + i * 3) % 10 == 0 && press(p, rotations.get(i))) casts++;
            if (bow) loose(p);
            else if (sweep(p)) lastSwing[i] = tick;
        }

        /** Presses the first skill in the rotation that is ready (or that a second press would set off). */
        private static boolean press(BalanceLab.Hunter p, List<Skill> rotation) {
            long now = p.level().getGameTime();
            for (Skill s : rotation) {
                if (SkillAPI.get(p).cooldownLeft(s.path(), now) > 0 && s.recast() == null) continue;
                if (SkillAPI.cast(p, s)) return true;
            }
            return false;
        }

        /** A full swing lands on up to three creatures in front, each at full strength, the way a sweep does. */
        private boolean sweep(BalanceLab.Hunter p) {
            if (p.getAttackStrengthScale(0.5f) < 1f) return false;
            Vec3 facing = Vec3.directionFromRotation(0, p.getYRot());
            List<Mob> struck = new ArrayList<>();
            for (Mob m : foes) {
                if (!m.isAlive()) continue;
                Vec3 to = m.position().subtract(p.position()).multiply(1, 0, 1);
                if (to.horizontalDistance() > 3.0 + m.getBbWidth() / 2) continue;
                if (to.lengthSqr() > 0.01 && to.normalize().dot(facing) < 0.5) continue;
                struck.add(m);
            }
            if (struck.isEmpty()) return false;
            struck.sort(java.util.Comparator.comparingDouble(m -> m.distanceToSqr(p)));
            for (Mob m : struck.subList(0, Math.min(3, struck.size()))) {
                p.ready();
                p.attack(m);
            }
            p.swing(InteractionHand.MAIN_HAND);
            return true;
        }

        /** Draws the bow for a full second and looses. */
        private static void loose(BalanceLab.Hunter p) {
            if (p.getInventory().countItem(Items.ARROW) < 16) p.getInventory().add(new ItemStack(Items.ARROW, 64));
            if (!p.isUsingItem()) {
                p.startUsingItem(InteractionHand.MAIN_HAND);
            } else if (p.getTicksUsingItem() >= 20) {
                p.releaseUsingItem();
            }
        }
    }

    /** One line about a run: time a room, the boss's time, deaths, the whole gate's time and deaths from them. */
    public static String describe(Run run, String who) {
        if (run.threat != null) {
            double fought = Math.max(1, run.bossTicks / 20.0);
            return String.format("BENCH %s vs %s@%d felled=%.0fs%s deaths=%d | dps=%.0f in/s=%.0f hits/s=%.1f taken/s=%.0f healed/s=%.0f casts=%d | hp=%.0f bulk=%.2f crowd=%d bite=%.0f",
                    who, run.threat.id, run.threatLevel, run.bossTicks / 20.0, run.bossDown ? "" : "(up)", run.bossDeaths,
                    run.dealt * run.bulk * (1 + com.beyondsolo.worldboss.ColossalBoss.CROWD_SHARE * (run.crowd - 1)) / fought, run.incoming / fought, run.hits / fought, run.taken / fought, run.healed / fought, run.casts,
                    run.bossHealth, run.bulk, run.crowd, run.bossDamage) + breakdown(run) + types(run);
        }
        GateTheme theme = GateTheme.of(run.rank);
        double room = 0;
        int deaths = 0;
        for (int i = 0; i < run.rooms; i++) {
            room += run.roomTicks[i] / 20.0;
            deaths += run.roomDeaths[i];
        }
        room /= Math.max(1, run.rooms);
        double gate = room * theme.rooms + run.bossTicks / 20.0;
        double gateDeaths = deaths * (double) theme.rooms / Math.max(1, run.rooms) + run.bossDeaths;
        double fought = 0;
        for (int i = 0; i < run.rooms; i++) fought += run.roomTicks[i] / 20.0;
        fought += run.bossTicks / 20.0;
        return String.format("BENCH %s %s%s room=%.0fs boss=%.0fs%s deaths/room=%.2f bossDeaths=%d gate=%.0fs gateDeaths=%.1f stalled=%d"
                        + " | dps=%.0f in/s=%.0f hits/s=%.1f taken/s=%.0f healed/s=%.0f casts=%d | foes=%d hp=%.0f bite=%.0f boss hp=%.0f bite=%.0f",
                who, run.red ? "red " : "", run.rank, room, run.bossTicks / 20.0, run.bossDown ? "" : "(up)",
                deaths / (double) Math.max(1, run.rooms), run.bossDeaths, gate, gateDeaths, run.stalled,
                run.dealt / Math.max(1, fought), run.incoming / Math.max(1, fought), run.hits / Math.max(1, fought), run.taken / Math.max(1, fought), run.healed / Math.max(1, fought), run.casts,
                run.foeCount, run.foeHealth / Math.max(1, run.foeCount), run.foeDamage / Math.max(1, run.foeCount), run.bossHealth, run.bossDamage)
                + breakdown(run) + types(run);
    }

    private static String breakdown(Run run) {
        return String.format(" | of in: rejected=%.0f%% (%d of %d blows reach Pre) invul=%.0f%% armor=%.0f%% ench=%.0f%% fx=%.0f%% preIn=%.0f%% preOut=%.0f%% absorb=%.0f%% taken=%.1f%%",
                pct(run.incoming - run.preIn - run.armorRed - run.enchRed - run.effectRed - run.invulRed, run.incoming), run.preHits, run.hits,
                pct(run.invulRed, run.incoming), pct(run.armorRed, run.incoming), pct(run.enchRed, run.incoming), pct(run.effectRed, run.incoming),
                pct(run.preIn, run.incoming), pct(run.preOut, run.incoming), pct(run.absorbRed, run.incoming), pct(run.taken, run.incoming));
    }

    private static String kindOf(net.minecraft.world.damagesource.DamageSource src) {
        String who = src.getEntity() == null ? "-" : net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE.getKey(src.getEntity().getType()).getPath();
        if (src.getEntity() instanceof Player) who = "player";
        return src.getMsgId() + (src.is(net.minecraft.tags.DamageTypeTags.BYPASSES_ARMOR) ? "[BA]" : "") + "@" + who
                + (src.getDirectEntity() != null && src.getDirectEntity() != src.getEntity() ? "~" + net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE.getKey(src.getDirectEntity().getType()).getPath() : "");
    }

    private static String types(Run run) {
        StringBuilder b = new StringBuilder(" | by kind:");
        run.takenBy.entrySet().stream().sorted((x, y) -> Double.compare(y.getValue(), x.getValue())).limit(6)
                .forEach(en -> b.append(String.format(" %s=%.0f%%(in %.0f%%)", en.getKey(), pct(en.getValue(), run.taken), pct(run.inBy.getOrDefault(en.getKey(), 0d), run.incoming))));
        return b.toString();
    }

    private static double pct(double part, double whole) {
        return whole <= 0 ? 0 : 100 * part / whole;
    }

    /** A party's name for the log: its subclasses and level. */
    public static String who(List<BalanceLab.Hunter> hunters) {
        StringBuilder b = new StringBuilder();
        for (BalanceLab.Hunter p : hunters) {
            if (!b.isEmpty()) b.append('+');
            Subclass sub = JobAPI.subclass(p);
            PlayerClass cls = SystemAPI.get(p).playerClass();
            b.append(sub != null ? sub.key() : cls.name().toLowerCase());
        }
        return b + " L" + SystemAPI.get(hunters.get(0)).level();
    }

    private GateBench() {}
}
