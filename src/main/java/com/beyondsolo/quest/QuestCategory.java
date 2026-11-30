package com.beyondsolo.quest;

import net.minecraft.network.chat.Component;

/**
 * Where a quest came from. Picks its colour, its label and how it behaves when it is offered.
 * NPC and GATE are reserved for the villager and gate modules.
 */
public enum QuestCategory {
    /** The System's own quest line, handed out after the evaluation. */
    SET(0xFF5FD0FF),
    /** Resets every in-game day. Unfinished at the end of the day = failed. */
    DAILY(0xFF8BE28B),
    /** Started by something the player ran into. Offered: the player can accept or let it go. */
    SURPRISE(0xFFFFD166),
    /** Started by danger. Forced: accepted on the spot, and fleeing or dying fails it. */
    EMERGENCY(0xFFFF5D6C),
    /** Given by a villager or other NPC (NPC module). */
    NPC(0xFFC79BFF),
    /** Part of a gate run (gate module). */
    GATE(0xFFB9EDFF),
    /**
     * Never announced: the System only reveals it once it is already done, as a reward for something brave or unusual
     * the player did on their own (see {@code quest.situation.Secrets}).
     */
    SECRET(0xFFFF8AD0),
    /** A contract, permit, rank exam or broker's lead from the Hunter Association ({@code association} module). */
    ASSOCIATION(0xFF8FB4FF),
    /** The hunter's own story ({@code story} module): it can't be given up, and it waits as long as it takes. */
    STORY(0xFFFFB38A),
    /**
     * A mission the hunter took from the System's board ({@code quest.mission.Missions}): one per system, by rank. It
     * waits as long as it takes and can be given up for nothing (and taken again).
     */
    MISSION(0xFF5CE6C8),
    /**
     * Not a quest to do but something the System offers to do for the hunter, for a price (bringing a grave's gear
     * back: {@code economy.GraveRecovery}). Only ever offered: accepting it is answered on the spot through
     * {@link QuestEngine#answerOffers}, never started.
     */
    SERVICE(0xFFCFD8E6);

    private final int color;

    QuestCategory(int color) {
        this.color = color;
    }

    public int color() {
        return color;
    }

    public Component displayName() {
        return Component.translatable("quest_category.beyondsolo." + name().toLowerCase());
    }

    public static QuestCategory byName(String name) {
        for (QuestCategory c : values()) if (c.name().equalsIgnoreCase(name)) return c;
        return SET;
    }
}
