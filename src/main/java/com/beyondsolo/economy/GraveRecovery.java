package com.beyondsolo.economy;

import com.beyondsolo.BeyondSolo;
import com.beyondsolo.association.Association;
import com.beyondsolo.notify.Notifications;
import com.beyondsolo.notify.SystemNotification;
import com.beyondsolo.quest.Quest;
import com.beyondsolo.quest.QuestBuilder;
import com.beyondsolo.quest.QuestCategory;
import com.beyondsolo.quest.QuestEngine;
import com.beyondsolo.quest.situation.Run;
import com.beyondsolo.system.SystemAPI;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.NonNullList;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * The gravestone link (playtest 0.1.6): a hunter who falls out in the world finds, when they get up, the System
 * offering to bring their grave's things to them for {@link #FEE} gold, the same fee it asks to carry gear out of a
 * gate ({@link GearRecovery}). Accept ([J] or the quest log) and the grave empties into their hands, every item back
 * in the slot it was in when that slot is free; decline, or let the offer run out, and the grave waits where it is
 * for them to walk back to. While the offer is open the grave is marked like a waypoint, so the hunter sees how far
 * the walk would be. The graves themselves are the pack's grave mod's ({@link Graves}).
 */
@EventBusSubscriber(modid = BeyondSolo.MOD_ID)
public final class GraveRecovery {
    /** The offer's quest template (a {@link QuestCategory#SERVICE}: answered on the spot, never started). */
    public static final String TEMPLATE = BeyondSolo.id("service/grave").toString();
    /** What the System asks to bring a grave's things back. */
    public static final long FEE = GearRecovery.FEE;
    /** How long the offer stays open. */
    public static final int OFFER_TICKS = 20 * 60 * 3;
    /** The waypoint kind the grave is marked with (label and icon in {@code client.npc.NpcMarkers}). */
    public static final String WAYPOINT_KIND = "grave";

    /** Hooks the offer's answer into the quest engine (from {@code EconomyModule.init}). */
    public static void init() {
        QuestEngine.answerOffers(TEMPLATE, GraveRecovery::answer);
    }

    @SubscribeEvent
    static void onRespawn(PlayerEvent.PlayerRespawnEvent event) {
        if (!event.isEndConquered() && event.getEntity() instanceof ServerPlayer p) offerNewest(p);
    }

