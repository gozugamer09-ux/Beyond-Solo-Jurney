package com.beyondsolo.skill;

import com.beyondsolo.BeyondSolo;
import com.beyondsolo.combat.Buildups;
import com.beyondsolo.combat.Statuses;
import com.beyondsolo.network.SkillFxPayload.Kind;
import com.beyondsolo.system.PlayerClass;
import com.beyondsolo.system.PlayerRank;
import com.beyondsolo.system.Stat;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.living.LivingChangeTargetEvent;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import static com.beyondsolo.skill.SkillActions.canHit;
import static com.beyondsolo.skill.SkillActions.f;
import static com.beyondsolo.skill.SubclassKit.*;

/**
 * The assassin's second set of skills, before and after the job change: a blade driven through from behind, caltrops
 * strewn underfoot, three cuts that keep bleeding, a smoke bomb that hides everyone inside it, razor wire thrown round
 * a crowd and pulled tight, and a passive that turns every kill into time won back. Same shape as {@link SharedSkills}.
 *
 * <p>No circles: what is seen is the point coming out the other side, iron on the ground, the cuts in the air, smoke
 * rolling out, wire.</p>
 */
@EventBusSubscriber(modid = BeyondSolo.MOD_ID)
public final class AssassinSkills {
    public static final Skill BLINDSIDE = active("blindside", PlayerRank.E, 5, 0xB8B0D8, 8, 120, 70,
            AssassinSkills::blindside, (l, t) -> a(f(blindsideDamage(l, t)), f(AssassinSkills.BEHIND_TIMES)));
    public static final Skill CALTROPS = active("caltrops", PlayerRank.D, 9, 0x9AA4B0, 10, 240, 140,
            AssassinSkills::caltrops, (l, t) -> a(f(caltropTicks(l) / 20f), f(caltropDamage(l, t))));
    public static final Skill LACERATE = active("lacerate", PlayerRank.C, 12, 0xD04A5A, 12, 160, 90,
            AssassinSkills::lacerate, (l, t) -> a(f(cutDamage(l, t)), f(cutBleed(l))));
    public static final Skill SMOKE_BOMB = active("smoke_bomb", PlayerRank.C, 18, 0x8A8F9A, 12, 500, 300,
            AssassinSkills::smokeBomb, (l, t) -> a(f(smokeTicks(l) / 20f)));
    public static final Skill COLD_BLOOD = passive("cold_blood", PlayerRank.C, 22, 0x7FB8D8,
            (l, t) -> a(f(coldShare(l))));
    public static final Skill RAZOR_WEB = active("razor_web", PlayerRank.B, 24, 0xD8E0F0, 22, 400, 260,
            AssassinSkills::razorWeb, (l, t) -> a(f(webTargets(l)), f(webDamage(l, t))));

    static {
        BLINDSIDE.element(SkillElement.SHADOW);
        CALTROPS.element(SkillElement.PHYSICAL);
        LACERATE.element(SkillElement.PHYSICAL);
        SMOKE_BOMB.element(SkillElement.AIR);
        COLD_BLOOD.element(SkillElement.WATER);
        RAZOR_WEB.element(SkillElement.PHYSICAL);
    }

    // ================================================================ numbers

    /** Blindside from behind: how many times the blow, and against a boss or an elite. */
    public static final float BEHIND_TIMES = 2f, BEHIND_TOUGH = 1.5f;
    /** How far round the caltrops lie, and the ticks they fly before they land. */
    public static final float CALTROP_RADIUS = 2.6f;
    public static final int CALTROP_FLIGHT = 6;
    /** Ticks between Lacerate's three cuts. */
    public static final int CUT_GAP = 3;
    public static final double SMOKE_RADIUS = 4;
    public static final double WEB_REACH = 9;
    /** Ticks the wire hangs slack before it is pulled tight. */
    public static final int WEB_SNAP = 12;
    /** At most this much of each cooldown falls away on a kill, in ticks. */
    static final int COLD_CAP = 60;

