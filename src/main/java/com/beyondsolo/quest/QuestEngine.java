package com.beyondsolo.quest;

import com.beyondsolo.BeyondSolo;
import com.beyondsolo.evaluation.EvaluationManager;
import com.beyondsolo.network.QuestEventPayload;
import com.beyondsolo.network.QuestSyncPayload;
import com.beyondsolo.notify.Notifications;
import com.beyondsolo.notify.SystemNotification;
import com.beyondsolo.quest.trigger.QuestTriggers;
import com.beyondsolo.registry.ModAttachments;
import com.beyondsolo.system.SystemAPI;
import com.beyondsolo.util.ServerScheduler;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Predicate;

/**
 * Runs a player's quests: offering, starting, counting progress, completing (rewards) and failing (penalties).
 * Server side only. Every change is synced to the player's client, which animates the big moments.
 *
 * <p>Other modules: build a quest with {@link QuestBuilder} or {@link QuestTemplates}, then {@link #offer} it
 * (the player can accept or let it go) or {@link #start} it (it is theirs right away). Advance your own
 * objectives with {@link #progress(ServerPlayer, String, int)}. Listen to {@link QuestEvent}s.</p>
 */
public final class QuestEngine {
    /** How long a surprise quest offer stays open. */
    public static final int OFFER_TICKS = 20 * 45;
    public static final int MAX_OFFERS = 3;
    private static final long DAY = 24000L;

    public static QuestData data(Player player) {
        return player.getData(ModAttachments.QUESTS);
    }

    public static long gameTime(ServerPlayer player) {
        return player.server.overworld().getGameTime();
    }

    public static long day(ServerPlayer player) {
        return player.server.overworld().getDayTime() / DAY;
    }

    // ------------------------------------------------------------------ lifecycle

    /** Offers a quest: a pop-up asks the player to accept it. It disappears after {@code expireTicks}. */
    public static void offer(ServerPlayer player, Quest quest, int expireTicks) {
        offer(player, quest, expireTicks, new SystemNotification(SystemNotification.Kind.QUEST,
                Component.translatable("quest.beyondsolo.offer.title", quest.title()),
                Component.translatable("quest.beyondsolo.offer.body", quest.description(), Component.keybind("key.beyondsolo.accept_quest")),
                Math.min(expireTicks, 20 * 12)));
    }

    /**
     * Offers a quest with a pop-up of the caller's own (a System service words its offer its own way). When the
     * player already has {@link #MAX_OFFERS} open, the oldest one goes, a System service last.
     */
    public static void offer(ServerPlayer player, Quest quest, int expireTicks, SystemNotification announcement) {
        if (quest.isForced()) {
            start(player, quest);
            return;
        }
        QuestData data = data(player);
        List<Quest> offers = data.offers();
        if (offers.size() >= MAX_OFFERS) {
            Quest oldest = offers.stream().filter(o -> o.category() != QuestCategory.SERVICE).findFirst().orElse(offers.get(0));
            data.remove(oldest);
        }
        quest.offer(gameTime(player) + expireTicks);
        data.add(quest);
        Notifications.send(player, announcement);
        sync(player);
    }

    /**
     * Something that answers an accepted offer itself instead of starting it as a quest: a System service that does
     * its work on the spot (see {@link QuestCategory#SERVICE}). Returns true if the offer is used up (it is taken
     * away), false to leave it open (it told the player why, e.g. not enough gold).
     */
    @FunctionalInterface
    public interface OfferAnswer {
        boolean accept(ServerPlayer player, Quest offer);
    }

    private static final Map<String, OfferAnswer> ANSWERS = new ConcurrentHashMap<>();

    /** Accepting an offer made from {@code template} calls {@code answer} instead of starting the quest. */
    public static void answerOffers(String template, OfferAnswer answer) {
        ANSWERS.put(template, answer);
    }

