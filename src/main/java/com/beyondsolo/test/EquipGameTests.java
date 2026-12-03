package com.beyondsolo.test;

import com.beyondsolo.BeyondSolo;
import com.beyondsolo.Config;
import com.beyondsolo.equip.AccessoryItem;
import com.beyondsolo.equip.AccessoryKind;
import com.beyondsolo.equip.AccessoryRolls;
import com.beyondsolo.equip.AccessoryStats;
import com.beyondsolo.equip.AccessoryStatsSync;
import com.beyondsolo.equip.EquipModule;
import com.beyondsolo.equip.GearMenu;
import com.beyondsolo.equip.Worn;
import com.beyondsolo.gate.GateLoot;
import com.beyondsolo.gear.BonusStats;
import com.beyondsolo.item.ArmorSets;
import com.beyondsolo.item.ItemGrade;
import com.beyondsolo.item.SystemArmorItem;
import com.beyondsolo.registry.ModComponents;
import com.beyondsolo.registry.ModItems;
import com.beyondsolo.quest.QuestEngine;
import com.beyondsolo.quest.QuestTestAccess;
import com.beyondsolo.system.Balance;
import com.beyondsolo.system.PlayerClass;
import com.beyondsolo.system.PlayerRank;
import com.beyondsolo.system.Stat;
import com.beyondsolo.system.SystemAPI;
import com.beyondsolo.system.SystemData;
import com.mojang.authlib.GameProfile;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import io.netty.buffer.Unpooled;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.UUID;

/**
 * The GEAR page ({@link GearMenu}) and accessories: every slot is there and moves stacks without losing or doubling any,
 * worn accessories add stat points that count in every effect but not in the hunter's own points, the level each grade
 * needs holds, the rolls stay on the curve, gates drop them, and /solo gear works. Run with
 * {@code ./gradlew runGameTestServer}.
 */
@GameTestHolder(BeyondSolo.MOD_ID)
@PrefixGameTestTemplate(false)
public final class EquipGameTests {
    private static final String ARENA = "evaluation_zone";

    /** An evaluated hunter of this rank with nothing carried or worn. */
    private static ServerPlayer hunter(GameTestHelper helper, PlayerRank rank) {
        ServerPlayer p = FakePlayerFactory.get(helper.getLevel(), new GameProfile(UUID.randomUUID(), "wearer"));
        SystemAPI.reset(p);
        QuestEngine.reset(p);
        p.getInventory().clearContent();
        Worn.takeAll(p);
        p.setGameMode(GameType.SURVIVAL);
        BlockPos start = helper.absolutePos(new BlockPos(1, 2, 1));
        p.moveTo(start.getX() + 0.5, start.getY(), start.getZ() + 0.5);
        QuestTestAccess.markStarted(p);
        SystemAPI.awaken(p, rank, PlayerClass.WARRIOR);
        AccessoryStatsSync.update(p);
        return p;
    }

    private static int run(ServerPlayer p, String command) throws CommandSyntaxException {
        return p.server.getCommands().getDispatcher().execute(command, p.createCommandSourceStack().withPermission(4).withSuppressedOutput());
    }

    private static int count(ServerPlayer p, net.minecraft.world.item.Item item) {
        int n = 0;
        for (ItemStack s : p.getInventory().items) if (s.is(item)) n += s.getCount();
        return n;
    }

