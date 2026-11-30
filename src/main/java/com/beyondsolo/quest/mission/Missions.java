package com.beyondsolo.quest.mission;

import com.beyondsolo.BeyondSolo;
import com.beyondsolo.association.Association;
import com.beyondsolo.association.Standing;
import com.beyondsolo.chronicle.title.Feat;
import com.beyondsolo.chronicle.title.TitleService;
import com.beyondsolo.duel.Duels;
import com.beyondsolo.economy.Economy;
import com.beyondsolo.evaluation.EvaluationManager;
import com.beyondsolo.evaluation.Reevaluation;
import com.beyondsolo.gear.GearModule;
import com.beyondsolo.guild.Guilds;
import com.beyondsolo.home.Homes;
import com.beyondsolo.isle.IsleModule;
import com.beyondsolo.notify.Notifications;
import com.beyondsolo.notify.SystemNotification;
import com.beyondsolo.quest.Quest;
import com.beyondsolo.quest.QuestBuilder;
import com.beyondsolo.quest.QuestCategory;
import com.beyondsolo.quest.QuestData;
import com.beyondsolo.quest.QuestEngine;
import com.beyondsolo.quest.QuestEvent;
import com.beyondsolo.quest.QuestObjective;
import com.beyondsolo.quest.QuestTemplate;
import com.beyondsolo.quest.QuestTemplates;
import com.beyondsolo.registry.ModItems;
import com.beyondsolo.reward.BoxKind;
import com.beyondsolo.reward.RewardBoxItem;
import com.beyondsolo.ruler.RulerModule;
import com.beyondsolo.skill.SkillEvent;
import com.beyondsolo.system.PlayerRank;
import com.beyondsolo.system.SystemAPI;
import com.beyondsolo.system.SystemEvent;
import com.beyondsolo.tower.TowerAPI;
import com.beyondsolo.tower.TowerFloors;
import com.beyondsolo.worldboss.WorldBossModule;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Supplier;
import java.util.function.ToLongFunction;

/**
 * The System's missions board: one mission for every system of the mod, on the board of the hunter rank it belongs to,
 * so that a hunter is walked through all of them as they rise. A rank's missions open to hunters of that rank and above;
 * the hunter takes up to {@link #MAX_TAKEN} at a time from the MISSIONS page of the System window, and each one is then a
 * quest of {@link QuestCategory#MISSION} in their log, tracked on the HUD like any other, done once and for good.
 *
 * <p>Goals are counted three ways ({@link Mission.Kind}): a deed reported by the system it is about ({@link #did}: a
 * purchase, a refine...), a number from the hunter's records counted from when they took the mission (gates cleared,
 * contracts), or a record as it stands (a guild, a home, the Citadel's floor: done at once if they are already there).
 * The records are read once a second while a mission is taken.</p>
 *
 * <p>Every mission of a rank done pays a blessed Random Box of that rank; all of them, the title Through Every Door. The
 * board tells the hunter when a rank's missions open (the first time once their first System quest is done), and keeps
 * what it told and what they have looked at as marks in the quest log ({@link #TOLD}, {@link #SEEN}).</p>
 */
@EventBusSubscriber(modid = BeyondSolo.MOD_ID)
public final class Missions {
    /** The missions' quest templates: {@code beyondsolo:mission/<id>}. */
    public static final String PREFIX = BeyondSolo.MOD_ID + ":mission/";
    /** Missions a hunter may have taken at once. */
    public static final int MAX_TAKEN = 3;
    /** Quest log mark: the highest rank whose missions the hunter has looked at on the board (its tier + 1). */
    public static final String SEEN = BeyondSolo.id("missions_seen").toString();
    /** Quest log mark: the highest rank whose missions the System has told the hunter about (its tier + 1). */
    public static final String TOLD = BeyondSolo.id("missions_told").toString();
    /** Every mission on the board done. */
    public static final String TITLE = "title.beyondsolo.every_door";
    /** Quest extra: what a {@link Mission.Kind#SINCE} goal's record stood at when the mission was taken. */
    static final String BASE = "missionBase";
    /** Ticks a hunter has been online before the board speaks up (the world settles first). */
    private static final int SETTLE = 200;

