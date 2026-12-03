package com.beyondsolo.equip;

import com.beyondsolo.item.ItemGrade;
import com.beyondsolo.system.Stat;
import com.beyondsolo.notify.Notifications;
import com.beyondsolo.notify.SystemNotification;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.registries.DeferredItem;
import org.jetbrains.annotations.Nullable;
import top.theillusivec4.curios.api.CuriosApi;
import top.theillusivec4.curios.api.type.inventory.ICurioStacksHandler;
import top.theillusivec4.curios.api.type.inventory.IDynamicStackHandler;

import java.util.EnumSet;
import java.util.Locale;

/**
 * The relics: named accessories with a power of their own ({@link RelicPowers}), worn in the GEAR page's places like
 * any piece of their design and rolling the stat points of their grade (each always the same main stat). Twenty-nine
 * come from the great threats and, rarely, the bosses of A and S rank gates ({@link #randomSingle}), and three make the
 * Crimson King's regalia, which only the Citadel's lord drops and whose power grows with the pieces worn together.
 */
public enum Relic {
    UNDAUNTED_TORC(AccessoryKind.TORC, ItemGrade.MYTHIC, Stat.VIT, 0xFF8A3D),
    RAVENOUS_AMULET(AccessoryKind.AMULET, ItemGrade.DIVINE, Stat.INT, 0xC77DFF),
    WELLSPRING_HOOP(AccessoryKind.HOOP, ItemGrade.LEGENDARY, Stat.INT, 0x5EE0FF),
    SERPENT_SAINT_CUFF(AccessoryKind.EAR_CUFF, ItemGrade.MYTHIC, Stat.SENSE, 0x5FE08A),
    HEADSMAN_BAND(AccessoryKind.BAND, ItemGrade.LEGENDARY, Stat.STR, 0xFF5A5A),
    STORMBORN_RING(AccessoryKind.RING, ItemGrade.MYTHIC, Stat.AGI, 0x8FD8FF),
    SHADOW_COURT_SIGNET(AccessoryKind.SIGNET, ItemGrade.DIVINE, Stat.INT, 0x9D7BFF),
    QUICKSILVER_BANGLE(AccessoryKind.BANGLE, ItemGrade.LEGENDARY, Stat.AGI, 0xD9E6F2),
    BLOOD_PACT_CHAIN(AccessoryKind.CHAIN, ItemGrade.MYTHIC, Stat.STR, 0xE0303F),
    DUSKWALKER_CLOAK(AccessoryKind.CLOAK, ItemGrade.LEGENDARY, null, 0x8A9BB8),
    DREAD_MANTLE(AccessoryKind.CLOAK, ItemGrade.DIVINE, null, 0xFFCF4A),
    CUTTHROAT_GAUNTLETS(AccessoryKind.GLOVES, ItemGrade.MYTHIC, null, 0xFF4060),
    HAWKEYE_GRIPS(AccessoryKind.GLOVES, ItemGrade.LEGENDARY, null, 0xFFD27A),
    HEARTHFIRE_SHARD(AccessoryKind.SHARD_PENDANT, ItemGrade.LEGENDARY, Stat.INT, 0xFFA04A),
    HUNTMASTER_FANGS(AccessoryKind.FANG_NECKLACE, ItemGrade.MYTHIC, Stat.STR, 0xE8D9B0),
    SEALKEEPER_TALISMAN(AccessoryKind.TALISMAN, ItemGrade.LEGENDARY, Stat.VIT, 0x7FE0C8),
    WINDRIDER_FEATHER(AccessoryKind.FEATHER_EARRING, ItemGrade.LEGENDARY, Stat.AGI, 0xBFE8FF),
    NIGHTWATCH_TASSEL(AccessoryKind.TASSEL_EARRING, ItemGrade.LEGENDARY, Stat.SENSE, 0x8FA8FF),
    STARGAZER_STUD(AccessoryKind.STUD, ItemGrade.DIVINE, Stat.INT, 0xB8C8FF),
    VIPERS_COIL(AccessoryKind.SERPENT_RING, ItemGrade.LEGENDARY, Stat.AGI, 0x6FE06F),
    BEASTCLAW_RING(AccessoryKind.CLAW_RING, ItemGrade.MYTHIC, Stat.STR, 0xFF9A5A),
    THORNWOVEN_RING(AccessoryKind.THORN_RING, ItemGrade.LEGENDARY, Stat.VIT, 0x9AD35A),
    PILGRIM_BEADS(AccessoryKind.BEAD_BRACELET, ItemGrade.LEGENDARY, Stat.VIT, 0xE0C890),
    IRONBREAKER_CUFF(AccessoryKind.SPIKED_CUFF, ItemGrade.MYTHIC, Stat.STR, 0xC0C8D0),
    WANDERER_CHARMS(AccessoryKind.CHARM_BRACELET, ItemGrade.LEGENDARY, Stat.SENSE, 0xFFD86A),
    GALEWIND_SCARF(AccessoryKind.SCARF, ItemGrade.MYTHIC, null, 0x9FF0E0),
    BANNERBEARER_CAPELET(AccessoryKind.CAPELET, ItemGrade.DIVINE, null, 0xFFE28A),
    FENCER_BRACERS(AccessoryKind.BRACERS, ItemGrade.LEGENDARY, null, 0xFFC0A0),
    IRONFIST_WRAPS(AccessoryKind.HAND_WRAPS, ItemGrade.MYTHIC, null, 0xFF6A4A),
    CRIMSON_KING_PENDANT(AccessoryKind.NECKLACE, ItemGrade.DIVINE, Stat.VIT, 0xFF2A4A),
    CRIMSON_KING_EARRING(AccessoryKind.EARRING, ItemGrade.DIVINE, Stat.AGI, 0xFF2A4A),
    CRIMSON_KING_RING(AccessoryKind.RING, ItemGrade.DIVINE, Stat.STR, 0xFF2A4A);