    @GameTest(template = ARENA)
    public static void gearPageHasEverySlot(GameTestHelper helper) {
        ServerPlayer p = hunter(helper, PlayerRank.E);
        GearMenu menu = new GearMenu(1, p.getInventory());
        helper.assertTrue(menu.slots.size() == GearMenu.MAINHAND + 1, "55 slots, got " + menu.slots.size());
        for (int i = GearMenu.ACCESSORY_START; i < GearMenu.ACCESSORY_END; i++) {
            helper.assertTrue(menu.getSlot(i) instanceof GearMenu.AccessorySlot, "accessory place " + (i - GearMenu.ACCESSORY_START) + " is a Curios slot");
        }
        helper.assertTrue(Worn.places(p, "necklace") == 1 && Worn.places(p, "earring") == 2 && Worn.places(p, "ring") == 2
                && Worn.places(p, "bracelet") == 1 && Worn.places(p, "back") == 1 && Worn.places(p, "hands") == 1,
                "a necklace, two earrings, two rings, a bracelet, a cloak and gloves");
        // armor goes only where it belongs, accessories only in their own kind's places
        helper.assertTrue(menu.getSlot(GearMenu.ARMOR_START).mayPlace(new ItemStack(Items.IRON_HELMET)), "a helmet on the head");
        helper.assertFalse(menu.getSlot(GearMenu.ARMOR_START).mayPlace(new ItemStack(Items.IRON_BOOTS)), "no boots on the head");
        ItemStack ring = AccessoryRolls.create(AccessoryKind.RING, ItemGrade.COMMON, Stat.STR, p.getRandom());
        ItemStack necklace = AccessoryRolls.create(AccessoryKind.NECKLACE, ItemGrade.COMMON, Stat.VIT, p.getRandom());
        helper.assertTrue(menu.getSlot(GearMenu.ACCESSORY_START + 3).mayPlace(ring), "a ring in a ring place");
        helper.assertFalse(menu.getSlot(GearMenu.ACCESSORY_START).mayPlace(ring), "no ring in the necklace place");
        helper.assertTrue(menu.getSlot(GearMenu.ACCESSORY_START).mayPlace(necklace), "the necklace in its place");
        helper.assertFalse(menu.getSlot(GearMenu.ACCESSORY_START + 3).mayPlace(new ItemStack(Items.STONE)), "no stone on a finger");
        // the weapon place is the hotbar slot in hand
        p.getInventory().selected = 2;
        p.getInventory().setItem(2, new ItemStack(Items.IRON_SWORD));
        GearMenu held = new GearMenu(2, p.getInventory());
        helper.assertTrue(held.getSlot(GearMenu.MAINHAND).getItem().is(Items.IRON_SWORD), "the weapon place shows the sword in hand");
        // opened from the server's data, it is the hotbar slot the server named, whatever is selected on this side
        RegistryFriendlyByteBuf data = new RegistryFriendlyByteBuf(Unpooled.buffer(), p.registryAccess());
        data.writeVarInt(2);
        p.getInventory().selected = 5;
        GearMenu sent = new GearMenu(3, p.getInventory(), data);
        helper.assertTrue(sent.getSlot(GearMenu.MAINHAND).getItem().is(Items.IRON_SWORD), "the weapon place follows the slot the server named");
        helper.succeed();
    }

    @GameTest(template = ARENA)
    public static void shiftClickNeitherLosesNorDoubles(GameTestHelper helper) {
        ServerPlayer p = hunter(helper, PlayerRank.E);
        p.getInventory().selected = 0;
        p.getInventory().setItem(0, new ItemStack(Items.COBBLESTONE, 64));
        p.getInventory().setItem(12, new ItemStack(Items.COBBLESTONE, 30));
        GearMenu menu = new GearMenu(1, p.getInventory());
        // the weapon place and hotbar slot 1 are one stack: moving it must not merge it into itself
        menu.quickMoveStack(p, GearMenu.MAINHAND);
        helper.assertTrue(count(p, Items.COBBLESTONE) == 94, "94 cobblestone still, got " + count(p, Items.COBBLESTONE));
        helper.assertTrue(p.getInventory().getItem(0).isEmpty(), "moved out of the hand");
        // armor and accessories go on with a shift-click, and come off the same way
        p.getInventory().setItem(20, new ItemStack(Items.IRON_CHESTPLATE));
        menu.quickMoveStack(p, GearMenu.INV_START + 20 - 9);
        helper.assertTrue(p.getInventory().getArmor(2).is(Items.IRON_CHESTPLATE), "the chestplate went on");
        ItemStack ring = AccessoryRolls.create(AccessoryKind.RING, ItemGrade.COMMON, Stat.AGI, p.getRandom());
        p.getInventory().setItem(21, ring);
        menu.quickMoveStack(p, GearMenu.INV_START + 21 - 9);
        helper.assertTrue(Worn.get(p, "ring", 0).getItem() instanceof AccessoryItem, "the ring went on");
        helper.assertTrue(p.getInventory().getItem(21).isEmpty(), "and left the inventory");
        menu.quickMoveStack(p, GearMenu.ACCESSORY_START + 3);
        helper.assertTrue(Worn.get(p, "ring", 0).isEmpty(), "the ring came off");
        int rings = 0;
        for (ItemStack s : p.getInventory().items) if (s.getItem() instanceof AccessoryItem) rings++;
        helper.assertTrue(rings == 1, "one ring in the inventory, got " + rings);
        // the crafting grid hands what is left in it back when the page closes
        menu.getSlot(GearMenu.GRID_START).set(new ItemStack(Items.OAK_PLANKS, 3));
        menu.removed(p);
        helper.assertTrue(count(p, Items.OAK_PLANKS) == 3, "the planks came back from the grid");
        helper.succeed();
    }