    /** What the systems report for the missions that count deeds. */
    public enum Deed {
        /** A stat point spent by hand. */
        STAT,
        /** Something bought from the System Shop. */
        SHOP,
        /** A villager's request finished. */
        REQUEST,
        /** A new skill learned (not by command). */
        SKILL,
        /** A weapon or a piece of armour refined at the Forge. */
        REFINE,
        /** Something made at the Craft page. */
        CRAFT,
        /** A porter or a hunter hired at the Association office. */
        HIRE,
        /** A weapon infused with an element at the Forge. */
        INFUSE,
        /** A raid cleared (the raid boss fell with the hunter among the raiders). */
        RAID;

        /** The CUSTOM objective key the deed advances. */
        public String key() {
            return BeyondSolo.id("deed/" + name().toLowerCase(Locale.ROOT)).toString();
        }
    }

    private static final List<Mission> ALL = List.of(
            // ---- E: the System itself
            m("stat_points", PlayerRank.E, "stat_str", "status", "", Mission.Goal.deed(Deed.STAT, 3), 120, 1, null),
            m("shop", PlayerRank.E, "storefront", "shop", "", Mission.Goal.deed(Deed.SHOP, 1), 100, 0,
                    () -> new ItemStack(ModItems.CLOTTING_TONIC.get(), 2)),
            m("daily", PlayerRank.E, "hourglass", "quests", "", Mission.Goal.since(p -> feat(p, Feat.DAILIES), 1), 140, 1, null),
            m("request", PlayerRank.E, "villagers", "", "village", Mission.Goal.deed(Deed.REQUEST, 1), 140, 0, null),
            m("skill", PlayerRank.E, "tome", "skills", "", Mission.Goal.deed(Deed.SKILL, 1), 120, 0, null),
            m("weakness", PlayerRank.E, "depths_weak", "", "world", Mission.Goal.since(p -> feat(p, Feat.WEAKNESSES), 2), 130, 0, null),
            m("reevaluation", PlayerRank.E, "kind_level_up", "", "crystal",
                    Mission.Goal.since(p -> Reevaluation.record(p).reevaluations(), 1), 160, 1, null),
            // ---- D: the tools of the trade
            m("refine", PlayerRank.D, "flame", "forge", "", Mission.Goal.deed(Deed.REFINE, 1), 180, 0,
                    () -> new ItemStack(GearModule.WARD_SEAL.get())),
            m("craft", PlayerRank.D, "flask", "craft", "", Mission.Goal.deed(Deed.CRAFT, 1), 160, 0, null),
            m("contract", PlayerRank.D, "id_card", "", "office", Mission.Goal.since(p -> Association.record(p).contracts(), 1), 200, 0, null),
            m("key_run", PlayerRank.D, "depths_keyhole", "gates", "", Mission.Goal.since(p -> feat(p, Feat.KEY_RUNS), 1), 200, 0, null),
            m("hidden", PlayerRank.D, "hidden_vault", "", "gates", Mission.Goal.since(p -> feat(p, Feat.HIDDEN_ROOMS), 1), 180, 0, null),
            m("hire", PlayerRank.D, "handshake", "", "office", Mission.Goal.deed(Deed.HIRE, 1), 160, 0, null),
            // ---- C: a hunter's world widens
            m("guild", PlayerRank.C, "flag", "guild", "", Mission.Goal.reach(p -> Guilds.of(p) != null ? 1 : 0, 1), 220, 0, null),
            m("home", PlayerRank.C, "home", "home", "", Mission.Goal.reach(p -> Homes.record(p).owns() ? 1 : 0, 1), 260, 0, null),
            m("red_gate", PlayerRank.C, "snowflake", "", "gates", Mission.Goal.since(p -> feat(p, Feat.RED_GATES), 1), 300, 1, null),
            m("dungeon_break", PlayerRank.C, "kind_alert", "", "world", Mission.Goal.since(p -> feat(p, Feat.BREAKS), 1), 280, 0, null),
            m("citadel", PlayerRank.C, "chronicle_castle", "citadel", "", Mission.Goal.reach(p -> TowerAPI.data(p).highest, 10), 260, 0, null),
            m("infuse", PlayerRank.C, "element_fire", "forge", "", Mission.Goal.deed(Deed.INFUSE, 1), 220, 0, null),
            // ---- B: proven
            m("raid", PlayerRank.B, "chronicle_sword", "", "gates", Mission.Goal.deed(Deed.RAID, 1), 360, 1, null),
            m("world_boss", PlayerRank.B, "skull", "", "world",
                    Mission.Goal.since(p -> p.getData(WorldBossModule.RECORD.get()).worldBosses(), 1), 360, 0, null),
            m("rush", PlayerRank.B, "race", "citadel", "", Mission.Goal.since(p -> feat(p, Feat.RUSHES), 1), 320, 0, null),
            m("citadel_deep", PlayerRank.B, "chronicle_castle", "citadel", "", Mission.Goal.reach(p -> TowerAPI.data(p).highest, 40), 320, 0, null),
            m("standing", PlayerRank.B, "medal", "", "office",
                    Mission.Goal.reach(p -> Association.record(p).standing().atLeast(Standing.TRUSTED) ? 1 : 0, Standing.TRUSTED::displayName), 280, 0, null),
            m("high_gates", PlayerRank.B, "diamond", "", "gates", Mission.Goal.since(p -> clears(p, PlayerRank.B), 3), 320, 0, null),
            // ---- A: among the strongest
            m("isle", PlayerRank.A, "compass", "", "world", Mission.Goal.since(p -> p.getData(IsleModule.RECORD.get()).cleared(), 1), 420, 1, null),
            m("red_master", PlayerRank.A, "crown", "", "gates", Mission.Goal.since(p -> feat(p, Feat.RED_MASTERS), 1), 380, 0, null),
            m("duel", PlayerRank.A, "duel", "", "office", Mission.Goal.since(p -> Duels.record(p).totalWins(), 1), 380, 0, null),
            m("ascended", PlayerRank.A, "sparkle", "", "gates", Mission.Goal.since(p -> feat(p, Feat.ASCENDED), 1), 360, 0, null),
            m("top_gates", PlayerRank.A, "hexagon", "", "gates", Mission.Goal.since(p -> clears(p, PlayerRank.A), 3), 380, 0, null),
            // ---- S: beyond
            m("s_gates", PlayerRank.S, "rank_s", "", "gates", Mission.Goal.since(p -> feat(p, Feat.S_GATES), 3), 460, 0, null),
            m("monarch", PlayerRank.S, "monarch_night", "", "world",
                    Mission.Goal.since(p -> p.getData(WorldBossModule.RECORD.get()).monarchs(), 1), 520, 1, null),
            m("ruler", PlayerRank.S, "light_mantle_verdict", "", "world",
                    Mission.Goal.since(p -> p.getData(RulerModule.RECORD.get()).rulers(), 1), 480, 0, null),
            m("sovereign", PlayerRank.S, "seal", "citadel", "", Mission.Goal.since(p -> feat(p, Feat.SOVEREIGN_RUSH), 1), 460, 0, null),
            m("spire", PlayerRank.S, "city", "citadel", "", Mission.Goal.reach(p -> Math.max(0, TowerAPI.data(p).spireBest - TowerFloors.TOP), 10), 440, 0, null));