    /** The regalia's three pieces, in the order the lord gives them. */
    public static final Relic[] REGALIA = {CRIMSON_KING_PENDANT, CRIMSON_KING_EARRING, CRIMSON_KING_RING};

    public final AccessoryKind kind;
    public final ItemGrade grade;
    /** The main stat it always rolls (armor pieces roll none). */
    public final @Nullable Stat main;
    public final int color;

    Relic(AccessoryKind kind, ItemGrade grade, @Nullable Stat main, int color) {
        this.kind = kind;
        this.grade = grade;
        this.main = main;
        this.color = color;
    }

    /** The item id's path, such as {@code undaunted_torc}. */
    public String id() {
        return name().toLowerCase(Locale.ROOT);
    }

    public boolean regalia() {
        return name().startsWith("CRIMSON_KING_");
    }

    /** Where its power's name, words and lore line live: relic.beyondsolo.&lt;id&gt;.power|desc|lore (the regalia share one). */
    public String langKey() {
        return "relic.beyondsolo." + (regalia() ? "crimson_king" : id());
    }

    public Component powerName() {
        return Component.translatable(langKey() + ".power");
    }

    public RelicItem item() {
        return EquipModule.RELICS.get(this).get();
    }

    public DeferredItem<RelicItem> holder() {
        return EquipModule.RELICS.get(this);
    }

    /** A fresh one, rolled. */
    public ItemStack create(RandomSource r) {
        return AccessoryRolls.roll(new ItemStack(item()), main, r);
    }

    public static @Nullable Relic byId(String id) {
        for (Relic r : values()) if (r.id().equalsIgnoreCase(id)) return r;
        return null;
    }

    public static @Nullable Relic of(ItemStack stack) {
        return stack.getItem() instanceof RelicItem item ? item.relic() : null;
    }

    // ------------------------------------------------------------------ drops

    /** How likely a great threat's accessory is a relic instead. */
    public static final float GREAT_THREAT_CHANCE = 0.1f;

    /** A relic a great threat drops: never the regalia; legendary ones three times as likely as divine ones, mythic twice. */
    public static ItemStack randomSingle(RandomSource r) {
        int total = 0;
        for (Relic relic : values()) if (!relic.regalia()) total += weight(relic);
        int pick = r.nextInt(total);
        for (Relic relic : values()) {
            if (relic.regalia()) continue;
            pick -= weight(relic);
            if (pick < 0) return relic.create(r);
        }
        return UNDAUNTED_TORC.create(r);
    }

    /**
     * How likely a gate boss's accessory is a relic instead, by gate rank (E..S = 0..5): 3% for A, 6% for S, none
     * below. A boss leaves an accessory 35% of the time (70% ascended), so about 1 in 50 S bosses leaves a relic.
     */
    public static float gateBossChance(int tier) {
        return tier >= 5 ? 0.06f : tier == 4 ? 0.03f : 0f;
    }

    private static int weight(Relic relic) {
        return relic.grade == ItemGrade.LEGENDARY ? 3 : relic.grade == ItemGrade.MYTHIC ? 2 : 1;
    }

    /** The share of the Citadel lord's kills that leave a piece of the regalia. */
    public static final float REGALIA_CHANCE = 0.4f;

    /**
     * A piece of the regalia for a lord kill, or null: one the hunter has not had yet while any is missing
     * ({@code had}: a bit per piece, in {@link #REGALIA} order).
     */
    public static @Nullable Relic regaliaDrop(int had, RandomSource r) {
        if (r.nextFloat() >= REGALIA_CHANCE) return null;
        java.util.List<Relic> missing = new java.util.ArrayList<>();
        for (int i = 0; i < REGALIA.length; i++) if ((had & (1 << i)) == 0) missing.add(REGALIA[i]);
        return missing.isEmpty() ? REGALIA[r.nextInt(REGALIA.length)] : missing.get(r.nextInt(missing.size()));
    }

    /** The System tells the hunter a relic has come to them, and what its power is. */
    public static void announce(ServerPlayer p, ItemStack stack) {
        Relic relic = of(stack);
        if (relic == null) return;
        Notifications.send(p, SystemNotification.of(SystemNotification.Kind.REWARD, Component.translatable("notify.beyondsolo.relic.title"),
                Component.translatable("notify.beyondsolo.relic.body", stack.getHoverName(), relic.powerName())));
    }

    // ------------------------------------------------------------------ worn

    /** The relics a player wears and is high enough level for (none for anyone else). */
    public static EnumSet<Relic> worn(LivingEntity entity) {
        EnumSet<Relic> out = EnumSet.noneOf(Relic.class);
        if (!(entity instanceof Player player)) return out;
        CuriosApi.getCuriosInventory(player).ifPresent(inv -> {
            for (ICurioStacksHandler handler : inv.getCurios().values()) {
                IDynamicStackHandler stacks = handler.getStacks();
                for (int i = 0; i < stacks.getSlots(); i++) {
                    if (stacks.getStackInSlot(i).getItem() instanceof RelicItem item && item.wearableBy(player)) out.add(item.relic());
                }
            }
        });
        return out;
    }

    public static boolean wears(LivingEntity entity, Relic relic) {
        return worn(entity).contains(relic);
    }

    /** How many different pieces of the regalia are in this set of worn relics. */
    public static int regalia(EnumSet<Relic> worn) {
        int n = 0;
        for (Relic r : REGALIA) if (worn.contains(r)) n++;
        return n;
    }
}
