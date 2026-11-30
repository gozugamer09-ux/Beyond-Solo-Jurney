package com.beyondsolo.quest.mission;

import com.beyondsolo.quest.QuestObjective;
import com.beyondsolo.quest.RankScaling;
import com.beyondsolo.system.PlayerRank;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

import java.util.function.Supplier;
import java.util.function.ToLongFunction;

/**
 * One mission on the System's board ({@link Missions}): a system of the mod for the hunter to try, at the rank it belongs
 * to, with one goal, where to go for it and what it pays.
 *
 * <p>Texts ({@code assets/beyondsolo_missions/lang}): {@code mission.beyondsolo.<id>} the title, {@code .desc} what the
 * system is and how to get at it ({@code %1$s} is the System window's key), {@code .goal} the objective line
 * ({@code %1$s} is the count, or {@link Goal#arg}).</p>
 *
 * @param id     the mission's own name; its quest is {@code beyondsolo:mission/<id>}
 * @param rank   the hunter rank whose board it is on: open to hunters of that rank and above
 * @param icon   the System icon drawn for it ({@code textures/gui/icon/<icon>.png})
 * @param page   the System window page it is done at (its id's path: "shop", "forge"...), or "" if it is done out in the
 *               world; the board then offers to go there
 * @param place  where in the world it is done when there is no page ({@code missions.beyondsolo.place.<place>})
 * @param goal   what it asks
 * @param xp     the XP it pays at E rank and level 1, grown by its rank and the hunter's level like any quest's
 *               ({@link RankScaling#xp}); a quest also pays a quarter of its XP in gold
 * @param points stat points it pays, as they are
 * @param item   an item it pays, or null
 */
public record Mission(String id, PlayerRank rank, String icon, String page, String place, Goal goal, long xp, int points,
                      @Nullable Supplier<ItemStack> item) {

    /** How a mission's goal is counted. */
    public enum Kind {
        /**
         * Something the hunter does from the moment they take it: a hook somewhere in the mod reports the deed
         * ({@link Missions#did}).
         */
        DEED,
        /** A number from the hunter's records, counted from what it was when they took the mission. */
        SINCE,
        /** A number from the hunter's records as it stands: done at once if they are already there. */
        REACH
    }

    /**
     * What a mission asks.
     *
     * @param kind   how it is counted
     * @param count  how much of it
     * @param deed   the deed that counts ({@link Kind#DEED}), else null
     * @param read   the record it is read from ({@link Kind#SINCE}, {@link Kind#REACH}), else null; server side only
     * @param arg    what the goal's line names in place of the count (a standing's name), or null
     */
    public record Goal(Kind kind, int count, @Nullable Missions.Deed deed, @Nullable ToLongFunction<ServerPlayer> read,
                       @Nullable Supplier<Component> arg) {
        public static Goal deed(Missions.Deed deed, int count) {
            return new Goal(Kind.DEED, count, deed, null, null);
        }

        public static Goal since(ToLongFunction<ServerPlayer> read, int count) {
            return new Goal(Kind.SINCE, count, null, read, null);
        }

        public static Goal reach(ToLongFunction<ServerPlayer> read, int count) {
            return new Goal(Kind.REACH, count, null, read, null);
        }

        /** A goal that is simply met or not: shown as a plain line. */
        public static Goal reach(ToLongFunction<ServerPlayer> read, Supplier<Component> arg) {
            return new Goal(Kind.REACH, 1, null, read, arg);
        }

        /** How its line shows: a count ("2/3") unless there is only the one thing to do. */
        public QuestObjective.Display display() {
            return count > 1 ? QuestObjective.Display.COUNT : QuestObjective.Display.NONE;
        }
    }

    /** The quest template of the mission. */
    public String template() {
        return Missions.PREFIX + id;
    }

    /** The CUSTOM objective key its goal is counted under: the deed's own, or the mission's. */
    public String key() {
        return goal.kind() == Kind.DEED && goal.deed() != null ? goal.deed().key() : Missions.PREFIX + id;
    }

    public Component title() {
        return Component.translatable("mission.beyondsolo." + id);
    }

    /** What the system is and how to get at it, with the System window's key in it. */
    public Component description() {
        return Component.translatable("mission.beyondsolo." + id + ".desc", Component.keybind("key.beyondsolo.open_system"));
    }

    /** The objective's line. */
    public Component goalLine() {
        return Component.translatable("mission.beyondsolo." + id + ".goal", goal.arg() != null ? goal.arg().get() : goal.count());
    }

    /** Where it is done: the page's name is the client's to give; this is the place out in the world. */
    public Component placeName() {
        return Component.translatable("missions.beyondsolo.place." + place);
    }

    /** The XP it pays a hunter of {@code level}. */
    public long xpAt(int level) {
        return RankScaling.xp(xp, rank.tier(), level);
    }
}
