package com.beyondsolo.client.screen;

import com.beyondsolo.BeyondSolo;
import com.beyondsolo.client.gfx.Icons;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.function.Supplier;

/**
 * Registry of System window pages, each in one of the window's {@link Section sections}. Call {@link #register}
 * during client setup.
 */
public final class SystemTabs {
    /**
     * The System window's sections, left to right along its header. Picking one shows its pages in the row under the
     * header; a section none of whose pages is visible is left out.
     */
    public enum Section {
        /** Who the hunter is: status, skills, shadows, titles. */
        HUNTER("hunter", Icons.ID_CARD),
        /** What the System asks of them, and what it told them. */
        QUESTS("quests", Icons.EXCLAIM),
        /** Where they can go: gates, the Citadel, home. */
        WORLD("world", Icons.COMPASS),
        /** Who they go with: party and guild. */
        ALLIES("allies", Icons.HANDSHAKE),
        /** What they carry, buy, forge and craft. */
        ITEMS("items", Icons.PACKAGE);

        private final String key;
        private final ResourceLocation icon;

        Section(String key, ResourceLocation icon) {
            this.key = key;
            this.icon = icon;
        }

        public Component title() {
            return Component.translatable("screen.beyondsolo.section." + key);
        }

        public ResourceLocation icon() {
            return icon;
        }
    }

    public record Entry(ResourceLocation id, Section section, int order, Supplier<SystemTab> factory) {}

    private static final List<Entry> ENTRIES = new ArrayList<>();

    public static final ResourceLocation STATUS = BeyondSolo.id("status");
    public static final ResourceLocation QUESTS = BeyondSolo.id("quests");
    public static final ResourceLocation LOG = BeyondSolo.id("log");

    /**
     * Adds or replaces a page in a section. Sections keep their order; inside one, lower {@code order} goes further
     * left. Core uses 0 (Status, in HUNTER), 100 (Quests) and 1000 (Log, both in QUESTS). The quest engine can
     * replace {@link #QUESTS}.
     */
    public static synchronized void register(ResourceLocation id, Section section, int order, Supplier<SystemTab> factory) {
        ENTRIES.removeIf(e -> e.id().equals(id));
        ENTRIES.add(new Entry(id, section, order, factory));
        ENTRIES.sort(Comparator.comparing(Entry::section).thenComparingInt(Entry::order));
    }

    /** Every page, section by section. */
    public static synchronized List<Entry> entries() {
        return List.copyOf(ENTRIES);
    }

    static void registerDefaults() {
        register(STATUS, Section.HUNTER, 0, StatusTab::new);
        register(QUESTS, Section.QUESTS, 100, QuestsTab::new);
        register(LOG, Section.QUESTS, 1000, LogTab::new);
    }

    private SystemTabs() {}
}
