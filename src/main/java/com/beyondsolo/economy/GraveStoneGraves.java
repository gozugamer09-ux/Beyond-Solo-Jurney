package com.beyondsolo.economy;

import de.maxhenkel.gravestone.DeathInfo;
import de.maxhenkel.gravestone.Main;
import de.maxhenkel.gravestone.corelib.death.Death;
import de.maxhenkel.gravestone.tileentity.GraveStoneTileEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.chunk.LevelChunk;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * The graves of GraveStone (Max Henkel's grave mod, the one the pack ships). That mod is "all rights reserved", so it
 * is only compiled against and called: its public methods, nothing of it copied. This class is only loaded when the
 * mod is (see {@link Graves}). A GraveStone grave keeps the items only: the experience it notes down is its owner's
 * level, for the obituary, while the experience itself drops where they fell.
 */
final class GraveStoneGraves implements Graves.Source {
    static Graves.Source create() {
        return new GraveStoneGraves();
    }

    @Override
    @Nullable
    public Graves.Grave newest(ServerLevel level, BlockPos near, UUID owner) {
        ChunkPos c = new ChunkPos(near);
        Stone best = null;
        for (int dx = -Graves.SEARCH_CHUNKS; dx <= Graves.SEARCH_CHUNKS; dx++) {
            for (int dz = -Graves.SEARCH_CHUNKS; dz <= Graves.SEARCH_CHUNKS; dz++) {
                LevelChunk chunk = level.getChunk(c.x + dx, c.z + dz);
                for (BlockEntity be : chunk.getBlockEntities().values()) {
                    if (!(be instanceof GraveStoneTileEntity t)) continue;
                    Death d = t.getDeath();
                    if (d == null || !owner.equals(d.getPlayerUUID())) continue;
                    if (best == null || d.getTimestamp() > best.timestamp()) best = new Stone(level, t);
                }
            }
        }
        return best;
    }

    @Override
    @Nullable
    public Graves.Grave at(ServerLevel level, BlockPos pos) {
        level.getChunk(pos);
        return level.getBlockEntity(pos) instanceof GraveStoneTileEntity t && t.getDeath() != null ? new Stone(level, t) : null;
    }

    private record Stone(ServerLevel level, GraveStoneTileEntity tile) implements Graves.Grave {
        Death death() {
            return tile.getDeath();
        }

        @Override
        public BlockPos pos() {
            return tile.getBlockPos();
        }

        @Override
        public UUID owner() {
            return death().getPlayerUUID();
        }

        @Override
        public long timestamp() {
            return death().getTimestamp();
        }

        @Override
        public int items() {
            int n = 0;
            for (ItemStack s : death().getAllItems()) n += s.getCount();
            return n;
        }

        @Override
        public Graves.Contents take() {
            Death d = death();
            List<ItemStack> main = copy(d.getMainInventory());
            List<ItemStack> armor = copy(d.getArmorInventory());
            List<ItemStack> offhand = copy(d.getOffHandInventory());
            // whatever else it holds (things a mod dropped on its own, like a curio): every item not in a slot list
            // (its "equipment" list is a copy of what was worn and held, for the grave's look, and not given back)
            Map<ItemStack, Boolean> slotted = new IdentityHashMap<>();
            for (List<ItemStack> list : List.of(d.getMainInventory(), d.getArmorInventory(), d.getOffHandInventory())) {
                for (ItemStack s : list) slotted.put(s, true);
            }
            List<ItemStack> other = new ArrayList<>();
            for (ItemStack s : d.getAllItems()) if (!s.isEmpty() && !slotted.containsKey(s)) other.add(s.copy());
            UUID id = d.getId();
            tile.clearContent();
            level.removeBlock(pos(), false);
            return new Graves.Contents(main, armor, offhand, other, id);
        }

        @Override
        public void forget(ServerPlayer owner, Graves.Contents taken) {
            // the obituary GraveStone gave for this death goes, as when its owner breaks the grave themselves
            UUID death = taken.id();
            if (death == null || !Main.SERVER_CONFIG.removeObituary.get()) return;
            Inventory inv = owner.getInventory();
            for (int i = 0; i < inv.getContainerSize(); i++) {
                DeathInfo info = inv.getItem(i).get(Main.DEATH_DATA_COMPONENT.get());
                if (info != null && death.equals(info.getDeathId())) inv.setItem(i, ItemStack.EMPTY);
            }
        }

        private static List<ItemStack> copy(List<ItemStack> list) {
            List<ItemStack> out = new ArrayList<>(list.size());
            for (ItemStack s : list) out.add(s.copy());
            return out;
        }
    }
}