    /** Gives the player a quest right away, with the "quest accepted" moment. */
    public static void start(ServerPlayer player, Quest quest) {
        QuestData data = data(player);
        if (!data.all().contains(quest)) data.add(quest);
        quest.activate(gameTime(player));
        if (quest.category() == QuestCategory.DAILY) quest.setDeadline(gameTime(player) + DAY - player.server.overworld().getDayTime() % DAY);
        refresh(player, quest);
        sync(player);
        event(player, QuestEventPayload.ACCEPTED, quest, 0);
        if (quest.isForced()) {
            player.level().playSound(null, player.blockPosition(), SoundEvents.RAID_HORN.value(), SoundSource.PLAYERS, 0.35f, 1.6f);
        }
        NeoForge.EVENT_BUS.post(new QuestEvent.Started(player, quest));
        if (quest.isComplete()) finish(player, quest);
    }

    /** Starts a template by id. Returns the quest, or null if there is no such template. */
    @Nullable
    public static Quest start(ServerPlayer player, String template, QuestTemplate.Context context) {
        Quest q = QuestTemplates.create(template, player, context);
        if (q != null) start(player, q);
        return q;
    }

    public static boolean accept(ServerPlayer player, UUID id) {
        Quest q = data(player).find(id);
        if (q == null || q.status() != Quest.Status.OFFERED) return false;
        OfferAnswer answer = ANSWERS.get(q.template());
        if (answer != null) {
            if (answer.accept(player, q)) {
                data(player).remove(q);
                sync(player);
            }
            return true;
        }
        start(player, q);
        return true;
    }

    /** The accept key: takes the newest open offer. */
    public static boolean acceptLatest(ServerPlayer player) {
        List<Quest> offers = data(player).offers();
        return !offers.isEmpty() && accept(player, offers.get(offers.size() - 1).id());
    }

    public static void decline(ServerPlayer player, UUID id) {
        QuestData data = data(player);
        Quest q = data.find(id);
        if (q == null || q.status() != Quest.Status.OFFERED) return;
        data.remove(q);
        sync(player);
    }

    /**
     * Gives up an active quest. Story quests can't be abandoned; a mission goes back on the board for nothing (it is not
     * a failure: it can be taken again); the rest fail with half their penalty.
     */
    public static boolean abandon(ServerPlayer player, UUID id) {
        Quest q = data(player).find(id);
        if (q == null || !q.isTaken() || q.category() == QuestCategory.SET || q.category() == QuestCategory.STORY) return false;
        if (q.category() == QuestCategory.MISSION) {
            drop(player, q);
            com.beyondsolo.quest.mission.Missions.givenUp(player, q);
            return true;
        }
        fail(player, q, QuestEvent.FailReason.ABANDONED);
        return true;
    }

    /** Every objective is done: completes the quest, or makes it READY if it has to be handed in first. */
    public static void finish(ServerPlayer player, Quest quest) {
        if (quest.needsTurnIn()) markReady(player, quest);
        else complete(player, quest);
    }

    /** The objectives are done; the player is told to bring the quest back to its giver. */
    static void markReady(ServerPlayer player, Quest quest) {
        if (quest.status() != Quest.Status.ACTIVE) return;
        quest.markReady();
        sync(player);
        event(player, QuestEventPayload.READY, quest, 0);
        QuestGiver giver = quest.giver();
        Notifications.send(player, new SystemNotification(SystemNotification.Kind.QUEST,
                Component.translatable("quest.beyondsolo.ready.title", quest.title()),
                Component.translatable("quest.beyondsolo.ready.body", giver == null ? Component.empty() : giver.name()), 20 * 8));
        player.level().playSound(null, player.blockPosition(), SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.PLAYERS, 0.8f, 1.4f);
        NeoForge.EVENT_BUS.post(new QuestEvent.Ready(player, quest));
    }

