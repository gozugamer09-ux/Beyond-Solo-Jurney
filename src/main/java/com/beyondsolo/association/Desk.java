package com.beyondsolo.association;

import org.jetbrains.annotations.Nullable;

import java.util.Locale;

/**
 * What one of the association's people does. A zone with no hall (the open-air pavilion of older worlds) has one
 * officer who does everything at the {@link #OFFICE} and a broker outside; the Hunter Association's hall
 * ({@link AssociationHall}) gives each desk a room of its own, and an officer there serves only their desk's tabs of the
 * office window.
 */
public enum Desk {
    /** The office of a zone with no hall, or one opened by a command: every tab. */
    OFFICE(AssociationNpc.Role.OFFICER, Association.TAB_CONTRACTS, Association.TAB_PERMITS, Association.TAB_EXAM,
            Association.TAB_STANDING, Association.TAB_HIRE, Association.TAB_GUILDS, Association.TAB_DUELS),
    /** The lobby's counter: the contract board and gate permits. */
    RECEPTION(AssociationNpc.Role.OFFICER, Association.TAB_CONTRACTS, Association.TAB_PERMITS),
    /** The registry: the rank exam, the hunter's standing, the national-level hunters. */
    REGISTRY(AssociationNpc.Role.OFFICER, Association.TAB_EXAM, Association.TAB_STANDING, Association.TAB_DUELS),
    /** Dispatch: porters and freelance hunters for hire. */
    DISPATCH(AssociationNpc.Role.OFFICER, Association.TAB_HIRE),
    /** Guild relations: the great guilds' offers and the hunter's contract with one. */
    GUILDS(AssociationNpc.Role.OFFICER, Association.TAB_GUILDS),
    /** The exchange: the System's shop, over a counter. */
    EXCHANGE(AssociationNpc.Role.OFFICER),
    /** The gate broker's back room. */
    BROKER(AssociationNpc.Role.BROKER);

    private final AssociationNpc.Role role;
    private final int tabs;

    Desk(AssociationNpc.Role role, int... tabs) {
        this.role = role;
        int mask = 0;
        for (int t : tabs) mask |= 1 << t;
        this.tabs = mask;
    }

    /** Which of the two kinds of person keeps this desk (which entity type). */
    public AssociationNpc.Role role() {
        return role;
    }

    /** The office window's tabs served here, one bit each ({@code 1 << tab}); none for the exchange and the broker. */
    public int tabMask() {
        return tabs;
    }

    public boolean serves(int tab) {
        return (tabs & (1 << tab)) != 0;
    }

    /** The first tab served here, or the contracts if none. */
    public int firstTab() {
        return tabs == 0 ? Association.TAB_CONTRACTS : Integer.numberOfTrailingZeros(tabs);
    }

    /** A hall desk: one with a room of its own (everything but the old office). */
    public boolean inHall() {
        return this != OFFICE;
    }

    /** Its name in saves, in the hall's station list and in lang keys. */
    public String id() {
        return name().toLowerCase(Locale.ROOT);
    }

    @Nullable
    public static Desk byId(String id) {
        for (Desk d : values()) {
            if (d.id().equals(id)) return d;
        }
        return null;
    }

    public static Desk byIndex(int i) {
        Desk[] all = values();
        return i >= 0 && i < all.length ? all[i] : OFFICE;
    }
}