    private static final Map<String, Mission> BY_ID = new LinkedHashMap<>();
    private static final Map<String, Mission> BY_TEMPLATE = new LinkedHashMap<>();

    static {
        for (Mission m : ALL) {
            BY_ID.put(m.id(), m);
            BY_TEMPLATE.put(m.template(), m);
        }
    }

    private static Mission m(String id, PlayerRank rank, String icon, String page, String place, Mission.Goal goal, long xp, int points,
                             @Nullable Supplier<ItemStack> item) {
        return new Mission(id, rank, icon, page, place, goal, xp, points, item);
    }

    /** A title feat's number for the hunter (the chronicle counts or reads it). */
    private static long feat(ServerPlayer p, Feat feat) {
        return feat.value(p, TitleService.data(p));
    }

    /** Gates cleared of {@code from}'s rank and above. */
    private static long clears(ServerPlayer p, PlayerRank from) {
        long n = 0;
        for (PlayerRank r : PlayerRank.values()) if (r.tier() >= from.tier()) n += Economy.data(p).clears(r);
        return n;
    }

    // ------------------------------------------------------------------ the board

    /** Every mission, rank by rank. */
    public static List<Mission> all() {
        return ALL;
    }

    /** The missions on one rank's board. */
    public static List<Mission> of(PlayerRank rank) {
        List<Mission> out = new ArrayList<>();
        for (Mission m : ALL) if (m.rank() == rank) out.add(m);
        return out;
    }