    /**
     * Hands a READY quest in: takes the items its delivery objectives ask for and completes it.
     * Returns false (and puts it back in progress) if the player no longer has everything.
     */
    public static boolean turnIn(ServerPlayer player, Quest quest) {
        if (quest.status() != Quest.Status.READY) return false;
        refresh(player, quest);
        if (!quest.isComplete()) {
            quest.unready();
            sync(player);
            return false;
        }
        for (QuestObjective o : quest.objectives()) {
            if (o.type() == ObjectiveType.COLLECT && o.consume()) take(player, o.target(), o.required());
        }
        complete(player, quest);
        return true;
    }

    /** Removes {@code count} matching items from the inventory (main inventory and offhand). */
    private static void take(ServerPlayer player, String target, int count) {
        int left = count;
        List<ItemStack> stacks = new ArrayList<>(player.getInventory().items);
        stacks.addAll(player.getInventory().offhand);
        for (ItemStack stack : stacks) {
            if (left <= 0) break;
            if (!Targets.item(target, stack)) continue;
            int n = Math.min(left, stack.getCount());
            stack.shrink(n);
            left -= n;
        }
        player.getInventory().setChanged();
    }

    /**
     * The quest no longer has to be handed in (its giver is gone): a READY quest completes now, and an active
     * one will complete as soon as its objectives are done.
     */
    public static void releaseFromGiver(ServerPlayer player, Quest quest) {
        QuestGiver giver = quest.giver();
        if (giver == null || !giver.turnIn()) return;
        quest.setGiver(giver.withTurnIn(false));
        if (quest.status() == Quest.Status.READY) {
            quest.unready();
            if (quest.isComplete()) complete(player, quest);
        } else {
            sync(player);
        }
    }

    public static void complete(ServerPlayer player, Quest quest) {
        complete(player, quest, null);
    }

    /**
     * Completes the quest, saying how it ended ({@code outcome}, e.g. "You got away." for a survival won by running):
     * the completed moment shows that line under the title.
     */
    public static void complete(ServerPlayer player, Quest quest, @Nullable Component outcome) {
        complete(player, quest, outcome, null);
    }

    /**
     * Completes the quest, saying how it ended, and paying {@code paid} instead of what it promised when that is not
     * null (a survival won by running away pays less than one won by holding out).
     */
    public static void complete(ServerPlayer player, Quest quest, @Nullable Component outcome, @Nullable QuestRewards paid) {
        QuestData data = data(player);
        if (!data.all().remove(quest)) return;
        if (outcome != null) quest.setOutcome(outcome);
        if (paid != null) quest.replaceRewards(paid);
        data.markFinished(quest.template());
        data.countCompleted();

        pay(player, quest);

        // a little light for everyone else around; the player gets the big moment on screen
        if (player.level() instanceof ServerLevel level) {
            Vec3 p = player.position();
            for (int i = 0; i < 24; i++) {
                double a = i / 24.0 * Math.PI * 2;
                level.sendParticles(ParticleTypes.END_ROD, p.x + Math.cos(a) * 1.2, p.y + 0.15, p.z + Math.sin(a) * 1.2, 1, 0, 0.12, 0, 0.02);
            }
            level.playSound(null, player.blockPosition(), SoundEvents.PLAYER_LEVELUP, SoundSource.PLAYERS, 0.5f, 1.5f);
        }

        sync(player);
        event(player, QuestEventPayload.COMPLETED, quest, 0);
        NeoForge.EVENT_BUS.post(new QuestEvent.Completed(player, quest));

        String next = QuestTemplates.nextInLine(quest.template());
        if (next != null && !data.hasFinished(next)) {
            ServerScheduler.schedule(20 * 5, () -> {
                if (!player.hasDisconnected() && !data(player).has(next)) start(player, next, QuestTemplate.Context.NONE);
            });
        }
    }

