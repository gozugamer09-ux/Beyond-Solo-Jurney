package com.beyondsolo.equip;

import com.beyondsolo.BeyondSolo;
import com.beyondsolo.item.ItemGrade;
import com.beyondsolo.network.GearActionPayload;
import com.beyondsolo.registry.ModComponents;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Rarity;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.common.extensions.IMenuTypeExtension;
import net.neoforged.neoforge.event.ModifyDefaultComponentsEvent;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * The GEAR page and what is worn on its Curios places: 84 pieces (twelve jewelry designs, the cloak and the gloves,
 * each in six grades) and the sixteen relics, their stat component, the page's container menu and its network
 * message. Called once from the mod constructor.
 */
public final class EquipModule {
    public static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(BeyondSolo.MOD_ID);
    public static final DeferredRegister.DataComponents COMPONENTS = DeferredRegister.createDataComponents(Registries.DATA_COMPONENT_TYPE, BeyondSolo.MOD_ID);
    public static final DeferredRegister<MenuType<?>> MENUS = DeferredRegister.create(Registries.MENU, BeyondSolo.MOD_ID);
    public static final DeferredRegister<CreativeModeTab> TABS = DeferredRegister.create(Registries.CREATIVE_MODE_TAB, BeyondSolo.MOD_ID);

    /** The System stat points an accessory rolled. */
    public static final DeferredHolder<DataComponentType<?>, DataComponentType<AccessoryStats>> ACCESSORY_STATS = COMPONENTS.registerComponentType("accessory_stats",
            b -> b.persistent(AccessoryStats.CODEC).networkSynchronized(AccessoryStats.STREAM_CODEC));

    /** What each grade's accessories are made of, in item ids: iron, azure, umbral, sunforged, bloodstone, celestial. */
    public static final String[] MATERIALS = {"iron", "azure", "umbral", "sunforged", "bloodstone", "celestial"};

    /** Every accessory by kind, then grade (common..divine). */
    public static final Map<AccessoryKind, Map<ItemGrade, DeferredItem<AccessoryItem>>> ACCESSORIES = new EnumMap<>(AccessoryKind.class);

    static {
        for (AccessoryKind kind : AccessoryKind.values()) {
            Map<ItemGrade, DeferredItem<AccessoryItem>> byGrade = new LinkedHashMap<>();
            for (ItemGrade grade : ItemGrade.values()) {
                if (grade.atLeast(ItemGrade.MONARCH)) continue;
                Item.Properties props = new Item.Properties().rarity(grade.atLeast(ItemGrade.LEGENDARY) ? Rarity.EPIC
                        : grade.atLeast(ItemGrade.EPIC) ? Rarity.RARE : grade == ItemGrade.RARE ? Rarity.UNCOMMON : Rarity.COMMON);
                if (grade.atLeast(ItemGrade.LEGENDARY)) props.fireResistant();
                byGrade.put(grade, ITEMS.register(MATERIALS[grade.tier()] + "_" + kind.word, () -> new AccessoryItem(kind, grade, props)));
            }
            ACCESSORIES.put(kind, byGrade);
        }
    }

    /** The sixteen relics ({@link Relic}), by their own ids. */
    public static final Map<Relic, DeferredItem<RelicItem>> RELICS = new EnumMap<>(Relic.class);

    static {
        for (Relic relic : Relic.values()) {
            RELICS.put(relic, ITEMS.register(relic.id(), () -> new RelicItem(relic, new Item.Properties().rarity(Rarity.EPIC).fireResistant())));
        }
    }

    public static final DeferredHolder<MenuType<?>, MenuType<GearMenu>> GEAR_MENU = MENUS.register("gear",
            () -> IMenuTypeExtension.create(GearMenu::new));

    public static final DeferredHolder<CreativeModeTab, CreativeModeTab> TAB = TABS.register("accessories", () -> CreativeModeTab.builder()
            .title(Component.translatable("itemGroup.beyondsolo.accessories"))
            .icon(() -> new ItemStack(accessory(AccessoryKind.RING, ItemGrade.DIVINE)))
            .withTabsBefore(BeyondSolo.id("gear"))
            .displayItems((params, out) -> {
                // one rolled example of each, the same every time the tab is built
                for (ItemGrade grade : ItemGrade.values()) {
                    if (grade.atLeast(ItemGrade.MONARCH)) continue;
                    for (AccessoryKind kind : AccessoryKind.values()) {
                        out.accept(AccessoryRolls.create(kind, grade, null, RandomSource.create(kind.ordinal() * 31L + grade.ordinal())));
                    }
                }
                for (Relic relic : Relic.values()) out.accept(relic.create(RandomSource.create(977L + relic.ordinal())));
            })
            .build());

    public static AccessoryItem accessory(AccessoryKind kind, ItemGrade grade) {
        return ACCESSORIES.get(kind).get(AccessoryRolls.clamp(grade)).get();
    }

    public static void init(IEventBus modBus) {
        ITEMS.register(modBus);
        COMPONENTS.register(modBus);
        MENUS.register(modBus);
        TABS.register(modBus);
        modBus.addListener(EquipModule::payloads);
        modBus.addListener(EquipModule::defaultGrades);
    }

    private static void defaultGrades(ModifyDefaultComponentsEvent event) {
        for (Map<ItemGrade, DeferredItem<AccessoryItem>> byGrade : ACCESSORIES.values()) {
            for (DeferredItem<AccessoryItem> item : byGrade.values()) {
                AccessoryItem a = item.get();
                event.modify(a, b -> b.set(ModComponents.GRADE.get(), a.grade()));
            }
        }
        for (DeferredItem<RelicItem> item : RELICS.values()) {
            RelicItem r = item.get();
            event.modify(r, b -> b.set(ModComponents.GRADE.get(), r.grade()));
        }
    }

    private static void payloads(RegisterPayloadHandlersEvent event) {
        PayloadRegistrar r = event.registrar("1");
        r.playToServer(GearActionPayload.TYPE, GearActionPayload.STREAM_CODEC,
                (p, ctx) -> ctx.enqueueWork(() -> {
                    if (!(ctx.player() instanceof ServerPlayer player)) return;
                    if (p.action() == GearActionPayload.OPEN) GearMenu.open(player);
                }));
    }

    private EquipModule() {}
}