    public static float blindsideDamage(int l, int t) { return 4.5f * m(l, t); }
    public static int caltropTicks(int l) { return 120 + 8 * l; }
    public static float caltropDamage(int l, int t) { return 1.5f * m(l, t); }
    public static float cutDamage(int l, int t) { return 2f * m(l, t); }
    /** Bleed buildup each cut leaves (a full bar bleeds a tenth of the creature's health away). */
    public static float cutBleed(int l) { return 10 + 1.5f * l; }
    public static int smokeTicks(int l) { return 80 + 6 * l; }
    /** Percent of what is left of each cooldown a kill takes off. */
    public static float coldShare(int l) { return 10 + 1.5f * l; }
    public static int webTargets(int l) { return Math.min(8, 3 + l / 2); }
    public static float webDamage(int l, int t) { return 6 * m(l, t); }

    // ================================================================ Blindside

    /** A blade driven through the foe in front: from behind, twice as hard (half again on a boss). */
    static boolean blindside(ServerPlayer p, Skill s, int l) {
        LivingEntity target = SkillActions.aim(p, 4.5, x -> canHit(p, x));
        if (target == null) target = nearest(cone(p, 3.5, 0.5), p);
        if (target == null) return false;
        boolean behind = SkillHooks.fromBehind(p, target);
        float dmg = blindsideDamage(l, tier(p)) + stat(p, Stat.AGI, 0.15f);
        if (behind) dmg *= Statuses.tough(target) ? BEHIND_TOUGH : BEHIND_TIMES;
        // the point comes out the far side: drawn through the middle of the body, as long as it is wide
        fx(p, Kind.STAB, s.color(), target.position().add(0, target.getBbHeight() * 0.55, 0), target.getBbWidth(), behind ? 1 : 0);
        hit(p, s, target, dmg);
        sound(target, SoundEvents.TRIDENT_HIT, 0.8f, behind ? 0.8f : 1.3f);
        if (behind) sound(target, SoundEvents.PLAYER_ATTACK_CRIT, 1f, 0.7f);
        return true;
    }

    private static LivingEntity nearest(List<LivingEntity> list, Entity to) {
        return list.stream().min(Comparator.comparingDouble(e -> e.distanceToSqr(to))).orElse(null);
    }

    // ================================================================ Caltrops

