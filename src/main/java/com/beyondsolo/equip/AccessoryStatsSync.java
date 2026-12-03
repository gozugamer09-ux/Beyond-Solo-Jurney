package com.beyondsolo.equip;

import com.beyondsolo.BeyondSolo;
import com.beyondsolo.item.ArmorSets;
import com.beyondsolo.item.SystemArmorItem;
import com.beyondsolo.system.Stat;
import com.beyondsolo.system.SystemAPI;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.living.LivingEquipmentChangeEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import top.theillusivec4.curios.api.CuriosApi;
import top.theillusivec4.curios.api.event.CurioChangeEvent;
import top.theillusivec4.curios.api.type.inventory.ICurioStacksHandler;
import top.theillusivec4.curios.api.type.inventory.IDynamicStackHandler;

/**
 * Keeps the System stat points of worn accessories and armor on the hunter ({@code SystemData#gear}): worked out again
 * whenever a Curios slot or an armor slot changes, at login and respawn, and once a second in case anything else moved
 * them. An accessory the hunter's level is still too low for counts for nothing, and so does armor made for another
 * class ({@link SystemArmorItem#givesPoints}).
 */
@EventBusSubscriber(modid = BeyondSolo.MOD_ID)
public final class AccessoryStatsSync {
    /** The stat points everything the player wears adds, in {@link Stat} order. */
    public static int[] worn(Player player) {
        int[] out = new int[Stat.values().length];
        for (EquipmentSlot slot : ArmorSets.ARMOR) {
            ItemStack stack = player.getItemBySlot(slot);
            if (stack.getItem() instanceof SystemArmorItem armor && armor.givesPoints(player)) out[armor.pointStat().ordinal()] += armor.points(stack);
        }
        CuriosApi.getCuriosInventory(player).ifPresent(inv -> {
            for (ICurioStacksHandler handler : inv.getCurios().values()) {
                IDynamicStackHandler stacks = handler.getStacks();
                for (int i = 0; i < stacks.getSlots(); i++) {
                    ItemStack stack = stacks.getStackInSlot(i);
                    if (stack.getItem() instanceof AccessoryItem item && item.wearableBy(player)) AccessoryItem.stats(stack).addTo(out);
                }
            }
        });
        return out;
    }

    public static void update(ServerPlayer player) {
        SystemAPI.setGearStats(player, worn(player));
    }

    @SubscribeEvent
    static void changed(CurioChangeEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) update(player);
    }

    @SubscribeEvent
    static void armorChanged(LivingEquipmentChangeEvent event) {
        if (event.getSlot().isArmor() && event.getEntity() instanceof ServerPlayer player) update(player);
    }

    @SubscribeEvent
    static void tick(PlayerTickEvent.Post event) {
        if (event.getEntity() instanceof ServerPlayer player && player.tickCount % 20 == 7) update(player);
    }

    @SubscribeEvent
    static void login(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) update(player);
    }

    @SubscribeEvent
    static void respawn(PlayerEvent.PlayerRespawnEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) update(player);
    }

    private AccessoryStatsSync() {}
}