    @GameTest(template = ARENA)
    public static void wornAccessoriesAddPointsToEveryEffect(GameTestHelper helper) {
        ServerPlayer p = hunter(helper, PlayerRank.E);
        SystemData d = SystemAPI.get(p);
        int ownInt = d.stat(Stat.INT);
        float power = Balance.powerLevel(d);
        float mana = d.maxMana();
        ItemStack necklace = AccessoryRolls.create(AccessoryKind.NECKLACE, ItemGrade.COMMON, Stat.INT, p.getRandom());
        int points = AccessoryItem.stats(necklace).get(Stat.INT);
        helper.assertTrue(points >= 1, "a common necklace rolls at least a point, got " + points);
        helper.assertTrue(Worn.putOn(p, necklace), "the necklace goes on");
        AccessoryStatsSync.update(p);
        helper.assertTrue(d.gear(Stat.INT) == points, "the worn points: " + d.gear(Stat.INT));
        helper.assertTrue(d.total(Stat.INT) == ownInt + points, "the total counts them");
        helper.assertTrue(d.stat(Stat.INT) == ownInt, "the hunter's own points stay their own");
        helper.assertTrue(d.maxMana() > mana, "INT from the necklace raises the mana pool");
        helper.assertTrue(Balance.powerLevel(d) == power, "the hidden level ignores worn gear");
        // saved and loaded with the System
        CompoundTag tag = d.serializeNBT(helper.getLevel().registryAccess());
        SystemData copy = new SystemData();
        copy.deserializeNBT(helper.getLevel().registryAccess(), tag);
        helper.assertTrue(copy.gear(Stat.INT) == points, "the worn points are saved");
        // taken off: gone again
        Worn.takeAll(p);
        AccessoryStatsSync.update(p);
        helper.assertTrue(d.gear(Stat.INT) == 0 && d.total(Stat.INT) == ownInt, "off again, nothing added");
        helper.succeed();
    }

    @GameTest(template = ARENA)
    public static void gradesWaitForTheirLevel(GameTestHelper helper) {
        ServerPlayer p = hunter(helper, PlayerRank.E);
        SystemData d = SystemAPI.get(p);
        ItemStack divine = AccessoryRolls.create(AccessoryKind.RING, ItemGrade.DIVINE, Stat.STR, p.getRandom());
        AccessoryItem item = (AccessoryItem) divine.getItem();
        helper.assertTrue(item.requiredLevel() == 70, "a divine accessory needs level 70, got " + item.requiredLevel());
        GearMenu menu = new GearMenu(1, p.getInventory());
        helper.assertFalse(menu.getSlot(GearMenu.ACCESSORY_START + 3).mayPlace(divine), "a level 1 hunter can't put a divine ring on");
        // even forced on, it adds nothing until the level is there
        Worn.putOn(p, divine);
        AccessoryStatsSync.update(p);
        helper.assertTrue(d.gear(Stat.STR) == 0, "too low: no points, got " + d.gear(Stat.STR));
        SystemAPI.setLevel(p, 70);
        AccessoryStatsSync.update(p);
        helper.assertTrue(d.gear(Stat.STR) >= 5, "at level 70 the divine ring adds its points, got " + d.gear(Stat.STR));
        GearMenu later = new GearMenu(2, p.getInventory());
        helper.assertTrue(later.getSlot(GearMenu.ACCESSORY_START + 4).mayPlace(
                AccessoryRolls.create(AccessoryKind.RING, ItemGrade.DIVINE, null, p.getRandom())), "and can put the next one on");
        helper.succeed();
    }

