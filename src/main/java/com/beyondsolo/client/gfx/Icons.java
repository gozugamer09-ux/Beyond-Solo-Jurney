package com.beyondsolo.client.gfx;

import com.beyondsolo.BeyondSolo;
import com.beyondsolo.notify.SystemNotification;
import com.beyondsolo.system.PlayerClass;
import com.beyondsolo.system.PlayerRank;
import com.beyondsolo.system.Stat;
import net.minecraft.resources.ResourceLocation;

/**
 * The System UI icon set. Each texture is a signed distance field built by tools/gen_ui_assets.py
 * and drawn with {@link Shapes#icon}, so one texture stays sharp at every size.
 */
public final class Icons {
    // Keep in sync with tools/gen_ui_assets.py.
    public static final float TEXTURE_SIZE = 128f;
    public static final float CONTENT_SIZE = 96f;
    public static final float SPREAD = 16f;

    public static final ResourceLocation PIN = icon("pin");
    public static final ResourceLocation COMPASS = icon("compass");
    public static final ResourceLocation LOCK = icon("lock");
    public static final ResourceLocation CHECK = icon("check");
    public static final ResourceLocation DROP = icon("drop");
    public static final ResourceLocation MOON = icon("moon");
    public static final ResourceLocation STAR = icon("star");
    public static final ResourceLocation DIAMOND = icon("diamond");
    public static final ResourceLocation EYE_OFF = icon("eye_off");
    public static final ResourceLocation SKULL = icon("skull");
    public static final ResourceLocation HOURGLASS = icon("hourglass");
    public static final ResourceLocation CROWN = icon("crown");
    public static final ResourceLocation MEDAL = icon("medal");
    public static final ResourceLocation BELL = icon("bell");
    public static final ResourceLocation SPARKLE = icon("sparkle");
    public static final ResourceLocation SEAL = icon("seal");
    public static final ResourceLocation HEXAGON = icon("hexagon");
    public static final ResourceLocation HEART = icon("stat_vit");
    public static final ResourceLocation FLAME = icon("flame");
    public static final ResourceLocation FLASK = icon("flask");
    public static final ResourceLocation SPIRAL = icon("spiral");
    public static final ResourceLocation HEART_BREAK = icon("heart_break");
    public static final ResourceLocation SNOWFLAKE = icon("snowflake");
    public static final ResourceLocation RUN = icon("run");
    public static final ResourceLocation SHIELD = icon("shield");
    public static final ResourceLocation WEIGHT = icon("weight");
    public static final ResourceLocation PACKAGE = icon("package");
    public static final ResourceLocation HANDSHAKE = icon("handshake");
    public static final ResourceLocation FLAG = icon("flag");
    public static final ResourceLocation PATH = icon("path");
    public static final ResourceLocation EXCLAIM = icon("exclaim");
    public static final ResourceLocation QUESTION = icon("question");
    public static final ResourceLocation CHAT = icon("chat");
    public static final ResourceLocation VILLAGERS = icon("villagers");
    public static final ResourceLocation COINS = icon("coins");
    public static final ResourceLocation COIN = icon("coin");
    public static final ResourceLocation VAULT = icon("vault");
    /** The GEAR page's empty equipment slots (tools/gen_gear_page_icons.py). */
    public static final ResourceLocation GEAR_HEAD = icon("gear_head");
    public static final ResourceLocation GEAR_CHEST = icon("gear_chest");
    public static final ResourceLocation GEAR_LEGS = icon("gear_legs");
    public static final ResourceLocation GEAR_FEET = icon("gear_feet");
    public static final ResourceLocation GEAR_WEAPON = icon("gear_weapon");
    public static final ResourceLocation GEAR_OFFHAND = icon("gear_offhand");
    public static final ResourceLocation GEAR_NECKLACE = icon("gear_necklace");
    public static final ResourceLocation GEAR_EARRING = icon("gear_earring");
    public static final ResourceLocation GEAR_RING = icon("gear_ring");
    public static final ResourceLocation GEAR_BRACELET = icon("gear_bracelet");
    public static final ResourceLocation GEAR_BACK = icon("gear_back");
    public static final ResourceLocation GEAR_HANDS = icon("gear_hands");
    public static final ResourceLocation STOREFRONT = icon("storefront");
    public static final ResourceLocation CART = icon("cart");
    public static final ResourceLocation TAG = icon("tag");
    public static final ResourceLocation ID_CARD = icon("id_card");
    public static final ResourceLocation DEPOSIT = icon("deposit");
    public static final ResourceLocation KEY = icon("key");
    public static final ResourceLocation CHAIN = icon("chain");
    // the System HUD that replaces Minecraft's hunger, air and mount bars
    public static final ResourceLocation FOOD = icon("food");
    public static final ResourceLocation BUBBLES = icon("bubbles");
    public static final ResourceLocation HORSE = icon("horse");
    public static final ResourceLocation FATIGUE = icon("fatigue");
    // parties
    public static final ResourceLocation X = icon("x");
    public static final ResourceLocation INVITE = icon("party_invite");
    public static final ResourceLocation LEAVE = icon("party_leave");
    public static final ResourceLocation ARROW = icon("arrow");
    // the hunter's home
    public static final ResourceLocation HOME = icon("home");
    public static final ResourceLocation BED = icon("bed");
    public static final ResourceLocation CITY = icon("city");
    public static final ResourceLocation TRAIL = icon("trail");
    public static final ResourceLocation RACE = icon("race");
    /** Two blades crossed: a duel with a national-level hunter. */
    public static final ResourceLocation DUEL = icon("duel");
    /** The rival guilds' emblems, in {@code rival.RivalGuild} order (the last: independents). */
    public static final ResourceLocation[] GUILDS = {icon("guild_azure_tide"), icon("guild_iron_bastion"), icon("guild_sunfall"),
            icon("guild_red_lantern"), icon("guild_independent")};

