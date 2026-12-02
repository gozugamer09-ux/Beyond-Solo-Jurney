package com.beyondsolo.client.equip;

import com.beyondsolo.BeyondSolo;
import com.beyondsolo.client.ClientConfig;
import com.beyondsolo.client.ClientEvents;
import com.beyondsolo.client.gfx.Anim;
import com.beyondsolo.client.screen.SystemScreen;
import com.beyondsolo.client.screen.SystemTabs;
import com.beyondsolo.equip.EquipModule;
import com.beyondsolo.network.GearActionPayload;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.client.event.RegisterMenuScreensEvent;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.client.settings.KeyConflictContext;
import net.neoforged.neoforge.client.settings.KeyModifier;
import net.neoforged.neoforge.network.PacketDistributor;
import org.lwjgl.glfw.GLFW;

/**
 * The GEAR page on the client: the inventory key opens it instead of Minecraft's inventory (unless the client config
 * turns that off, in creative mode, or when the server owns the inventory, as on a horse), Alt+E opens Minecraft's
 * own, and the page sits in the System window's HUNTER section.
 */
public final class GearClient {
    public static final ResourceLocation GEAR_TAB = BeyondSolo.id("gear");

    /** Minecraft's own inventory, for whatever another mod hangs on it. */
    public static final KeyMapping VANILLA_INVENTORY = new KeyMapping("key.beyondsolo.vanilla_inventory", KeyConflictContext.IN_GAME,
            KeyModifier.ALT, InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_E, ClientEvents.KEY_CATEGORY);

    private static double requestedAt = -10;
    private static boolean fromWindow;

    /** When the page was last asked for, and whether from the System window (it then opens without its fade-in). */
    public static double requestedAt() {
        return requestedAt;
    }

    public static boolean fromWindow() {
        return fromWindow;
    }

    /** Asks the server to open the GEAR page. */
    public static void open(boolean fromSystemWindow) {
        requestedAt = Anim.now();
        fromWindow = fromSystemWindow;
        PacketDistributor.sendToServer(new GearActionPayload(GearActionPayload.OPEN));
    }

    /** Minecraft's inventory, as the inventory key opens it without the System (creative gets its own). */
    public static void openVanilla(Minecraft mc) {
        if (mc.player == null || mc.gameMode == null) return;
        if (mc.gameMode.isServerControlledInventory()) {
            mc.player.sendOpenInventory();
            return;
        }
        mc.getTutorial().onOpenInventory();
        mc.setScreen(new InventoryScreen(mc.player));
    }

    /** Does the inventory key open the GEAR page right now? */
    public static boolean replacesInventory(Minecraft mc) {
        return mc.player != null && mc.gameMode != null && ClientConfig.GEAR_PAGE.get()
                && !mc.gameMode.hasInfiniteItems() && !mc.player.isSpectator() && !mc.gameMode.isServerControlledInventory();
    }

    @EventBusSubscriber(modid = BeyondSolo.MOD_ID, value = Dist.CLIENT)
    public static final class ModBus {
        @SubscribeEvent
        static void setup(FMLClientSetupEvent event) {
            event.enqueueWork(() -> SystemTabs.register(GEAR_TAB, SystemTabs.Section.HUNTER, 10, GearTab::new));
        }

        @SubscribeEvent
        static void keys(RegisterKeyMappingsEvent event) {
            event.register(VANILLA_INVENTORY);
        }

        @SubscribeEvent
        static void screens(RegisterMenuScreensEvent event) {
            event.register(EquipModule.GEAR_MENU.get(), GearScreen::new);
        }
    }

    @EventBusSubscriber(modid = BeyondSolo.MOD_ID, value = Dist.CLIENT)
    public static final class GameBus {
        /**
         * Before Minecraft reads its keys this tick: Alt+E opens Minecraft's inventory, E the GEAR page. Both take the
         * inventory key's presses, so Minecraft never opens its own on top.
         */
        @SubscribeEvent
        static void keys(ClientTickEvent.Pre event) {
            Minecraft mc = Minecraft.getInstance();
            if (mc.player == null || mc.screen != null || mc.getOverlay() != null) return;
            KeyMapping inventory = mc.options.keyInventory;
            if (VANILLA_INVENTORY.consumeClick()) {
                while (VANILLA_INVENTORY.consumeClick()) {
                    // one press is enough
                }
                while (inventory.consumeClick()) {
                    // the same press, counted by the plain key too
                }
                openVanilla(mc);
                return;
            }
            if (!replacesInventory(mc)) return;
            boolean pressed = false;
            while (inventory.consumeClick()) pressed = true;
            if (pressed) {
                mc.getTutorial().onOpenInventory();
                open(false);
            }
        }

        /** In the System window the inventory key goes to the GEAR page (unless something is being typed). */
        @SubscribeEvent
        static void windowKeys(ScreenEvent.KeyPressed.Pre event) {
            Minecraft mc = Minecraft.getInstance();
            if (!(event.getScreen() instanceof SystemScreen screen) || screen.getFocused() instanceof EditBox) return;
            if (!mc.options.keyInventory.matches(event.getKeyCode(), event.getScanCode())) return;
            if (VANILLA_INVENTORY.getKeyModifier().isActive(KeyConflictContext.GUI)) return;
            open(true);
            event.setCanceled(true);
        }
    }

    private GearClient() {}
}