    @GameTest(template = ARENA)
    public static void rollsStayOnTheCurve(GameTestHelper helper) {
        RandomSource r = RandomSource.create(42);
        int perLevel = Config.STAT_POINTS_PER_LEVEL.get();
        for (ItemGrade g : ItemGrade.values()) {
            if (g.atLeast(ItemGrade.MONARCH)) continue;
            for (int i = 0; i < 60; i++) {
                AccessoryKind kind = AccessoryKind.values()[i % AccessoryKind.values().length];
                ItemStack s = AccessoryRolls.create(kind, g, null, r);
                AccessoryStats stats = AccessoryItem.stats(s);
                helper.assertTrue(AccessoryItem.rolled(s), kind + " " + g + " is rolled");
                if (kind.isArmor()) {
                    helper.assertTrue(stats.isEmpty() && kind.armor(g) > 0, kind + " adds armor, never stat points");
                } else {
                    helper.assertTrue(!stats.isEmpty() && stats.total() <= AccessoryRolls.maxPoints(g), g + " rolled " + stats.total());
                }
                if (stats.points().size() == 2) {
                    helper.assertTrue(stats.points().get(0).stat() != stats.points().get(1).stat(), "two different stats");
                }
                helper.assertTrue(s.get(ModComponents.GRADE.get()) == g, "the stack carries its grade");
                BonusStats extras = s.get(com.beyondsolo.gear.GearModule.BONUS_STATS.get());
                for (BonusStats.Roll roll : extras == null ? java.util.List.<BonusStats.Roll>of() : extras.rolls()) {
                    helper.assertTrue(kind.extras.contains(roll.stat()), kind + " rolled an extra it can't have: " + roll.stat());
                }
            }
            // six of the grade a rank's gates drop, at their best, stay under a quarter of the points a hunter at that rank's
            // home level has: worth some levels, never a rank
            PlayerRank rank = PlayerRank.values()[g.tier()];
            int earned = Stat.values().length * Stat.BASE + (Balance.homeLevel(rank) - 1) * perLevel;
            int set = 6 * AccessoryRolls.maxPoints(g);
            helper.assertTrue(set * 4 <= earned, g + ": a full set adds " + set + " points next to " + earned);
            // with four armor pieces of that grade on too, the whole kit stays under 3/10 of them, and under one rank's climb
            int kit = set + 4 * SystemArmorItem.points(g);
            helper.assertTrue(kit * 10 <= earned * 3, g + ": accessories and armor add " + kit + " points next to " + earned);
            if (rank.ordinal() + 1 < PlayerRank.values().length) {
                int climb = (Balance.homeLevel(PlayerRank.values()[rank.ordinal() + 1]) - Balance.homeLevel(rank)) * perLevel;
                helper.assertTrue(kit < climb, g + ": a whole kit (" + kit + ") is worth less than a rank's climb (" + climb + ")");
            }
        }
        helper.succeed();
    }

