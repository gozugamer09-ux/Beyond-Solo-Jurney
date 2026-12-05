package com.beyondsolo.client.duel;

import com.beyondsolo.client.gfx.Anim;
import com.beyondsolo.client.screen.SystemScreen;
import com.beyondsolo.duel.Duel;
import com.beyondsolo.duel.NationalHunter;
import com.beyondsolo.duel.PlayerDuel;
import com.beyondsolo.duel.PlayerDuels;
import com.beyondsolo.network.DuelActionPayload;
import com.beyondsolo.network.DuelPayload;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.UUID;

/**
 * The client's side of the duels: every duel the server has told this player about (their own, and any whose ring
 * they stand near), as last sent, with the national-level hunters or between two hunters ({@link View#pvp}). The HUD
 * ({@link DuelHud}) and the ring in the world read it. And the DUELS page ({@link DuelsTab}): the player's record, the
 * challenges standing, the answer to their last button.
 */
public final class DuelClient {
    /** A duel as the server last sent it, and when that was (client seconds). */
    public static final class View {
        public CompoundTag tag;
        public double at;
        /** When it was first seen over (the result card's clock). */
        public double overAt = -1;
        /** When the challenger was first seen unleashed (the banner's clock). */
        public double unleashedAt = -1;
        /** When the bell was first seen (FIGHT!). */
        public double bellAt = -1;
        /** When this duel was first heard of (the ring is marked out from then). */
        public double seenAt = -1;

        public boolean mine() { return tag.getBoolean("mine"); }
        public NationalHunter who() { return NationalHunter.byIndex(tag.getInt("who")); }
        /** A duel between two hunters, not one with a national-level hunter. */
        public boolean pvp() { return tag.getBoolean("pvp"); }

        /** The other side's colour (opaque): the national-level hunter's own, or a rival hunter's red. */
        public int color() {
            return 0xFF000000 | (pvp() ? PlayerDuels.RIVAL : who().color);
        }

        /** The hunter on the left of the bar: the player, in their own duel; watching, the hunter (the first of two). */
        @Nullable
        public UUID leftId() {
            Minecraft mc = Minecraft.getInstance();
            if (mine() && mc.player != null) return mc.player.getUUID();
            if (pvp()) return tag.getUUID("a");
            return tag.hasUUID("hunter") ? tag.getUUID("hunter") : null;
        }

        /** Between two hunters: the one on the right of the bar (the player's rival, in their own duel). */
        @Nullable
        public UUID rightId() {
            if (!pvp()) return null;
            UUID a = tag.getUUID("a");
            return a.equals(leftId()) ? tag.getUUID("b") : a;
        }

        public String leftName() {
            if (pvp()) return nameOf(leftId());
            Minecraft mc = Minecraft.getInstance();
            return mine() && mc.player != null ? mc.player.getGameProfile().getName() : tag.getString("hunterName");
        }

        public Component rightName() {
            return pvp() ? Component.literal(nameOf(rightId())) : who().displayName();
        }

        /** Between two hunters: the name and level of one of them. */
        public String nameOf(@Nullable UUID id) {
            return tag.getUUID("a").equals(id) ? tag.getString("aName") : tag.getString("bName");
        }

        public int levelOf(@Nullable UUID id) {
            return tag.getUUID("a").equals(id) ? tag.getInt("aLevel") : tag.getInt("bLevel");
        }

        /** Ticks the player has stood outside the ring, in their own duel. */
        public int outside() {
            if (!pvp()) return tag.getInt("outside");
            if (!mine()) return 0;
            return tag.getUUID("a").equals(leftId()) ? tag.getInt("outsideA") : tag.getInt("outsideB");
        }

        /** Between two hunters: how it ended, once it has. */
        @Nullable
        public PlayerDuel.End end() {
            if (!pvp() || !tag.contains("end")) return null;
            return PlayerDuel.End.values()[Math.max(0, Math.min(PlayerDuel.End.values().length - 1, tag.getInt("end")))];
        }
        public Duel.Phase phase() { return Duel.Phase.values()[Math.max(0, Math.min(2, tag.getInt("phase")))]; }
        public Vec3 center() { return new Vec3(tag.getDouble("cx"), tag.getDouble("cy"), tag.getDouble("cz")); }
        public double radius() { return tag.getDouble("r"); }

        /** How it ended, as the hunter on the left sees it (between two hunters: a win, a loss, a draw or called off). */
        @Nullable
        public Duel.Result result() {
            if (pvp()) {
                PlayerDuel.End e = end();
                if (e == null) return null;
                if (e == PlayerDuel.End.CALLED_OFF) return Duel.Result.CALLED_OFF;
                if (!tag.hasUUID("winner")) return Duel.Result.DRAWN;
                return tag.getUUID("winner").equals(leftId()) ? Duel.Result.WON : Duel.Result.LOST;
            }
            return tag.contains("result") ? Duel.Result.values()[Math.max(0, Math.min(Duel.Result.values().length - 1, tag.getInt("result")))] : null;
        }

        /** The national-level hunter (none between two hunters). */
        @Nullable
        public Entity entity() {
            Minecraft mc = Minecraft.getInstance();
            return mc.level == null || pvp() || !tag.contains("entity") ? null : mc.level.getEntity(tag.getInt("entity"));
        }