    /** Hands out what a quest pays: XP, stat points, mana, items and its title. */
    static void pay(ServerPlayer player, Quest quest) {
        QuestRewards r = quest.rewards();
        if (r.xp() > 0) {
            ResourceLocation source = ResourceLocation.tryParse(quest.template());
            SystemAPI.grantXp(player, r.xp(), source == null ? BeyondSolo.id("quest") : source);
        }
        if (r.statPoints() > 0) SystemAPI.addStatPoints(player, r.statPoints());
        if (r.mana() > 0) SystemAPI.restoreMana(player, r.mana());
        if (!r.title().isEmpty()) SystemAPI.setTitle(player, r.title());
        for (ItemStack stack : r.items()) {
            ItemStack give = stack.copy();
            if (!player.getInventory().add(give) && !give.isEmpty()) player.drop(give, false);
        }
    }

    public static void fail(ServerPlayer player, Quest quest, QuestEvent.FailReason reason) {
        fail(player, quest, reason, null);
    }

    /** Fails the quest, saying what happened ({@code outcome}, e.g. "It got away."), shown in place of the plain reason. */
    public static void fail(ServerPlayer player, Quest quest, QuestEvent.FailReason reason, @Nullable Component outcome) {
        QuestData data = data(player);
        if (!data.all().remove(quest)) return;
        if (outcome != null) quest.setOutcome(outcome);
        data.countFailed();
        QuestPenalty penalty = reason == QuestEvent.FailReason.ABANDONED ? quest.penalty().scaled(0.5f) : quest.penalty();
        // the Penalty Zone takes the place of the exhaustion and debuffs (unless it is switched off)
        boolean zone = penalty.zone() && com.beyondsolo.penalty.PenaltyZone.sentence(player, quest.title());
        if (!zone && !penalty.isNone()) {
            if (penalty.exhaustion() > 0) SystemAPI.addExhaustion(player, penalty.exhaustion());
            if (penalty.debuffSeconds() > 0) {
                int ticks = penalty.debuffSeconds() * 20;
                player.addEffect(new MobEffectInstance(MobEffects.WEAKNESS, ticks, 0));
                player.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, ticks, 0));
            }
        }
        player.level().playSound(null, player.blockPosition(), SoundEvents.BEACON_DEACTIVATE, SoundSource.PLAYERS, 0.6f, 0.7f);
        sync(player);
        event(player, QuestEventPayload.FAILED, quest, reason.ordinal());
        NeoForge.EVENT_BUS.post(new QuestEvent.Failed(player, quest, reason));
    }

    /**
     * The situation changed and the quest with it: {@code to} takes {@code from}'s place (same spot in the list, so it
     * stays where the player is looking), starts its own clock, and the player sees the System rewrite the quest. The old
     * quest neither completes nor fails. With {@code payFrom}, what {@code from} pays is handed out first (a streak that
     * moves up a tier banks the tier it finished).
     */
    public static void branch(ServerPlayer player, Quest from, Quest to, boolean payFrom) {
        QuestData data = data(player);
        int index = data.all().indexOf(from);
        if (index < 0 || !from.isTaken()) return;
        data.all().set(index, to);
        if (payFrom) pay(player, from);
        to.activate(gameTime(player));
        refresh(player, to);
        sync(player);
        PacketDistributor.sendToPlayer(player, new QuestEventPayload(QuestEventPayload.BRANCHED, to.save(player.registryAccess()),
                payFrom ? 1 : 0, from.save(player.registryAccess())));
        player.level().playSound(null, player.blockPosition(), SoundEvents.RESPAWN_ANCHOR_CHARGE, SoundSource.PLAYERS, 0.45f, 1.5f);
        NeoForge.EVENT_BUS.post(new QuestEvent.Branched(player, from, to));
        if (to.status() == Quest.Status.ACTIVE && to.isComplete()) finish(player, to);
    }

    /**
     * A secret quest the player has just done without knowing it was one: it is added and completed at once, so the
     * first they hear of it is the System saying it is complete. Each one is only ever revealed once.
     * Returns false if it was revealed before.
     */
    public static boolean reveal(ServerPlayer player, Quest quest, @Nullable Component outcome) {
        QuestData data = data(player);
        if (data.hasFinished(quest.template()) || data.has(quest.template())) return false;
        for (QuestObjective o : quest.objectives()) o.setProgress(o.required());
        data.add(quest);
        quest.activate(gameTime(player));
        complete(player, quest, outcome);
        return true;
    }

    /** Sets one objective's progress outright (a situation reporting a creature's health, seconds held...). */
    public static void setProgress(ServerPlayer player, Quest quest, int index, int value) {
        if (index < 0 || index >= quest.objectives().size() || !quest.isTaken()) return;
        QuestObjective o = quest.objectives().get(index);
        boolean wasDone = o.done();
        if (!o.setProgress(value)) return;
        if (!wasDone && o.done() && o.counts() && quest.status() == Quest.Status.ACTIVE && !quest.isComplete()) {
            event(player, QuestEventPayload.OBJECTIVE, quest, index);
        }
        sync(player);
        if (quest.status() == Quest.Status.ACTIVE && quest.isComplete()) finish(player, quest);
    }

    /** Takes a quest away without it completing or failing (an operator command moving a story along). */
    public static void drop(ServerPlayer player, Quest quest) {
        if (data(player).all().remove(quest)) sync(player);
    }

    /** Wipes every quest and the quest line (used by /system reset). */
    public static void reset(ServerPlayer player) {
        data(player).reset();
        sync(player);
    }

    // ------------------------------------------------------------------ progress

    /** Advances a module's own CUSTOM objectives, e.g. {@code progress(player, "mymod:talk_to_elder", 1)}. */
    public static void progress(ServerPlayer player, String key, int amount) {
        progress(player, ObjectiveType.CUSTOM, o -> o.target().equals(key), amount, null);
    }

    /**
     * Adds {@code amount} to every active objective of {@code type} that {@code matches}.
     * {@code where} is checked against the quest's area for area-only objectives (null = not in any area).
     */
    public static void progress(ServerPlayer player, ObjectiveType type, Predicate<QuestObjective> matches, int amount, @Nullable Vec3 where) {
        if (amount <= 0) return;
        QuestData data = data(player);
        if (data.all().isEmpty()) return;
        boolean changed = false;
        List<Quest> done = new ArrayList<>();
        for (Quest q : data.active()) {
            for (int i = 0; i < q.objectives().size(); i++) {
                QuestObjective o = q.objectives().get(i);
                if (o.type() != type || o.done() || !matches.test(o)) continue;
                if (o.areaOnly() && q.area() != null && (where == null || !q.area().contains(player.level(), where))) continue;
                if (o.setProgress(o.progress() + amount)) {
                    changed = true;
                    if (o.done() && !q.isComplete()) event(player, QuestEventPayload.OBJECTIVE, q, i);
                }
            }
            if (q.status() == Quest.Status.ACTIVE && q.isComplete()) done.add(q);
        }
        if (changed) sync(player);
        for (Quest q : done) finish(player, q);
    }

    /** Re-counts objectives that look at the player's state (items held, level). */
    static boolean refresh(ServerPlayer player, Quest q) {
        boolean changed = false;
        for (int i = 0; i < q.objectives().size(); i++) {
            QuestObjective o = q.objectives().get(i);
            int value;
            if (o.type() == ObjectiveType.COLLECT) {
                value = 0;
                for (ItemStack stack : player.getInventory().items) if (Targets.item(o.target(), stack)) value += stack.getCount();
                for (ItemStack stack : player.getInventory().offhand) if (Targets.item(o.target(), stack)) value += stack.getCount();
            } else if (o.type() == ObjectiveType.LEVEL) {
                value = SystemAPI.get(player).level();
            } else {
                continue;
            }
            boolean wasDone = o.done();
            if (o.setProgress(value)) {
                changed = true;
                if (!wasDone && o.done() && q.status() == Quest.Status.ACTIVE && !q.isComplete()) event(player, QuestEventPayload.OBJECTIVE, q, i);
            }
        }
        return changed;
    }

    // ------------------------------------------------------------------ ticking

    /** Once a second per player: hands out the first quests, the daily, offers and deadlines, triggers. */
    public static void tick(ServerPlayer player) {
        if (!SystemAPI.isAwakened(player)) return;
        QuestData data = data(player);
        boolean changed = false;
        long now = gameTime(player);

        if (!data.started() && !EvaluationManager.isBeingEvaluated(player)) {
            data.setStarted(true);
            data.setDailyDay(day(player));
            start(player, QuestTemplates.SET_LINE.get(0), QuestTemplate.Context.NONE);
            ServerScheduler.schedule(20 * 4, () -> {
                if (!player.hasDisconnected() && !data(player).has(QuestTemplates.DAILY)) start(player, QuestTemplates.DAILY, QuestTemplate.Context.NONE);
            });
            return;
        }
        if (!data.started()) return;

        // a new day: an unfinished daily fails, and a fresh one starts
        long day = day(player);
        if (day != data.dailyDay()) {
            data.setDailyDay(day);
            for (Quest q : List.copyOf(data.active())) {
                if (q.category() == QuestCategory.DAILY) fail(player, q, QuestEvent.FailReason.DAY_ENDED);
            }
            start(player, QuestTemplates.DAILY, QuestTemplate.Context.NONE);
        }

        List<Quest> completed = new ArrayList<>();
        for (Quest q : List.copyOf(data.all())) {
            if (q.status() == Quest.Status.OFFERED) {
                if (q.offerExpires() >= 0 && now >= q.offerExpires()) {
                    data.remove(q);
                    changed = true;
                }
                continue;
            }
            if (q.category() != QuestCategory.DAILY && q.deadline() >= 0 && now >= q.deadline()) {
                // a situation may take the end of the clock over (holding out was the point, or the quest changes)
                if (!NeoForge.EVENT_BUS.post(new QuestEvent.Expiring(player, q, QuestEvent.FailReason.TIME)).isCanceled()) {
                    fail(player, q, QuestEvent.FailReason.TIME);
                }
                continue;
            }
            if (q.area() != null && q.area().left(player.level(), player.position())) {
                if (!NeoForge.EVENT_BUS.post(new QuestEvent.Expiring(player, q, QuestEvent.FailReason.FLED)).isCanceled()) {
                    fail(player, q, QuestEvent.FailReason.FLED);
                }
                continue;
            }
            if (refresh(player, q)) changed = true;
            if (q.status() == Quest.Status.READY && !q.isComplete()) {
                // dropped or used the items it needs: back to work
                q.unready();
                changed = true;
            }
            if (q.status() == Quest.Status.ACTIVE && q.isComplete()) completed.add(q);
        }
        if (changed) sync(player);
        for (Quest q : completed) finish(player, q);

        QuestTriggers.check(player, data);
        com.beyondsolo.quest.situation.Situations.tick(player, data);
    }

    /** The player died: emergencies they were in fail. */
    public static void onDeath(ServerPlayer player) {
        for (Quest q : List.copyOf(data(player).active())) {
            if (q.isForced()) fail(player, q, QuestEvent.FailReason.DIED);
        }
    }

    // ------------------------------------------------------------------ sync

    public static void sync(ServerPlayer player) {
        PacketDistributor.sendToPlayer(player, new QuestSyncPayload(data(player).serializeNBT(player.registryAccess()), gameTime(player)));
    }

    private static void event(ServerPlayer player, int kind, Quest quest, int detail) {
        PacketDistributor.sendToPlayer(player, new QuestEventPayload(kind, quest.save(player.registryAccess()), detail));
    }

    private QuestEngine() {}
}