    @GameTest(template = ARENA)
    public static void armorAddsStatPoints(GameTestHelper helper) {
        ServerPlayer p = hunter(helper, PlayerRank.E);
        SystemData d = SystemAPI.get(p);
        // hunter's leathers are made for anyone: a common piece's point goes to VIT
        for (int i = 0; i < 4; i++) {
            SystemArmorItem piece = ModItems.ARMOR.get(i).get();
            p.setItemSlot(piece.getEquipmentSlot(), new ItemStack(piece));
        }
        AccessoryStatsSync.update(p);
        int full = 4 * SystemArmorItem.points(ItemGrade.COMMON);
        helper.assertTrue(d.gear(Stat.VIT) == full, "a full common set adds " + full + " VIT, got " + d.gear(Stat.VIT));
        // a piece made for another class adds nothing to a warrior
        ArmorSets.Set other = ArmorSets.ALL.stream().filter(s -> s.playerClass != null && s.playerClass != PlayerClass.WARRIOR && !s.divine())
                .findFirst().orElseThrow();
        SystemArmorItem helm = net.minecraft.core.registries.BuiltInRegistries.ITEM.stream()
                .filter(i -> i instanceof SystemArmorItem a && a.set() == other && a.getEquipmentSlot() == net.minecraft.world.entity.EquipmentSlot.HEAD)
                .map(i -> (SystemArmorItem) i).findFirst().orElseThrow();
        p.setItemSlot(net.minecraft.world.entity.EquipmentSlot.HEAD, new ItemStack(helm));
        AccessoryStatsSync.update(p);
        int gear = 0;
        for (Stat s : Stat.values()) gear += d.gear(s);
        helper.assertTrue(gear == full - SystemArmorItem.points(ItemGrade.COMMON), other.name + " helm adds nothing to a warrior, gear " + gear);
        // and taken off, the points go
        for (net.minecraft.world.entity.EquipmentSlot slot : ArmorSets.ARMOR) p.setItemSlot(slot, ItemStack.EMPTY);
        AccessoryStatsSync.update(p);
        helper.assertTrue(d.gear(Stat.VIT) == 0, "armor off, its points gone, got " + d.gear(Stat.VIT));
        helper.succeed();
    }

    @GameTest(template = ARENA)
    public static void gatesDropAccessories(GameTestHelper helper) {
        RandomSource r = RandomSource.create(7);
        int found = 0;
        for (int i = 0; i < 60; i++) {
            for (ItemStack s : GateLoot.roll(PlayerRank.C, r)) if (s.getItem() instanceof AccessoryItem) found++;
        }
        helper.assertTrue(found >= 10, "C gate caches drop accessories, got " + found + " in 60");
        ItemStack threat = GateLoot.greatThreatAccessory(r);
        helper.assertTrue(threat.getItem() instanceof AccessoryItem && AccessoryItem.rolled(threat), "a great threat's accessory is rolled");
        helper.succeed();
    }

