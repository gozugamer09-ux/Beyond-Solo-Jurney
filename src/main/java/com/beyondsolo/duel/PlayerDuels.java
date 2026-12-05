package com.beyondsolo.duel;

import com.beyondsolo.BeyondSolo;
import com.beyondsolo.combat.BuildupType;
import com.beyondsolo.combat.Buildups;
import com.beyondsolo.network.DuelActionPayload;
import com.beyondsolo.network.DuelPayload;
import com.beyondsolo.network.PartySyncPayload;
import com.beyondsolo.news.HunterNews;
import com.beyondsolo.notify.Notifications;
import com.beyondsolo.notify.SystemNotification;
import com.beyondsolo.party.Parties;
import com.beyondsolo.system.Balance;
import com.beyondsolo.system.SystemAPI;
import com.beyondsolo.system.SystemData;
import com.beyondsolo.util.OnlinePlayers;
import com.beyondsolo.util.ServerScheduler;
import net.minecraft.ChatFormatting;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.util.Mth;
import net.minecraft.world.effect.MobEffectCategory;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.living.LivingHealEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Duels between hunters: one challenges another ({@code /duel challenge}, the DUELS page of the System window), the
 * other accepts or declines (in chat or on the page; a challenge lapses after {@link #CHALLENGE_SECONDS}), and they
 * fight in a ring marked out between them.
 *
 * <p><b>The ring.</b> {@code duel.ringRadius} round the point between them; each is set down on their side of it, facing
 * the other, a count of three, the bell. Nobody comes between them: no blow of a third party (another hunter, their
 * shadows, a monster) lands on either of them, and monsters that come for them are put out. Standing outside the ring for
 * {@code duel.outsideSeconds} forfeits; the time running out ({@code duel.timeLimitSeconds}) is a draw; leaving the
 * world or the game forfeits; {@code /duel yield} gives up.</p>
 *
 * <p><b>The fight.</b> While the bell has rung, each is the other's foe: every skill, weapon art, shadow, beast and
 * summon that seeks out monsters seeks out the rival and what is theirs ({@link #foes}), and nothing meant for allies
 * (heals, shields, blessings) reaches the rival ({@link #rivals}), party or not. The server's PvP setting and teams
 * don't stand in the way (a mixin on {@code ServerPlayer#canHarmPlayer}). A hunter's blows are made for monsters many
 * times a hunter's health, so between duelists every blow the rival's side lands is {@link #depth} times smaller
 * ({@link Balance#duelDepth}), past a shield; their heals shrink with it ({@link Balance#DUEL_HEALING}): a duel is the
 * same fight drawn out to a real one, and no blow ends it at once.</p>
 *
 * <p><b>The end.</b> Nobody dies: a blow that would kill either of them ends it with the other the winner (totems and
 * death refusals are never needed). Both are helped back up (to at least 30% health) and lose what the duel left on
 * them (burns, poisons, curses, fire). The result goes on both hunters' records ({@code beyondsolo:pvp_duels}: wins,
 * losses, draws, streaks) and in the hunter news. Kept in memory only: a server that stops mid-duel calls it off.</p>
 */
@EventBusSubscriber(modid = BeyondSolo.MOD_ID)
public final class PlayerDuels {
    public static final String KEY = "duel.beyondsolo.pvp.";
    /** Seconds a challenge stands before it lapses. */
    public static final int CHALLENGE_SECONDS = 60;
    /** How near the two must be to begin (blocks): the ring is marked out between them. */
    public static final double REACH = 32;
    /** The rival's colour: their side of the bar, the ring. */
    public static final int RIVAL = 0xFF4D5E;
    /** How much health each is left with at least once it is over. */
    public static final float HELPED_UP = 0.3f;

    /** Both duelists of each duel under way (or just over, while its result shows). */
    private static final Map<UUID, PlayerDuel> RUNNING = new HashMap<>();

    private record Challenge(UUID from, String name, int expires) {}

    /** Challenges standing, by the hunter challenged, oldest first. */
    private static final Map<UUID, LinkedHashMap<UUID, Challenge>> CHALLENGES = new HashMap<>();

    /** What an action came to: done, or why not (a chat line, or the DUELS page's toast). */
    public record Outcome(boolean ok, Component message) {}

    static Outcome yes(String key, Object... args) {
        return new Outcome(true, Component.translatable(KEY + "outcome." + key, args));
    }

    static Outcome no(String key, Object... args) {
        return new Outcome(false, Component.translatable(KEY + "outcome." + key, args));
    }

    static Component t(String key, Object... args) {
        return Component.translatable(KEY + key, args);
    }

    public static PvpRecord record(Player p) {
        return p.getData(DuelModule.PVP_RECORD);
    }

    static long now(MinecraftServer server) {
        return server.overworld().getGameTime();
    }

    static Component name(String name) {
        return Component.literal(name).withStyle(ChatFormatting.AQUA);
    }

    // ================================================================ who stands against whom

    /** The duel a hunter is in (under way, or just over while its result shows), or null. */
    @Nullable
    public static PlayerDuel running(@Nullable UUID hunter) {
        return hunter == null || RUNNING.isEmpty() ? null : RUNNING.get(hunter);
    }

    public static Collection<PlayerDuel> all() {
        return Collections.unmodifiableCollection(new LinkedHashSet<>(RUNNING.values()));
    }

    /**
     * True while the hunters behind {@code a} and {@code b} (the hunters themselves, or their shadows, beasts, summons
     * and arrows) fight each other in a duel: their blows, skills and summons may land on each other.
     */
    public static boolean foes(@Nullable Entity a, @Nullable Entity b) {
        if (RUNNING.isEmpty() || a == null || b == null) return false;
        return foes(Parties.culprit(a), Parties.culprit(b));
    }

    public static boolean foes(@Nullable UUID x, @Nullable UUID y) {
        if (RUNNING.isEmpty() || x == null || y == null || x.equals(y)) return false;
        PlayerDuel d = RUNNING.get(x);
        return d != null && d.fighting() && !d.settled && d.has(y);
    }

    /**
     * True while two hunters are matched in a duel (from the count to the end): nothing meant for allies (heals,
     * shields, blessings, auras) reaches the other, party or not.
     */
    public static boolean rivals(@Nullable Entity a, @Nullable Entity b) {
        if (RUNNING.isEmpty() || a == null || b == null) return false;
        return rivals(Parties.culprit(a), Parties.culprit(b));
    }

    public static boolean rivals(@Nullable UUID x, @Nullable UUID y) {
        if (RUNNING.isEmpty() || x == null || y == null || x.equals(y)) return false;
        PlayerDuel d = RUNNING.get(x);
        return d != null && d.phase != Duel.Phase.OVER && d.has(y);
    }

    /** True while a hunter fights a duel (the bell has rung, it is not over). */
    public static boolean fighting(@Nullable Entity e) {
        if (RUNNING.isEmpty() || !(e instanceof Player)) return false;
        PlayerDuel d = RUNNING.get(e.getUUID());
        return d != null && d.fighting() && !d.settled;
    }

    /** The other hunter of a duel being fought, if they are on the server. */
    @Nullable
    public static ServerPlayer rivalOf(ServerPlayer p) {
        PlayerDuel d = running(p.getUUID());
        if (d == null || !d.fighting() || d.settled) return null;
        ServerPlayer o = OnlinePlayers.get(p.server, d.other(p.getUUID()));
        return o != null && o.isAlive() && o.level() == p.level() ? o : null;
    }

    /** How many times smaller a blow lands between two hunters of these levels in a duel ({@link Balance#duelDepth}). */
    public static double depth(float levelA, float levelB) {
        return Math.max(1, Balance.duelDepth(Math.max(levelA, levelB)) * DuelConfig.pvpDepth());
    }

    static float level(ServerPlayer p) {
        SystemData d = SystemAPI.get(p);
        return d.isAwakened() ? Balance.powerLevel(d) : 1f;
    }

    // ================================================================ challenges

    /** Why a hunter can't take up a duel now ({@code KEY + outcome.busy.<self|other>.<key>}), or null. */
    @Nullable
    static String busy(ServerPlayer p) {
        if (!p.isAlive() || p.isSpectator() || p.isCreative()) return "unfit";
        // one just over (its result still showing) is no bar to a rematch
        PlayerDuel d = running(p.getUUID());
        if (d != null && d.phase != Duel.Phase.OVER) return "dueling";
        Duel n = Duels.running(p.getUUID());
        if (n != null && n.phase != Duel.Phase.OVER) return "dueling";
        if (p.isSleeping() || p.isPassenger()) return "unfit";
        if (Parties.place(p).kind() != PartySyncPayload.WORLD) return "away";
        return null;
    }

    /** {@code from} challenges {@code to}: the challenge stands for {@link #CHALLENGE_SECONDS}, one out at a time. */
    public static Outcome challenge(ServerPlayer from, ServerPlayer to) {
        if (to == from || to.getUUID().equals(from.getUUID())) return no("self");
        String why = busy(from);
        if (why != null) return no("busy.self." + why);
        why = busy(to);
        if (why != null) return no("busy.other." + why, to.getDisplayName());
        if (from.level() != to.level() || from.distanceTo(to) > REACH) return no("far", to.getDisplayName(), (int) REACH);
        // they challenged first: this is a yes
        if (standing(from, to.getUUID()) != null) return accept(from, to.getUUID());
        withdraw(from, null);
        int expires = from.server.getTickCount() + CHALLENGE_SECONDS * 20;
        LinkedHashMap<UUID, Challenge> map = CHALLENGES.computeIfAbsent(to.getUUID(), k -> new LinkedHashMap<>());
        map.put(from.getUUID(), new Challenge(from.getUUID(), from.getGameProfile().getName(), expires));

        // the challenge: a line in chat they can click (it works with or without the System), and a pop-up
        String n = from.getGameProfile().getName();
        MutableComponent line = t("challenged", name(n), CHALLENGE_SECONDS).copy().withStyle(ChatFormatting.GRAY)
                .append(" ").append(button("accept", ChatFormatting.GREEN, "/duel accept " + n))
                .append(" ").append(button("decline", ChatFormatting.RED, "/duel decline " + n));
        to.sendSystemMessage(tag().append(line));
        Notifications.send(to, SystemNotification.of(SystemNotification.Kind.QUEST, t("notify.title"), t("notify.challenged", n)));
        to.playNotifySound(SoundEvents.ARMOR_EQUIP_CHAIN.value(), SoundSource.PLAYERS, 1f, 0.8f);
        syncPage(to, null);
        return yes("sent", to.getDisplayName(), CHALLENGE_SECONDS);
    }

    /** Accepts the challenge from {@code from} (null: the newest one): the duel begins. */
    public static Outcome accept(ServerPlayer to, @Nullable UUID from) {
        Challenge c = pick(to, from);
        if (c == null) return no(from == null || from.equals(new UUID(0, 0)) ? "accept.none" : "accept.expired");
        ServerPlayer challenger = OnlinePlayers.get(to.server, c.from);
        if (challenger == null) {
            take(to, c.from);
            return no("gone", Component.literal(c.name));
        }
        // not now (too far, busy): the challenge stands, to be taken up once it can be
        String why = busy(to);
        if (why != null) return no("busy.self." + why);
        why = busy(challenger);
        if (why != null) return no("busy.other." + why, challenger.getDisplayName());
        if (challenger.level() != to.level() || challenger.distanceTo(to) > REACH) return no("far", challenger.getDisplayName(), (int) REACH);
        take(to, c.from);
        begin(challenger, to);
        return yes("accepted", challenger.getDisplayName());
    }

    /** Turns down the challenge from {@code from} (null: the newest one). */
    public static Outcome decline(ServerPlayer to, @Nullable UUID from) {
        Challenge c = take(to, from);
        if (c == null) return no(from == null || from.equals(new UUID(0, 0)) ? "accept.none" : "accept.expired");
        ServerPlayer challenger = OnlinePlayers.get(to.server, c.from);
        if (challenger != null) {
            inform(challenger, t("declined.other", to.getDisplayName()));
            syncPage(challenger, null);
        }
        syncPage(to, null);
        return yes("declined", Component.literal(c.name));
    }

    /** Withdraws the hunter's challenge standing. */
    public static Outcome cancel(ServerPlayer from) {
        String to = withdraw(from, t("withdrawn.other", from.getDisplayName()));
        return to == null ? no("cancel.none") : yes("cancelled", Component.literal(to));
    }

    /** Gives up the duel under way (in the count, it is called off). */
    public static Outcome giveUp(ServerPlayer p) {
        PlayerDuel d = running(p.getUUID());
        if (d == null || d.phase == Duel.Phase.OVER) return no("yield.none");
        if (d.phase == Duel.Phase.COUNTDOWN) {
            finish(p.server, d, null, PlayerDuel.End.CALLED_OFF);
            return yes("called_off", Component.literal(d.name(d.other(p.getUUID()))));
        }
        finish(p.server, d, d.other(p.getUUID()), PlayerDuel.End.YIELDED);
        return yes("yielded", Component.literal(d.name(d.other(p.getUUID()))));
    }

    /** A button on the DUELS page: does it and tells the page how it went. */
    public static void handle(ServerPlayer p, DuelActionPayload a) {
        Outcome out = switch (a.action()) {
            case DuelActionPayload.CHALLENGE -> {
                ServerPlayer to = OnlinePlayers.get(p.server, a.target());
                yield to == null ? no("offline") : challenge(p, to);
            }
            case DuelActionPayload.ACCEPT -> accept(p, a.target());
            case DuelActionPayload.DECLINE -> decline(p, a.target());
            case DuelActionPayload.CANCEL -> cancel(p);
            case DuelActionPayload.YIELD -> giveUp(p);
            default -> null;
        };
        syncPage(p, out);
    }

    /** The challenge standing from {@code from} to {@code to}, or null. */
    @Nullable
    private static Challenge standing(ServerPlayer to, UUID from) {
        Map<UUID, Challenge> map = CHALLENGES.get(to.getUUID());
        Challenge c = map == null ? null : map.get(from);
        return c != null && c.expires > to.server.getTickCount() ? c : null;
    }

    /** A standing challenge to {@code to}: from {@code from} (null or the empty id: the newest), or null. */
    @Nullable
    private static Challenge pick(ServerPlayer to, @Nullable UUID from) {
        Map<UUID, Challenge> map = CHALLENGES.get(to.getUUID());
        if (map == null) return null;
        int now = to.server.getTickCount();
        Challenge c = null;
        if (from != null && !from.equals(new UUID(0, 0))) c = map.get(from);
        else for (Challenge x : map.values()) if (x.expires > now) c = x;
        return c != null && c.expires > now ? c : null;
    }

    /** Takes a standing challenge off the list (null or the empty id: the newest). */
    @Nullable
    private static Challenge take(ServerPlayer to, @Nullable UUID from) {
        Challenge c = pick(to, from);
        Map<UUID, Challenge> map = CHALLENGES.get(to.getUUID());
        if (map == null) return null;
        if (c != null) map.remove(c.from);
        if (map.isEmpty()) CHALLENGES.remove(to.getUUID());
        return c;
    }

    /** The challenge the hunter has out (standing): to whom, and the challenge, or null. */
    @Nullable
    private static Map.Entry<UUID, Challenge> out(ServerPlayer from) {
        int now = from.server.getTickCount();
        for (var e : CHALLENGES.entrySet()) {
            Challenge c = e.getValue().get(from.getUUID());
            if (c != null && c.expires > now) return Map.entry(e.getKey(), c);
        }
        return null;
    }

    /** The name of the hunter the player's own challenge is out to (standing), or null. */
    @Nullable
    public static String outName(ServerPlayer from) {
        var o = out(from);
        if (o == null) return null;
        ServerPlayer to = OnlinePlayers.get(from.server, o.getKey());
        return to != null ? to.getGameProfile().getName() : "?";
    }

    /** Takes back the challenge {@code from} has out (telling the one challenged, if {@code tell}); its name, or null. */
    @Nullable
    private static String withdraw(ServerPlayer from, @Nullable Component tell) {
        String gone = null;
        for (var it = CHALLENGES.entrySet().iterator(); it.hasNext(); ) {
            var e = it.next();
            Challenge c = e.getValue().remove(from.getUUID());
            if (e.getValue().isEmpty()) it.remove();
            if (c == null) continue;
            ServerPlayer to = OnlinePlayers.get(from.server, e.getKey());
            if (to != null) {
                gone = to.getGameProfile().getName();
                if (tell != null) inform(to, tell);
                syncPage(to, null);
            } else {
                gone = "?";
            }
        }
        return gone;
    }

    /** Who challenged the hunter (standing challenges), oldest first: their names. */
    public static List<String> challengerNames(ServerPlayer to) {
        Map<UUID, Challenge> map = CHALLENGES.get(to.getUUID());
        if (map == null) return List.of();
        int now = to.server.getTickCount();
        List<String> out = new ArrayList<>();
        for (Challenge c : map.values()) if (c.expires > now) out.add(c.name);
        return out;
    }

    /** Who challenged the hunter under this name (any case), or null. */
    @Nullable
    public static UUID challengerNamed(ServerPlayer to, String name) {
        Map<UUID, Challenge> map = CHALLENGES.get(to.getUUID());
        if (map == null) return null;
        for (Challenge c : map.values()) if (c.name.equalsIgnoreCase(name)) return c.from;
        return null;
    }

    /** Challenges that ran out unanswered: both hear of it. */
    private static void lapse(MinecraftServer server) {
        int now = server.getTickCount();
        for (var it = CHALLENGES.entrySet().iterator(); it.hasNext(); ) {
            var e = it.next();
            List<Challenge> gone = new ArrayList<>();
            for (Challenge c : e.getValue().values()) if (c.expires <= now) gone.add(c);
            if (gone.isEmpty()) continue;
            for (Challenge c : gone) e.getValue().remove(c.from);
            if (e.getValue().isEmpty()) it.remove();
            ServerPlayer to = OnlinePlayers.get(server, e.getKey());
            for (Challenge c : gone) {
                ServerPlayer from = OnlinePlayers.get(server, c.from);
                if (from != null) {
                    inform(from, t("lapsed", to != null ? to.getDisplayName() : Component.literal("?")));
                    syncPage(from, null);
                }
            }
            if (to != null) syncPage(to, null);
        }
    }

    /** Every challenge to or from a hunter is moot now (they took one up, or left). */
    private static void forget(MinecraftServer server, UUID who) {
        LinkedHashMap<UUID, Challenge> mine = CHALLENGES.remove(who);
        if (mine != null) {
            for (Challenge c : mine.values()) {
                ServerPlayer from = OnlinePlayers.get(server, c.from);
                if (from != null) syncPage(from, null);
            }
        }
        for (var it = CHALLENGES.entrySet().iterator(); it.hasNext(); ) {
            var e = it.next();
            if (e.getValue().remove(who) == null) continue;
            if (e.getValue().isEmpty()) it.remove();
            ServerPlayer to = OnlinePlayers.get(server, e.getKey());
            if (to != null) syncPage(to, null);
        }
    }

    // ================================================================ telling people

    /** "[Duel] " in front of a chat line. */
    static MutableComponent tag() {
        return t("tag").copy().withStyle(ChatFormatting.RED).append(" ");
    }

    /** A word in brackets that runs a command when clicked. */
    static MutableComponent button(String key, ChatFormatting color, String command) {
        return Component.literal("[").append(t("button." + key)).append("]")
                .withStyle(Style.EMPTY.withColor(color).withBold(true)
                        .withClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND, command))
                        .withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT, Component.literal(command).withStyle(ChatFormatting.GRAY))));
    }

    /** News of a duel: a System pop-up for those who have it, a chat line for those who don't. */
    static void inform(ServerPlayer p, Component text) {
        if (SystemAPI.hasSystem(p)) Notifications.send(p, SystemNotification.of(SystemNotification.Kind.INFO, t("notify.title"), text));
        else p.sendSystemMessage(tag().append(text.copy().withStyle(ChatFormatting.GRAY)));
    }

    // ================================================================ the duel

    /** The duel begins: the ring is marked out between them, each set down on their side, and the count starts. */
    static PlayerDuel begin(ServerPlayer a, ServerPlayer b) {
        ServerLevel level = a.serverLevel();
        Vec3 dir = b.position().subtract(a.position()).multiply(1, 0, 1);
        if (dir.lengthSqr() < 0.25) dir = Vec3.directionFromRotation(0, a.getYRot()).multiply(1, 0, 1);
        dir = dir.lengthSqr() < 1e-4 ? new Vec3(1, 0, 0) : dir.normalize();
        double radius = DuelConfig.ringRadius();
        Vec3 center = Duels.footing(level, a.position().add(b.position()).scale(0.5));
        double half = Math.max(3, Math.min(radius * 0.45, 6));
        Vec3 sa = spot(level, center, center.subtract(dir.scale(half)), a.position());
        Vec3 sb = spot(level, center, center.add(dir.scale(half)), b.position());
        PlayerDuel d = new PlayerDuel(a.getUUID(), a.getGameProfile().getName(), b.getUUID(), b.getGameProfile().getName(),
                level.dimension(), center, radius, depth(level(a), level(b)));
        long now = level.getGameTime();
        d.startedAt = now;
        d.fightAt = now + Duels.COUNTDOWN;
        d.endsAt = d.fightAt + DuelConfig.timeLimitTicks();
        RUNNING.put(a.getUUID(), d);
        RUNNING.put(b.getUUID(), d);
        forget(a.server, a.getUUID());
        forget(a.server, b.getUUID());
        stand(a, sa, sb);
        stand(b, sb, sa);
        Duels.clearRing(level, center, radius, comingFor(d));
        level.playSound(null, center.x, center.y, center.z, SoundEvents.BELL_BLOCK, SoundSource.PLAYERS, 1.2f, 0.7f);
        for (ServerPlayer p : List.of(a, b)) {
            p.sendSystemMessage(tag().append(t("begin", Component.literal(d.name(d.other(p.getUUID()))).withStyle(ChatFormatting.AQUA),
                    (int) radius, DuelConfig.timeLimitTicks() / 20).copy().withStyle(ChatFormatting.GRAY)));
            syncPage(p, null);
        }
        sync(a.server, d);
        return d;
    }

    /** Where one of them is set down: their side of the ring, if there is footing there level with it; else where they stand. */
    private static Vec3 spot(ServerLevel level, Vec3 center, Vec3 want, Vec3 fallback) {
        Vec3 at = Duels.footing(level, want);
        if (Math.abs(at.y - center.y) > 4 || !Duels.stand(level, net.minecraft.core.BlockPos.containing(at))) return fallback;
        return at;
    }

    private static void stand(ServerPlayer p, Vec3 at, Vec3 facing) {
        float yaw = (float) (Mth.atan2(facing.z - at.z, facing.x - at.x) * Mth.RAD_TO_DEG) - 90f;
        p.stopRiding();
        p.teleportTo(p.serverLevel(), at.x, at.y, at.z, yaw, 0);
        p.setYHeadRot(yaw);
        p.fallDistance = 0;
    }

    @SubscribeEvent
    static void onServerTick(ServerTickEvent.Post event) {
        MinecraftServer server = event.getServer();
        if (!RUNNING.isEmpty()) for (PlayerDuel d : all()) tick(server, d);
        if (!CHALLENGES.isEmpty() && server.getTickCount() % 20 == 7) lapse(server);
    }

    /** A tick of a duel: the count, the bell, the ring's rule, the clock. */
    static void tick(MinecraftServer server, PlayerDuel d) {
        ServerLevel level = server.getLevel(d.dimension);
        if (d.phase == Duel.Phase.OVER) {
            if (level == null || level.getGameTime() >= d.overAt + Duels.AFTER) {
                RUNNING.remove(d.a, d);
                RUNNING.remove(d.b, d);
            }
            return;
        }
        ServerPlayer a = OnlinePlayers.get(server, d.a), b = OnlinePlayers.get(server, d.b);
        if (level == null || a == null && b == null) {
            finish(server, d, null, PlayerDuel.End.CALLED_OFF);
            return;
        }
        // gone from the game, from the world, out of the fight (creative, spectator): it is the other's
        for (ServerPlayer p : new ServerPlayer[]{a, b}) {
            UUID who = p == a ? d.a : d.b;
            if (p == null || p.level() != level || p.isSpectator() || p.isCreative() || !p.isAlive()) {
                finish(server, d, d.phase == Duel.Phase.FIGHT ? d.other(who) : null,
                        d.phase == Duel.Phase.FIGHT ? PlayerDuel.End.FORFEIT : PlayerDuel.End.CALLED_OFF);
                return;
            }
        }
        long now = level.getGameTime();
        if (d.phase == Duel.Phase.COUNTDOWN) {
            long left = d.fightAt - now;
            if (left > 0 && left % 20 == 0) {
                a.playNotifySound(SoundEvents.NOTE_BLOCK_HAT.value(), SoundSource.PLAYERS, 1f, 1.4f);
                b.playNotifySound(SoundEvents.NOTE_BLOCK_HAT.value(), SoundSource.PLAYERS, 1f, 1.4f);
            }
            if (now >= d.fightAt) {
                d.phase = Duel.Phase.FIGHT;
                level.playSound(null, d.center.x, d.center.y, d.center.z, SoundEvents.BELL_BLOCK, SoundSource.PLAYERS, 1.6f, 1.2f);
                sync(server, d);
            }
        } else {
            if (outside(server, d, a, true) || outside(server, d, b, false)) return;
            if (now >= d.endsAt) {
                finish(server, d, null, PlayerDuel.End.DRAWN);
                return;
            }
        }
        if (now % 10 == 0) Duels.clearRing(level, d.center, d.radius, comingFor(d));
        if (now % 20 == 0) sync(server, d);
    }

    /** The monsters set on one of the two (the others in the ring, minding their own business, stay). */
    private static java.util.function.Predicate<net.minecraft.world.entity.Mob> comingFor(PlayerDuel d) {
        return m -> m.getTarget() != null && d.has(m.getTarget().getUUID());
    }

    /** The ring's rule for one of them: outside for too long, it is a forfeit. True if that ended it. */
    private static boolean outside(MinecraftServer server, PlayerDuel d, ServerPlayer p, boolean first) {
        int out = first ? d.outsideA : d.outsideB;
        if (!d.inside(p.position(), 0.3)) {
            out++;
            if (out == 1 || out % 20 == 0) {
                long left = Math.max(1, (DuelConfig.outsideTicks() - out + 19) / 20);
                p.displayClientMessage(Duels.t("outside", left).copy().withStyle(ChatFormatting.RED), true);
            }
        } else {
            out = 0;
        }
        boolean changed = out != (first ? d.outsideA : d.outsideB) && (out <= 1 || out % 20 == 0);
        if (first) d.outsideA = out;
        else d.outsideB = out;
        if (out >= DuelConfig.outsideTicks()) {
            finish(server, d, d.other(p.getUUID()), PlayerDuel.End.FORFEIT);
            return true;
        }
        if (changed) sync(server, d);
        return false;
    }

    // ================================================================ the ring's rules

    /** Nobody comes between them, and nothing of the other's lands before the bell or after the end. */
    @SubscribeEvent(priority = EventPriority.HIGH)
    static void onIncomingDamage(LivingIncomingDamageEvent event) {
        if (RUNNING.isEmpty() || !(event.getEntity() instanceof ServerPlayer p)) return;
        PlayerDuel d = RUNNING.get(p.getUUID());
        if (d == null) return;
        Entity by = event.getSource().getEntity();
        // their own doing (a fall, fire, their own blast) stays theirs
        if (by == null || by == p) return;
        UUID culprit = Parties.culprit(by);
        if (p.getUUID().equals(culprit)) return;
        boolean rival = culprit != null && d.has(culprit);
        // it is over: whatever of the rival's was still on its way does not land (for as long as the result shows)
        if (d.phase == Duel.Phase.OVER) {
            if (rival) event.setCanceled(true);
            return;
        }
        // a third party (a hunter, their shadows, a monster) never; the rival only once the bell has rung
        if (!rival || d.phase == Duel.Phase.COUNTDOWN) event.setCanceled(true);
    }

    /**
     * The rival's blows land {@link PlayerDuel#depth} times smaller: a hunter's blows are made for monsters with many
     * times a hunter's health. After every guard and armour (their shares still count in full). A shield (absorption)
     * takes the blow whole first: it is sized for monsters' blows, and a deep blow would never get through it.
     */
    @SubscribeEvent(priority = EventPriority.LOW)
    static void onDamage(LivingDamageEvent.Pre event) {
        if (RUNNING.isEmpty() || !(event.getEntity() instanceof ServerPlayer p)) return;
        PlayerDuel d = RUNNING.get(p.getUUID());
        if (d == null || !d.fighting() || d.depth <= 1) return;
        UUID culprit = Parties.culprit(event.getSource().getEntity());
        if (culprit == null || culprit.equals(p.getUUID()) || !d.has(culprit)) return;
        float blow = event.getNewDamage(), shield = p.getAbsorptionAmount();
        if (blow > shield) event.setNewDamage((float) (shield + (blow - shield) / d.depth));
    }

    /**
     * ...and so do their own heals (a duel is the same fight drawn out, every gain and loss of health in step), though
     * only {@link PlayerDuel#depth} / {@link Balance#DUEL_HEALING} times: a healer's craft still counts for something.
     */
    @SubscribeEvent(priority = EventPriority.LOW)
    static void onHeal(LivingHealEvent event) {
        if (RUNNING.isEmpty() || !(event.getEntity() instanceof ServerPlayer p)) return;
        PlayerDuel d = RUNNING.get(p.getUUID());
        if (d == null || !d.fighting() || d.settled || d.depth <= 1) return;
        event.setAmount((float) (event.getAmount() * Math.min(1, Balance.DUEL_HEALING / d.depth)));
    }

    /** A blow that would kill one of them ends it instead, with the other the winner: no death, no totem used up. */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    static void onFatalDamage(LivingDamageEvent.Pre event) {
        if (RUNNING.isEmpty() || !(event.getEntity() instanceof ServerPlayer p)) return;
        PlayerDuel d = RUNNING.get(p.getUUID());
        if (d == null || d.settled || event.getSource().is(DamageTypeTags.BYPASSES_INVULNERABILITY)) return;
        float left = p.getHealth() + p.getAbsorptionAmount();
        if (event.getNewDamage() < left) return;
        // brought to the end of their strength: the bar runs out, nobody dies
        event.setNewDamage(Math.max(0, left - 1f));
        if (d.fighting()) finishLater(p.server, d, d.other(p.getUUID()), PlayerDuel.End.BEATEN);
        else if (d.phase == Duel.Phase.COUNTDOWN) finishLater(p.server, d, null, PlayerDuel.End.CALLED_OFF);
    }

    /** And should a death get through anyway, it does not happen (the void and /kill still kill: a forfeit). */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    static void onDeath(LivingDeathEvent event) {
        if (RUNNING.isEmpty() || !(event.getEntity() instanceof ServerPlayer p)) return;
        PlayerDuel d = RUNNING.get(p.getUUID());
        if (d == null || d.settled) return;
        UUID other = d.other(p.getUUID());
        boolean fight = d.fighting();
        if (event.getSource().is(DamageTypeTags.BYPASSES_INVULNERABILITY)) {
            finishLater(p.server, d, fight ? other : null, fight ? PlayerDuel.End.FORFEIT : PlayerDuel.End.CALLED_OFF);
            return;
        }
        event.setCanceled(true);
        p.setHealth(Math.max(1f, p.getMaxHealth() * HELPED_UP));
        finishLater(p.server, d, fight ? other : null, fight ? PlayerDuel.End.BEATEN : PlayerDuel.End.CALLED_OFF);
    }

    @SubscribeEvent
    static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer p)) return;
        forget(p.server, p.getUUID());
        PlayerDuel d = running(p.getUUID());
        if (d != null && d.phase != Duel.Phase.OVER) {
            boolean fight = d.fighting();
            finish(p.server, d, fight ? d.other(p.getUUID()) : null, fight ? PlayerDuel.End.FORFEIT : PlayerDuel.End.CALLED_OFF);
        }
    }

    @SubscribeEvent
    static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer p) syncPage(p, null);
    }

    @SubscribeEvent
    static void onStopped(ServerStoppedEvent event) {
        RUNNING.clear();
        CHALLENGES.clear();
    }

    // ================================================================ the end of it

    /** Ends the duel now ({@code winner} null for a draw or a duel called off). */
    public static void finish(MinecraftServer server, PlayerDuel d, @Nullable UUID winner, PlayerDuel.End end) {
        if (d.end != null) return;
        d.end = end;
        d.winner = winner;
        d.phase = Duel.Phase.OVER;
        settle(server, d);
    }

    /** Ends it from inside a blow: over at once (nothing more lands), settled on the next tick. */
    static void finishLater(MinecraftServer server, PlayerDuel d, @Nullable UUID winner, PlayerDuel.End end) {
        if (d.end != null) return;
        d.end = end;
        d.winner = winner;
        d.phase = Duel.Phase.OVER;
        ServerScheduler.schedule(1, () -> settle(server, d));
    }

    /** What the end comes to: both helped up and cleansed, the records, the news, everyone told. */
    static void settle(MinecraftServer server, PlayerDuel d) {
        if (d.settled) return;
        d.settled = true;
        ServerLevel level = server.getLevel(d.dimension);
        d.overAt = level == null ? 0 : level.getGameTime();
        ServerPlayer a = OnlinePlayers.get(server, d.a), b = OnlinePlayers.get(server, d.b);
        for (ServerPlayer p : new ServerPlayer[]{a, b}) {
            if (p == null) continue;
            cleanse(p);
            if (d.end == PlayerDuel.End.CALLED_OFF) continue;
            PvpRecord r = record(p);
            if (d.winner == null) r.drew();
            else if (d.winner.equals(p.getUUID())) r.won();
            else r.lost();
        }
        if (d.end != PlayerDuel.End.CALLED_OFF) {
            news(server, d);
            for (ServerPlayer p : new ServerPlayer[]{a, b}) if (p != null) tell(p, d);
        } else {
            for (ServerPlayer p : new ServerPlayer[]{a, b}) if (p != null) inform(p, t("called_off", Component.literal(d.name(d.other(p.getUUID())))));
        }
        sync(server, d);
        for (ServerPlayer p : new ServerPlayer[]{a, b}) if (p != null) syncPage(p, null);
    }

    /** Helped back up, and rid of what the duel left on them: burns, poisons, brands, curses, fire. */
    static void cleanse(ServerPlayer p) {
        if (!p.isAlive()) return;
        if (p.getHealth() < p.getMaxHealth() * HELPED_UP) p.setHealth(p.getMaxHealth() * HELPED_UP);
        List<MobEffectInstance> bad = new ArrayList<>();
        for (MobEffectInstance e : p.getActiveEffects()) if (e.getEffect().value().getCategory() == MobEffectCategory.HARMFUL) bad.add(e);
        for (MobEffectInstance e : bad) p.removeEffect(e.getEffect());
        for (BuildupType t : Buildups.all()) Buildups.clear(p, t);
        p.clearFire();
    }

    /** The result, as the hunter news has it. */
    static void news(MinecraftServer server, PlayerDuel d) {
        Component w = d.winner == null ? Component.literal(d.aName) : Component.literal(d.name(d.winner));
        Component l = d.winner == null ? Component.literal(d.bName) : Component.literal(d.name(d.other(d.winner)));
        String key = switch (d.end) {
            case BEATEN -> "beaten";
            case YIELDED -> "yielded";
            case FORFEIT -> "forfeit";
            default -> "drawn";
        };
        HunterNews.post(server, HunterNews.DUEL, Component.translatable("news.beyondsolo.duel.pvp." + key, w, l), RIVAL, false);
    }

    /** The result, to one of them. */
    static void tell(ServerPlayer p, PlayerDuel d) {
        String how = d.end.name().toLowerCase(java.util.Locale.ROOT);
        Component other = Component.literal(d.name(d.other(p.getUUID())));
        String side = d.winner == null ? "drawn" : d.winner.equals(p.getUUID()) ? "won" : "lost";
        PvpRecord r = record(p);
        Component body = Component.translatable(KEY + "notify.result." + side + "." + how, other)
                .append(" ").append(t("notify.record", r.wins, r.losses, r.draws));
        Notifications.send(p, SystemNotification.of(side.equals("won") ? SystemNotification.Kind.REWARD : SystemNotification.Kind.INFO,
                t("notify.result." + side), body));
        if (!SystemAPI.hasSystem(p)) p.sendSystemMessage(tag().append(body.copy().withStyle(ChatFormatting.GRAY)));
    }

    // ================================================================ what the clients see

    /** The duel, to both of them and everyone near its ring. */
    static void sync(MinecraftServer server, PlayerDuel d) {
        ServerLevel level = server.getLevel(d.dimension);
        if (level == null) return;
        CompoundTag t = tag(server, level, d);
        Set<ServerPlayer> to = new LinkedHashSet<>();
        ServerPlayer a = OnlinePlayers.get(server, d.a), b = OnlinePlayers.get(server, d.b);
        if (a != null) to.add(a);
        if (b != null) to.add(b);
        for (ServerPlayer w : level.players()) if (w.position().distanceToSqr(d.center) <= Duels.WATCH * Duels.WATCH) to.add(w);
        for (ServerPlayer w : to) {
            CompoundTag x = t.copy();
            x.putBoolean("mine", d.has(w.getUUID()));
            PacketDistributor.sendToPlayer(w, new DuelPayload(x));
        }
    }

    static CompoundTag tag(MinecraftServer server, ServerLevel level, PlayerDuel d) {
        CompoundTag t = new CompoundTag();
        t.putUUID("id", d.id);
        t.putBoolean("pvp", true);
        t.putUUID("a", d.a);
        t.putUUID("b", d.b);
        t.putString("aName", d.aName);
        t.putString("bName", d.bName);
        t.putInt("aLevel", levelOf(server, d.a));
        t.putInt("bLevel", levelOf(server, d.b));
        t.putInt("phase", d.phase.ordinal());
        t.putDouble("cx", d.center.x);
        t.putDouble("cy", d.center.y);
        t.putDouble("cz", d.center.z);
        t.putDouble("r", d.radius);
        t.putLong("now", level.getGameTime());
        t.putLong("fightAt", d.fightAt);
        t.putLong("endsAt", d.endsAt);
        t.putInt("outsideA", d.outsideA);
        t.putInt("outsideB", d.outsideB);
        t.putInt("outsideMax", DuelConfig.outsideTicks());
        if (d.end != null) {
            t.putInt("end", d.end.ordinal());
            if (d.winner != null) t.putUUID("winner", d.winner);
        }
        return t;
    }

    private static int levelOf(MinecraftServer server, UUID id) {
        ServerPlayer p = OnlinePlayers.get(server, id);
        return p == null || !SystemAPI.isAwakened(p) ? 0 : SystemAPI.get(p).level();
    }

    /**
     * The DUELS page: the hunter's record, the challenges to them standing, their own out, the duel under way, the
     * rules, and the answer to their last button.
     */
    public static void syncPage(ServerPlayer p, @Nullable Outcome outcome) {
        CompoundTag t = new CompoundTag();
        t.putBoolean("page", true);
        PvpRecord r = record(p);
        t.putInt("wins", r.wins);
        t.putInt("losses", r.losses);
        t.putInt("draws", r.draws);
        t.putInt("streak", r.streak);
        t.putInt("best", r.best);
        int now = p.server.getTickCount();
        ListTag in = new ListTag();
        Map<UUID, Challenge> mine = CHALLENGES.get(p.getUUID());
        if (mine != null) {
            for (Challenge c : mine.values()) {
                if (c.expires <= now) continue;
                CompoundTag x = new CompoundTag();
                x.putUUID("id", c.from);
                x.putString("name", c.name);
                x.putInt("left", c.expires - now);
                in.add(x);
            }
        }
        t.put("in", in);
        var o = out(p);
        if (o != null) {
            t.putUUID("outId", o.getKey());
            t.putString("outName", outName(p));
            t.putInt("outLeft", o.getValue().expires - now);
        }
        PlayerDuel d = running(p.getUUID());
        if (d != null && d.phase != Duel.Phase.OVER) t.putString("rival", d.name(d.other(p.getUUID())));
        t.putInt("radius", DuelConfig.ringRadius());
        t.putInt("seconds", DuelConfig.timeLimitTicks() / 20);
        t.putInt("outsideSeconds", DuelConfig.outsideTicks() / 20);
        t.putInt("reach", (int) REACH);
        if (outcome != null) {
            t.putString("outcome", Component.Serializer.toJson(outcome.message(), p.registryAccess()));
            t.putBoolean("ok", outcome.ok());
        }
        PacketDistributor.sendToPlayer(p, new DuelPayload(t));
    }

    // ================================================================ commands and tests

    /** /solo duel pvp start: a duel between the two begins now where they stand (no challenge needed). */
    @Nullable
    public static PlayerDuel startNow(ServerPlayer a, ServerPlayer b) {
        if (a == b || busy(a) != null || busy(b) != null || a.level() != b.level()) return null;
        return begin(a, b);
    }

    /** /solo duel pvp bell: the count is skipped, they fight now. */
    public static void bell(MinecraftServer server, PlayerDuel d) {
        ServerLevel level = server.getLevel(d.dimension);
        if (level == null || d.phase != Duel.Phase.COUNTDOWN) return;
        d.fightAt = level.getGameTime();
        d.endsAt = d.fightAt + DuelConfig.timeLimitTicks();
        tick(server, d);
    }

    /** /solo duel pvp reset: the record forgotten. */
    public static void reset(ServerPlayer p) {
        wipe(p);
        p.setData(DuelModule.PVP_RECORD, new PvpRecord());
        syncPage(p, null);
    }

    /** /solo wipe: a duel under way is called off and every challenge to or from them is gone. */
    public static void wipe(ServerPlayer p) {
        PlayerDuel d = running(p.getUUID());
        if (d != null && d.phase != Duel.Phase.OVER) finish(p.server, d, null, PlayerDuel.End.CALLED_OFF);
        if (d != null) {
            RUNNING.remove(d.a, d);
            RUNNING.remove(d.b, d);
        }
        forget(p.server, p.getUUID());
    }

    private PlayerDuels() {}
}