    @Nullable
    public static Mission byId(String id) {
        return BY_ID.get(id);
    }

    @Nullable
    public static Mission byTemplate(String template) {
        return BY_TEMPLATE.get(template);
    }

    /** True if a hunter of rank {@code hunter} may take a mission of rank {@code rank}. */
    public static boolean open(PlayerRank hunter, PlayerRank rank) {
        return hunter.tier() >= rank.tier();
    }

    /** True if every mission of {@code rank} is done. */
    public static boolean rankDone(QuestData data, PlayerRank rank) {
        for (Mission m : ALL) if (m.rank() == rank && !data.hasFinished(m.template())) return false;
        return true;
    }

    /** Missions done, all ranks. */
    public static int done(QuestData data) {
        int n = 0;
        for (Mission m : ALL) if (data.hasFinished(m.template())) n++;
        return n;
    }

    /** Missions the hunter has taken and not finished. */
    public static int taken(QuestData data) {
        int n = 0;
        for (Quest q : data.active()) if (q.category() == QuestCategory.MISSION) n++;
        return n;
    }

    /** The mission's quest the hunter has taken, or null. */
    @Nullable
    public static Quest quest(QuestData data, Mission m) {
        for (Quest q : data.active()) if (q.template().equals(m.template())) return q;
        return null;
    }

    /** Registers the missions' quest templates (from the mod's setup). */
    public static void registerTemplates() {
        for (Mission m : ALL) QuestTemplates.register(m.template(), (p, c) -> build(p, m));
    }

    /** The mission as a quest for {@code p}: its rank's XP grown by their level, its goal counted from now. */
    static Quest build(ServerPlayer p, Mission m) {
        QuestBuilder b = QuestBuilder.of(m.template(), QuestCategory.MISSION, m.rank().tier(), SystemAPI.get(p).level())
                .title(m.title())
                .description(m.description())
                .xp(m.xp())
                .fixed()
                .statPoints(m.points())
                .custom(m.key(), m.goal().count(), m.goalLine(), m.goal().display());
        if (m.item() != null) b.item(m.item().get());
        if (m.goal().kind() == Mission.Kind.SINCE) {
            CompoundTag extra = new CompoundTag();
            extra.putLong(BASE, read(p, m));
            b.extra(extra);
        }
        return b.build();
    }

    /** What the mission's record reads for the hunter now (0 for a deed, or for a record that isn't there). */
    static long read(ServerPlayer p, Mission m) {
        ToLongFunction<ServerPlayer> read = m.goal().read();
        if (read == null) return 0;
        try {
            return read.applyAsLong(p);
        } catch (RuntimeException e) {
            // a feature that is switched off: no progress rather than a broken board
            return 0;
        }
    }