    @GameTest(template = ARENA)
    public static void cloaksAndGlovesAreArmor(GameTestHelper helper) {
        ServerPlayer p = hunter(helper, PlayerRank.S);
        SystemAPI.setLevel(p, 70);
        SystemData d = SystemAPI.get(p);
        ItemStack cloak = AccessoryRolls.create(AccessoryKind.CLOAK, ItemGrade.DIVINE, Stat.STR, p.getRandom());
        ItemStack gloves = AccessoryRolls.create(AccessoryKind.GLOVES, ItemGrade.DIVINE, null, p.getRandom());
        // armor points by grade, worn only on the back and the hands
        for (ItemStack piece : new ItemStack[]{cloak, gloves}) {
            AccessoryItem item = (AccessoryItem) piece.getItem();
            var mods = item.getAttributeModifiers(new top.theillusivec4.curios.api.SlotContext(item.kind().slot, p, 0, false, true),
                    BeyondSolo.id("test"), piece);
            double armor = mods.get(net.minecraft.world.entity.ai.attributes.Attributes.ARMOR).stream()
                    .filter(m -> m.id().getPath().endsWith("/armor")).mapToDouble(m -> m.amount()).sum();
            helper.assertTrue(armor == item.kind().armor(ItemGrade.DIVINE) && armor > 0, item.kind() + " gives its armor, got " + armor);
        }
        GearMenu menu = new GearMenu(1, p.getInventory());
        int back = GearMenu.ACCESSORY_START + 6, hands = GearMenu.ACCESSORY_START + 7;
        helper.assertTrue(menu.getSlot(back).mayPlace(cloak) && !menu.getSlot(back).mayPlace(gloves), "the cloak, and only the cloak, on the back");
        helper.assertTrue(menu.getSlot(hands).mayPlace(gloves) && !menu.getSlot(hands).mayPlace(cloak), "the gloves on the hands");
        helper.assertFalse(menu.getSlot(GearMenu.ACCESSORY_START + 3).mayPlace(gloves), "no gloves on a finger");
        // shift-click from the inventory puts each in its place
        p.getInventory().setItem(9, gloves.copy());
        menu.quickMoveStack(p, GearMenu.INV_START);
        helper.assertTrue(menu.getSlot(hands).getItem().getItem() == gloves.getItem(), "the gloves went to the hands place");
        // armor, never stat points
        Worn.putOn(p, cloak);
        AccessoryStatsSync.update(p);
        int gear = 0;
        for (Stat s : Stat.values()) gear += d.gear(s);
        helper.assertTrue(gear == 0, "cloak and gloves add no stat points, got " + gear);
        // the drop table hands out every design, the cloaks and gloves among them
        RandomSource r = RandomSource.create(5);
        java.util.Set<AccessoryKind> seen = java.util.EnumSet.noneOf(AccessoryKind.class);
        for (int i = 0; i < 600; i++) seen.add(((AccessoryItem) AccessoryRolls.random(ItemGrade.RARE, r).getItem()).kind());
        helper.assertTrue(seen.size() == AccessoryKind.values().length, "every kind drops, saw " + seen);
        helper.succeed();
    }

    @GameTest(template = ARENA)
    public static void soloGearCommands(GameTestHelper helper) throws CommandSyntaxException {
        ServerPlayer p = hunter(helper, PlayerRank.S);
        SystemAPI.setLevel(p, 80);
        SystemData d = SystemAPI.get(p);
        run(p, "solo gear give ring legendary vit");
        ItemStack ring = ItemStack.EMPTY;
        for (ItemStack s : p.getInventory().items) if (s.is(EquipModule.accessory(AccessoryKind.RING, ItemGrade.LEGENDARY))) ring = s;
        helper.assertTrue(!ring.isEmpty() && AccessoryItem.stats(ring).main() == Stat.VIT, "a legendary ring of vigor");
        run(p, "solo gear give set epic");
        int carried = 0;
        for (ItemStack s : p.getInventory().items) if (s.getItem() instanceof AccessoryItem) carried++;
        helper.assertTrue(carried == 9, "the ring and a set of eight, got " + carried);
        run(p, "solo gear wear mythic str");
        helper.assertTrue(Worn.all(p).size() == 8, "eight pieces worn, got " + Worn.all(p).size());
        helper.assertTrue(d.gear(Stat.STR) >= 6 * 4, "six mythic main stats on STR, got " + d.gear(Stat.STR));
        run(p, "solo gear info");
        try {
            run(p, "solo gear wear rare");
            helper.fail("wear found a free place with all eight full");
        } catch (CommandSyntaxException expected) {
            // every place is taken
        }
        run(p, "solo gear strip");
        helper.assertTrue(Worn.all(p).isEmpty() && d.gear(Stat.STR) == 0, "all off, nothing added");
        run(p, "solo give item beyondsolo:iron_ring divine");
        boolean divine = false;
        for (ItemStack s : p.getInventory().items) {
            if (s.is(EquipModule.accessory(AccessoryKind.RING, ItemGrade.DIVINE)) && !AccessoryItem.stats(s).isEmpty()) divine = true;
        }
        helper.assertTrue(divine, "give item with a grade hands the same kind in that grade, rolled");
        run(p, "solo gear wear rare");
        run(p, "solo wipe all");
        helper.assertTrue(Worn.all(p).isEmpty(), "wipe all takes the accessories off with everything else");
        helper.succeed();
    }
}