    private static final ResourceLocation[] STATS = new ResourceLocation[Stat.values().length];
    private static final ResourceLocation[] CLASSES = new ResourceLocation[PlayerClass.values().length];
    private static final ResourceLocation[] RANKS = new ResourceLocation[PlayerRank.values().length];
    private static final ResourceLocation[] KINDS = new ResourceLocation[SystemNotification.Kind.values().length];

    static {
        for (Stat s : Stat.values()) STATS[s.ordinal()] = icon("stat_" + s.key());
        for (PlayerClass c : PlayerClass.values()) CLASSES[c.ordinal()] = icon("class_" + c.name().toLowerCase());
        for (PlayerRank r : PlayerRank.values()) RANKS[r.ordinal()] = icon("rank_" + r.name().toLowerCase());
        for (SystemNotification.Kind k : SystemNotification.Kind.values()) KINDS[k.ordinal()] = icon("kind_" + k.name().toLowerCase());
    }

    public static ResourceLocation of(Stat stat) {
        return STATS[stat.ordinal()];
    }

    public static ResourceLocation of(PlayerClass playerClass) {
        return CLASSES[playerClass.ordinal()];
    }

    /** The rank letter as a shape, for big emblems. */
    public static ResourceLocation of(PlayerRank rank) {
        return RANKS[rank.ordinal()];
    }

    public static ResourceLocation of(SystemNotification.Kind kind) {
        return KINDS[kind.ordinal()];
    }

    private static final java.util.Map<String, ResourceLocation> NAMED = new java.util.concurrent.ConcurrentHashMap<>();

    /** An icon by its texture's name ({@code textures/gui/icon/<name>.png}), for icons that data names (the missions board). */
    public static ResourceLocation named(String name) {
        return NAMED.computeIfAbsent(name, Icons::icon);
    }

    private static ResourceLocation icon(String name) {
        return BeyondSolo.id("textures/gui/icon/" + name + ".png");
    }

    private Icons() {}
}