    /** Iron caltrops strewn where the assassin looks: what walks on them is cut every second and slowed. */
    static boolean caltrops(ServerPlayer p, Skill s, int l) {
        Vec3 at = aimGround(p, 9);
        int ticks = caltropTicks(l);
        fx(p, Kind.CALTROPS, s.color(), at, CALTROP_RADIUS, ticks);
        sound(p, SoundEvents.CHAIN_FALL, 0.9f, 1.4f);
        float dmg = caltropDamage(l, tier(p)) + stat(p, Stat.AGI, 0.05f);
        later(p, CALTROP_FLIGHT, () -> sound(p.serverLevel(), at, SoundEvents.CHAIN_PLACE, 0.8f, 1.6f));
        for (int t = CALTROP_FLIGHT; t < ticks; t += 20) {
            later(p, t, () -> {
                for (LivingEntity e : foes(p, at, CALTROP_RADIUS + 1)) {
                    // only what stands on them: the flat distance, on the ground, near their height
                    double dx = e.getX() - at.x, dz = e.getZ() - at.z;
                    if (dx * dx + dz * dz > CALTROP_RADIUS * CALTROP_RADIUS || !e.onGround() || Math.abs(e.getY() - at.y) > 1.2) continue;
                    RangerPath.unmoved(e, () -> hit(p, s, e, dmg));
                    e.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, 30, Statuses.tough(e) ? 0 : 1));
                }
            });
        }
        return true;
    }

    // ================================================================ Lacerate

    /** Three quick cuts at what is in front, each leaving it bleeding: enough of them and the wound bursts. */
    static boolean lacerate(ServerPlayer p, Skill s, int l) {
        List<LivingEntity> struck = cone(p, 3.6, 0.45);
        if (struck.isEmpty()) return false;
        LivingEntity first = nearest(struck, p);
        fx(p, Kind.CUTS, s.color(), first.position().add(0, first.getBbHeight() * 0.55, 0), Math.max(1, first.getBbWidth()), CUT_GAP);
        float dmg = cutDamage(l, tier(p)) + stat(p, Stat.AGI, 0.06f);
        float bleed = cutBleed(l);
        for (int i = 0; i < 3; i++) {
            int n = i;
            later(p, i * CUT_GAP, () -> {
                for (LivingEntity e : struck) {
                    if (!e.isAlive() || !canHit(p, e) || e.distanceTo(p) > 5.5) continue;
                    RangerPath.unmoved(e, () -> hit(p, s, e, dmg));
                    Buildups.add(e, Buildups.BLOOD, bleed, p);
                }
                sound(p, SoundEvents.PLAYER_ATTACK_SWEEP, 0.7f, 1.3f + 0.15f * n);
            });
        }
        return true;
    }

    // ================================================================ Smoke Bomb

    /** A cloud standing: where, until when. Server thread only. */
    private record Smoke(ResourceKey<Level> level, Vec3 at, long until) {
        boolean hides(Entity e) {
            if (e.level().dimension() != level || e.level().getGameTime() >= until) return false;
            double dx = e.getX() - at.x, dz = e.getZ() - at.z;
            return dx * dx + dz * dz <= SMOKE_RADIUS * SMOKE_RADIUS && e.getY() > at.y - 2 && e.getY() < at.y + 4;
        }
    }

    private static final List<Smoke> SMOKES = new ArrayList<>();

    /**
     * A smoke bomb smashed at the feet: while the cloud stands, creatures in it lose their prey and nothing outside can
     * pick out anyone inside. Bosses and elites see through it.
     */
    static boolean smokeBomb(ServerPlayer p, Skill s, int l) {
        Vec3 at = p.position();
        int ticks = smokeTicks(l);
        long now = p.level().getGameTime();
        SMOKES.removeIf(c -> now >= c.until);
        Smoke smoke = new Smoke(p.level().dimension(), at, now + ticks);
        SMOKES.add(smoke);
        fx(p, Kind.SMOKE, s.color(), at, (float) SMOKE_RADIUS, ticks);
        sound(p, SoundEvents.SPLASH_POTION_BREAK, 1f, 0.6f);
        sound(p, SoundEvents.FIRECHARGE_USE, 0.6f, 0.5f);
        repeat(p, ticks, 5, () -> blind(p, smoke));
        return true;
    }

    /** Creatures in the cloud, or hunting someone in it, lose their prey. */
    private static void blind(ServerPlayer p, Smoke smoke) {
        for (Mob m : p.level().getEntitiesOfClass(Mob.class, new AABB(smoke.at, smoke.at).inflate(SMOKE_RADIUS + 24))) {
            LivingEntity prey = m.getTarget();
            if (prey instanceof Player && !Statuses.tough(m) && (smoke.hides(m) || smoke.hides(prey))) m.setTarget(null);
        }
    }

    /** Whether a cloud hides {@code e} now. Public for the game tests. */
    public static boolean hidden(Entity e) {
        if (SMOKES.isEmpty()) return false;
        long now = e.level().getGameTime();
        SMOKES.removeIf(c -> c.level == e.level().dimension() && now >= c.until);
        for (Smoke c : SMOKES) if (c.hides(e)) return true;
        return false;
    }

    @SubscribeEvent
    static void onTarget(LivingChangeTargetEvent event) {
        if (event.getEntity().level().isClientSide || !(event.getNewAboutToBeSetTarget() instanceof Player prey)) return;
        LivingEntity hunter = event.getEntity();
        if (!Statuses.tough(hunter) && (hidden(prey) || hidden(hunter))) event.setCanceled(true);
    }

    // ================================================================ Cold Blood

    /** Cold Blood: every kill takes a share of what is left off each cooldown (up to three seconds a skill). */
    @SubscribeEvent
    static void onKill(LivingDeathEvent event) {
        if (!(event.getSource().getEntity() instanceof ServerPlayer p) || event.getEntity() == p || !p.isAlive()) return;
        int l = SkillAPI.level(p, COLD_BLOOD);
        if (l <= 0) return;
        SkillData data = SkillAPI.get(p);
        long now = p.level().getGameTime();
        boolean any = false;
        for (String path : data.known().keySet()) {
            long left = data.cooldownLeft(path, now);
            if (left <= 0) continue;
            data.shorten(path, now, Math.min(COLD_CAP, Math.round(left * coldShare(l) / 100f)));
            any = true;
        }
        if (any) SkillAPI.sync(p);
    }

    // ================================================================ Razor Web

    /**
     * Razor wire thrown round the foes nearest the assassin, then pulled tight: it cuts them, drags them in and holds
     * them a moment. Bosses and elites are only slowed.
     */
    static boolean razorWeb(ServerPlayer p, Skill s, int l) {
        List<LivingEntity> caught = foes(p, p.position(), WEB_REACH).stream()
                .filter(p::hasLineOfSight)
                .sorted(Comparator.comparingDouble(e -> e.distanceToSqr(p)))
                .limit(webTargets(l))
                .toList();
        if (caught.isEmpty()) return false;
        // a wire out to each of them, a loop round its middle
        for (LivingEntity e : caught) fx(p, Kind.WEB, s.color(), e.position().add(0, e.getBbHeight() * 0.5, 0), e.getBbWidth(), WEB_SNAP);
        sound(p, SoundEvents.TRIPWIRE_ATTACH, 1f, 1.4f);
        sound(p, SoundEvents.CROSSBOW_LOADING_MIDDLE.value(), 0.8f, 1.5f);
        float dmg = webDamage(l, tier(p)) + stat(p, Stat.AGI, 0.2f);
        later(p, WEB_SNAP, () -> {
            Vec3 hub = p.position();
            for (LivingEntity e : caught) {
                if (!e.isAlive() || !canHit(p, e) || e.distanceTo(p) > WEB_REACH + 4) continue;
                hit(p, s, e, dmg);
                if (Statuses.tough(e)) {
                    e.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, 30, 1));
                } else {
                    Vec3 away = flat(e.position().subtract(hub), e);
                    pull(e, hub.add(away.scale(2 + e.getBbWidth() / 2)), 1.2);
                    SubclassActions.stun(e, 30);
                }
            }
            sound(p, SoundEvents.TRIPWIRE_CLICK_ON, 1f, 0.6f);
            sound(p, SoundEvents.PLAYER_ATTACK_SWEEP, 1f, 0.7f);
        });
        return true;
    }

    // ================================================================ builders

    private static Skill active(String path, PlayerRank grade, int unlock, int color, float mana, int cooldown, int cooldownAtMax,
                                Skill.Action action, Skill.Args args) {
        return Skills.add(new Skill(path, Skill.Kind.ACTIVE, PlayerClass.ASSASSIN, grade, unlock, false, color, mana, cooldown, cooldownAtMax, action, args));
    }

    private static Skill passive(String path, PlayerRank grade, int unlock, int color, Skill.Args args) {
        return Skills.add(new Skill(path, Skill.Kind.PASSIVE, PlayerClass.ASSASSIN, grade, unlock, false, color, 0, 0, 0, null, args));
    }

    /** Touch the class so its skills are registered. */
    static void init() {}

    private AssassinSkills() {}
}