    /** Why a mission can't be taken, or {@link Answer#TAKEN} once it is. */
    public enum Answer {
        TAKEN, UNKNOWN, NOT_YET, LOCKED, DONE, ALREADY, FULL;

        public String key() {
            return name().toLowerCase(Locale.ROOT);
        }
    }

    /** Takes a mission off the board: it becomes a quest in the hunter's log, its goal counted from now. */
    public static Answer take(ServerPlayer p, String id) {
        Mission m = byId(id);
        if (m == null) return Answer.UNKNOWN;
        QuestData data = QuestEngine.data(p);
        if (!SystemAPI.isAwakened(p) || !SystemAPI.hasSystem(p) || !data.started()) return Answer.NOT_YET;
        if (data.hasFinished(m.template())) return Answer.DONE;
        if (data.has(m.template())) return Answer.ALREADY;
        if (!open(SystemAPI.get(p).rank(), m.rank())) return Answer.LOCKED;
        if (taken(data) >= MAX_TAKEN) return Answer.FULL;
        Quest q = QuestEngine.start(p, m.template(), QuestTemplate.Context.NONE);
        if (q == null) return Answer.UNKNOWN;
        // a record already where the mission wants it (a guild, a home): done on the spot
        update(p, q, m);
        return Answer.TAKEN;
    }

    /** {@link #take}, telling the hunter why when the board refuses (the button only shows when it may not). */
    public static Answer takeAsked(ServerPlayer p, String id) {
        Answer a = take(p, id);
        if (a != Answer.TAKEN) {
            Notifications.send(p, SystemNotification.of(SystemNotification.Kind.INFO,
                    Component.translatable("missions.beyondsolo.refused"),
                    Component.translatable("missions.beyondsolo.refused." + a.key(), MAX_TAKEN)));
        }
        return a;
    }

    /** A mission given up from the log: back on the board, nothing lost. */
    public static void givenUp(ServerPlayer p, Quest q) {
        Notifications.send(p, SystemNotification.of(SystemNotification.Kind.INFO,
                Component.translatable("missions.beyondsolo.given_up", q.title()),
                Component.translatable("missions.beyondsolo.given_up.body")));
    }

    /** The hunter looked at the board up to {@code tier} (the page's badge then stops counting those missions). */
    public static void seen(ServerPlayer p, int tier) {
        QuestData data = QuestEngine.data(p);
        int top = Math.min(tier, SystemAPI.get(p).rank().tier());
        if (top + 1 <= data.mark(SEEN)) return;
        data.setMark(SEEN, top + 1);
        QuestEngine.sync(p);
    }

    // ------------------------------------------------------------------ counting

    /** A system reports a deed the missions count ({@link Deed}). */
    public static void did(ServerPlayer p, Deed deed) {
        did(p, deed, 1);
    }

    public static void did(ServerPlayer p, Deed deed, int amount) {
        if (amount > 0) QuestEngine.progress(p, deed.key(), amount);
    }

    /** Once a second: the taken missions' records read, and a rank's missions told when they open. */
    public static void tick(ServerPlayer p) {
        if (!SystemAPI.isAwakened(p) || !SystemAPI.hasSystem(p)) return;
        QuestData data = QuestEngine.data(p);
        if (!data.started()) return;
        for (Quest q : List.copyOf(data.active())) {
            if (q.category() != QuestCategory.MISSION) continue;
            Mission m = byTemplate(q.template());
            if (m != null) update(p, q, m);
        }
        tell(p, data);
    }