    /** Once a second: an offer whose grave was emptied some other way (its owner walked back) is taken away. */
    @SubscribeEvent
    static void onTick(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer p) || p.tickCount % 20 != 11) return;
        for (Quest q : List.copyOf(QuestEngine.data(p).offers())) {
            if (!TEMPLATE.equals(q.template())) continue;
            ServerLevel level = level(p, q);
            BlockPos pos = level == null ? null : Run.waypoint(q, level.dimension());
            if (level != null && pos != null && !level.isLoaded(pos)) continue;
            if (pos == null || !holdsAnything(Graves.at(level, pos))) QuestEngine.decline(p, q.id());
        }
    }

    // ------------------------------------------------------------------ the offer

    /**
     * Looks for the hunter's grave where they last fell and, if it holds anything, offers to bring it back. Returns
     * that grave, or null if there is none (no grave mod, no grave, or a death the System already carried out).
     */
    @Nullable
    public static Graves.Grave offerNewest(ServerPlayer p) {
        if (!SystemAPI.hasSystem(p) || !SystemAPI.isAwakened(p) || !Graves.any()) return null;
        Graves.Grave grave = newest(p);
        if (!holdsAnything(grave)) return null;
        offer(p, p.getLastDeathLocation().map(GlobalPos::dimension).orElse(Level.OVERWORLD), grave);
        return grave;
    }

    /** The hunter's newest grave near where they last fell, or null. */
    @Nullable
    public static Graves.Grave newest(ServerPlayer p) {
        Optional<GlobalPos> last = p.getLastDeathLocation();
        if (last.isEmpty()) return null;
        ServerLevel level = p.server.getLevel(last.get().dimension());
        if (level == null || GearRecovery.fleeting(level)) return null;
        return Graves.newest(level, last.get().pos(), p.getUUID());
    }

    /** Offers to bring back a grave in {@code dimension}. An older grave's offer is taken away first. */
    public static void offer(ServerPlayer p, ResourceKey<Level> dimension, Graves.Grave grave) {
        withdraw(p);
        BlockPos pos = grave.pos();
        CompoundTag extra = new CompoundTag();
        Run.setWaypoint(extra, dimension, pos);
        extra.putBoolean(Run.WAYPOINT_OFFERED, true);
        extra.putString(Association.WAYPOINT_KIND, WAYPOINT_KIND);
        Quest q = QuestBuilder.of(TEMPLATE, QuestCategory.SERVICE, p).fixed()
                .title(Component.translatable("quest.beyondsolo.service.grave"))
                .description(Component.translatable("quest.beyondsolo.service.grave.desc",
                        Component.translatable("quest.beyondsolo.service.grave.at", pos.getX(), pos.getY(), pos.getZ(), place(dimension)), grave.items(), FEE))
                .custom(BeyondSolo.id("grave_recovered").toString(), 1, Component.translatable("quest_objective.beyondsolo.service.grave", FEE))
                .extra(extra)
                .build();
        Component accept = Component.keybind("key.beyondsolo.accept_quest");
        Component body = p.level().dimension().equals(dimension)
                ? Component.translatable("notify.beyondsolo.grave_offer.body", distance(p.blockPosition(), pos), FEE, accept)
                : Component.translatable("notify.beyondsolo.grave_offer.body_away", place(dimension), FEE, accept);
        QuestEngine.offer(p, q, OFFER_TICKS, new SystemNotification(SystemNotification.Kind.QUEST,
                Component.translatable("notify.beyondsolo.grave_offer.title"), body, 20 * 12));
    }

    /** Takes away an open grave offer, if there is one. */
    public static void withdraw(ServerPlayer p) {
        for (Quest q : List.copyOf(QuestEngine.data(p).offers())) {
            if (TEMPLATE.equals(q.template())) QuestEngine.decline(p, q.id());
        }
    }

    /** The open grave offer, or null. */
    @Nullable
    public static Quest openOffer(ServerPlayer p) {
        for (Quest q : QuestEngine.data(p).offers()) if (TEMPLATE.equals(q.template())) return q;
        return null;
    }

    /** The hunter took the offer: the System empties the grave into their hands, if they can pay. */
    static boolean answer(ServerPlayer p, Quest offer) {
        ServerLevel level = level(p, offer);
        BlockPos pos = level == null ? null : Run.waypoint(offer, level.dimension());
        Graves.Grave grave = pos == null ? null : Graves.at(level, pos);
        if (!holdsAnything(grave) || !grave.owner().equals(p.getUUID())) {
            Notifications.send(p, SystemNotification.of(SystemNotification.Kind.ALERT,
                    Component.translatable("notify.beyondsolo.grave_gone.title"), Component.translatable("notify.beyondsolo.grave_gone.body")));
            return true;
        }
        long gold = Economy.gold(p);
        if (gold < FEE) {
            Notifications.send(p, SystemNotification.of(SystemNotification.Kind.ALERT,
                    Component.translatable("notify.beyondsolo.grave_gold.title"), Component.translatable("notify.beyondsolo.grave_gold.body", FEE, gold)));
            return false;
        }
        recover(p, level, grave, FEE);
        return true;
    }

    // ------------------------------------------------------------------ bringing it back

    /**
     * Brings a grave's things to its owner and charges {@code fee} gold (0: an operator's doing). The grave is gone
     * afterwards. Returns how many items came back.
     */
    public static int recover(ServerPlayer p, ServerLevel level, Graves.Grave grave, long fee) {
        BlockPos at = grave.pos();
        Graves.Contents taken = grave.take();
        if (fee > 0) Economy.spend(p, fee, Economy.Reason.RECOVERY);
        int count = taken.count();
        restore(p, taken);
        grave.forget(p, taken);
        withdraw(p);

        // the grave sinks away where it stood, and the things come out of the System's keeping round the hunter
        level.sendParticles(ParticleTypes.SOUL, at.getX() + 0.5, at.getY() + 0.5, at.getZ() + 0.5, 12, 0.3, 0.35, 0.3, 0.03);
        level.sendParticles(ParticleTypes.REVERSE_PORTAL, at.getX() + 0.5, at.getY() + 0.6, at.getZ() + 0.5, 40, 0.35, 0.5, 0.35, 0.06);
        level.playSound(null, at, SoundEvents.SOUL_ESCAPE.value(), SoundSource.BLOCKS, 1f, 0.8f);
        ServerLevel here = p.serverLevel();
        here.sendParticles(ParticleTypes.REVERSE_PORTAL, p.getX(), p.getY() + 1, p.getZ(), 50, 0.45, 0.8, 0.45, 0.04);
        here.sendParticles(ParticleTypes.END_ROD, p.getX(), p.getY() + 1, p.getZ(), 10, 0.4, 0.7, 0.4, 0.02);
        here.playSound(null, p.blockPosition(), SoundEvents.ENDER_CHEST_OPEN, SoundSource.PLAYERS, 0.6f, 1.4f);
        here.playSound(null, p.blockPosition(), SoundEvents.AMETHYST_CLUSTER_BREAK, SoundSource.PLAYERS, 0.6f, 1.6f);

        Notifications.send(p, SystemNotification.of(SystemNotification.Kind.REWARD,
                Component.translatable("notify.beyondsolo.grave_recovered.title"),
                fee > 0 ? Component.translatable("notify.beyondsolo.grave_recovered.body", count, fee)
                        : Component.translatable("notify.beyondsolo.grave_recovered.body_free", count)));
        return count;
    }

    /**
     * Puts a grave's things back: each into the slot it was in (whatever the hunter picked up since moves over), the
     * rest as gear carried out of a gate comes back ({@link GearRecovery#giveBack}).
     */
    static void restore(ServerPlayer p, Graves.Contents c) {
        Inventory inv = p.getInventory();
        List<ItemStack> rest = new ArrayList<>();
        for (int i = 0; i < c.main().size(); i++) put(inv.items, i, c.main().get(i), rest);
        for (int i = 0; i < c.armor().size(); i++) put(inv.armor, i, c.armor().get(i), rest);
        for (int i = 0; i < c.offhand().size(); i++) put(inv.offhand, i, c.offhand().get(i), rest);
        rest.addAll(c.other());
        GearRecovery.giveBack(p, rest);
        inv.setChanged();
        p.containerMenu.broadcastChanges();
    }

    private static void put(NonNullList<ItemStack> slots, int i, ItemStack s, List<ItemStack> rest) {
        if (s.isEmpty()) return;
        if (i >= slots.size()) {
            rest.add(s);
            return;
        }
        ItemStack there = slots.get(i);
        if (!there.isEmpty()) rest.add(there);
        slots.set(i, s);
    }

    // ------------------------------------------------------------------ helpers

    static boolean holdsAnything(@Nullable Graves.Grave grave) {
        return grave != null && grave.items() > 0;
    }

    @Nullable
    private static ServerLevel level(ServerPlayer p, Quest offer) {
        ResourceKey<Level> dim = Run.waypointDimension(offer);
        return dim == null ? null : p.server.getLevel(dim);
    }

    /** A world's name for a message: the three vanilla ones by name, any other by its id. */
    static Component place(ResourceKey<Level> dimension) {
        if (dimension == Level.OVERWORLD || dimension == Level.NETHER || dimension == Level.END) {
            return Component.translatable("place.beyondsolo." + dimension.location().getPath());
        }
        return Component.literal(dimension.location().toString());
    }

    static int distance(BlockPos a, BlockPos b) {
        double dx = a.getX() - b.getX(), dz = a.getZ() - b.getZ();
        return Mth.floor(Math.sqrt(dx * dx + dz * dz) + 0.5);
    }

    private GraveRecovery() {}
}