        /** Game ticks to the bell (the count), and left on the clock. */
        public long toBell() {
            return tag.getLong("fightAt") - gameTime();
        }

        public long left() {
            return tag.getLong("endsAt") - gameTime();
        }

        public UUID id() {
            return tag.getUUID("id");
        }

        /** 0..1: the ring being marked out as it begins, and fading a few seconds after it ends. */
        public float presence() {
            double now = Anim.now();
            float in = seenAt < 0 ? 1 : (float) Math.min(1, (now - seenAt) / 0.7);
            float out = overAt < 0 ? 1 : 1 - (float) Math.max(0, Math.min(1, (now - overAt - 2.5) / 1.5));
            return Math.max(0, Math.min(in, out));
        }
    }

    private static final Map<UUID, View> DUELS = new HashMap<>();

    public static void onSync(DuelPayload p) {
        CompoundTag t = p.data();
        if (t.getBoolean("page")) {
            onPage(t);
            return;
        }
        if (!t.hasUUID("id")) return;
        UUID id = t.getUUID("id");
        View v = DUELS.computeIfAbsent(id, k -> new View());
        v.tag = t;
        v.at = Anim.now();
        if (v.seenAt < 0) {
            v.seenAt = Anim.now();
            // their own duel with another hunter begins: the System window gets out of the way
            Minecraft mc = Minecraft.getInstance();
            if (v.pvp() && v.mine() && v.phase() != Duel.Phase.OVER && mc.screen instanceof SystemScreen) mc.screen.onClose();
        }
        if (v.phase() == Duel.Phase.OVER && v.overAt < 0) v.overAt = Anim.now();
        if (v.phase() == Duel.Phase.FIGHT && v.bellAt < 0) v.bellAt = Anim.now();
    }

    // ================================================================ the DUELS page

    /** The DUELS page as the server last sent it (record, challenges standing, the rules), and when (game time). */
    private static CompoundTag page = new CompoundTag();
    private static long pageAt;
    /** The answer to the player's last button on the page. */
    private static Component outcome = Component.empty();
    private static boolean outcomeOk;
    private static double outcomeAt = -10;

    private static void onPage(CompoundTag t) {
        page = t;
        pageAt = gameTime();
        if (t.contains("outcome")) {
            Minecraft mc = Minecraft.getInstance();
            Component c = mc.level == null ? null : Component.Serializer.fromJson(t.getString("outcome"), mc.level.registryAccess());
            outcome = c == null ? Component.empty() : c;
            outcomeOk = t.getBoolean("ok");
            outcomeAt = Anim.now();
            if (!outcomeOk) mc.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.NOTE_BLOCK_BASS.value(), 0.8f, 0.5f));
        }
    }

    public static CompoundTag page() {
        return page;
    }

    /** Ticks a clock of the page still has (it counted from when the page came in). */
    public static int left(int ticks) {
        return (int) Math.max(0, ticks - (gameTime() - pageAt));
    }

    /** The challenges to the player that still stand. */
    public static int challenges() {
        int n = 0;
        for (var e : page.getList("in", 10)) if (left(((CompoundTag) e).getInt("left")) > 0) n++;
        return n;
    }

    public static Component outcome() {
        return outcome;
    }

    public static boolean outcomeOk() {
        return outcomeOk;
    }

    public static float sinceOutcome() {
        return Anim.since(outcomeAt);
    }

    /** A button of the DUELS page, to the server. */
    public static void send(int action, UUID target) {
        PacketDistributor.sendToServer(new DuelActionPayload(action, target));
    }

    /** A DUELS page button by name (UI test driver). */
    public static int actionNamed(String name) {
        return switch (name) {
            case "challenge" -> DuelActionPayload.CHALLENGE;
            case "accept" -> DuelActionPayload.ACCEPT;
            case "decline" -> DuelActionPayload.DECLINE;
            case "cancel" -> DuelActionPayload.CANCEL;
            case "yield" -> DuelActionPayload.YIELD;
            default -> DuelActionPayload.REFRESH;
        };
    }

    static long gameTime() {
        Minecraft mc = Minecraft.getInstance();
        return mc.level == null ? 0 : mc.level.getGameTime();
    }

    /** The duels to show now: stale ones (no word for a while, or over and done) are dropped. */
    public static Map<UUID, View> duels() {
        double now = Anim.now();
        for (Iterator<View> it = DUELS.values().iterator(); it.hasNext(); ) {
            View v = it.next();
            boolean over = v.overAt >= 0 && now - v.overAt > 6.5;
            boolean stale = v.overAt < 0 && now - v.at > 3.5;
            if (over || stale) it.remove();
        }
        return DUELS;
    }

    /** The duel to put on the HUD: the player's own, else the nearest one being watched. */
    @Nullable
    public static View focus() {
        Minecraft mc = Minecraft.getInstance();
        View best = null;
        double bestD = Double.MAX_VALUE;
        for (View v : duels().values()) {
            if (v.mine()) return v;
            if (mc.player == null) continue;
            double d = mc.player.position().distanceToSqr(v.center());
            if (d < bestD) {
                bestD = d;
                best = v;
            }
        }
        return best;
    }

    public static void reset() {
        DUELS.clear();
        page = new CompoundTag();
        outcome = Component.empty();
        outcomeAt = -10;
    }

    private DuelClient() {}
}