    /** Reads a taken mission's record into its goal (a deed's goal is advanced by the deed itself). */
    static void update(ServerPlayer p, Quest q, Mission m) {
        if (m.goal().kind() == Mission.Kind.DEED || q.objectives().isEmpty() || !q.isTaken()) return;
        long value = read(p, m);
        if (m.goal().kind() == Mission.Kind.SINCE) value -= q.extra().getLong(BASE);
        int v = (int) Math.max(0, Math.min(m.goal().count(), value));
        QuestObjective o = q.objectives().get(0);
        if (o.progress() != v) QuestEngine.setProgress(p, q, 0, v);
    }

    /**
     * A rank's missions open: the System says so once. The first time waits until the hunter's first System quest is
     * done, so it never lands on top of the evaluation.
     */
    static void tell(ServerPlayer p, QuestData data) {
        int open = SystemAPI.get(p).rank().tier();
        int told = data.mark(TOLD) - 1;
        if (open <= told || p.tickCount < SETTLE || EvaluationManager.isBeingEvaluated(p)) return;
        if (told < 0 && !data.hasFinished(QuestTemplates.SET_LINE.get(0))) return;
        announce(p, told < 0);
    }

    /**
     * The System tells the hunter their rank's missions are open (as it does once a rank), and notes it told them:
     * {@code first}, the board itself is new to them.
     */
    public static void announce(ServerPlayer p, boolean first) {
        QuestData data = QuestEngine.data(p);
        PlayerRank rank = SystemAPI.get(p).rank();
        data.setMark(TOLD, rank.tier() + 1);
        QuestEngine.sync(p);
        Component key = Component.keybind("key.beyondsolo.open_system");
        Component title = first ? Component.translatable("missions.beyondsolo.told.first")
                : Component.translatable("missions.beyondsolo.told", rank.displayName());
        Component body = first ? Component.translatable("missions.beyondsolo.told.first.body", key)
                : Component.translatable("missions.beyondsolo.told.body", rank.displayName(), key);
        Notifications.send(p, new SystemNotification(SystemNotification.Kind.QUEST, title, body, 20 * 9));
        p.level().playSound(null, p.blockPosition(), SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.PLAYERS, 0.8f, 1.1f);
    }

    // ------------------------------------------------------------------ events

    @SubscribeEvent
    static void onTick(PlayerTickEvent.Post event) {
        if (event.getEntity() instanceof ServerPlayer p && !(p instanceof FakePlayer) && p.tickCount % 20 == 7) tick(p);
    }

    @SubscribeEvent
    static void onStat(SystemEvent.StatAllocated event) {
        did(event.getPlayer(), Deed.STAT);
    }

    @SubscribeEvent
    static void onSkill(SkillEvent.Learned event) {
        if (event.getSource() != SkillEvent.Source.COMMAND) did(event.getPlayer(), Deed.SKILL);
    }

    @SubscribeEvent
    static void onCompleted(QuestEvent.Completed event) {
        ServerPlayer p = event.getPlayer();
        Quest q = event.getQuest();
        if (q.category() == QuestCategory.NPC) did(p, Deed.REQUEST);
        if (q.category() != QuestCategory.MISSION) return;
        Mission m = byTemplate(q.template());
        if (m == null) return;
        QuestData data = QuestEngine.data(p);
        if (!rankDone(data, m.rank())) return;
        // a rank's whole board done: a blessed box of that rank
        ItemStack box = RewardBoxItem.of(BoxKind.BLESSED, m.rank(), 1);
        if (!p.getInventory().add(box) && !box.isEmpty()) p.drop(box, false);
        p.level().playSound(null, p.blockPosition(), SoundEvents.PLAYER_LEVELUP, SoundSource.PLAYERS, 0.7f, 1.2f);
        Notifications.send(p, new SystemNotification(SystemNotification.Kind.REWARD,
                Component.translatable("missions.beyondsolo.rank_done", m.rank().displayName()),
                Component.translatable("missions.beyondsolo.rank_done.body", m.rank().displayName()), 20 * 8));
        if (done(data) == ALL.size()) SystemAPI.setTitle(p, TITLE);
    }

    private Missions() {}
}
