package com.wuyulbw.dimensionmanagement.player;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import top.theillusivec4.curios.api.CuriosApi;
import top.theillusivec4.curios.api.type.capability.ICuriosItemHandler;

public final class CuriosCompat {
    private CuriosCompat() {
    }

    public static void register() {
        NeoForge.EVENT_BUS.addListener(CuriosCompat::onLoggedIn);
        NeoForge.EVENT_BUS.addListener(CuriosCompat::onLoggedOut);
        NeoForge.EVENT_BUS.addListener(CuriosCompat::onChangedDimension);
    }

    private static void onLoggedIn(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            ensureLoaded(player);
        }
    }

    private static void onLoggedOut(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            saveCurrent(player, player.level().dimension().identifier());
        }
    }

    private static void onChangedDimension(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        MinecraftServer server = player.level().getServer();
        if (server == null) {
            return;
        }

        CuriosStateStore store = CuriosStateStore.get(server);
        Identifier from = event.getFrom().identifier();
        Identifier to = event.getTo().identifier();

        store.save(player.getUUID(), from, snapshot(player));
        if (store.contains(player.getUUID(), to)) {
            apply(player, store.load(player.getUUID(), to));
        } else {
            clear(player);
        }
    }

    private static void ensureLoaded(ServerPlayer player) {
        MinecraftServer server = player.level().getServer();
        if (server == null) {
            return;
        }
        CuriosStateStore store = CuriosStateStore.get(server);
        Identifier dimension = player.level().dimension().identifier();
        if (store.contains(player.getUUID(), dimension)) {
            apply(player, store.load(player.getUUID(), dimension));
        } else {
            store.save(player.getUUID(), dimension, snapshot(player));
        }
    }

    private static void saveCurrent(ServerPlayer player, Identifier dimension) {
        MinecraftServer server = player.level().getServer();
        if (server != null) {
            CuriosStateStore.get(server).save(player.getUUID(), dimension, snapshot(player));
        }
    }

    private static Map<String, List<ItemStack>> snapshot(ServerPlayer player) {
        ICuriosItemHandler handler = CuriosApi.getCuriosInventory(player).orElse(null);
        if (handler == null) {
            return Map.of();
        }

        Map<String, List<ItemStack>> state = new LinkedHashMap<>();
        for (var entry : handler.getCurios().entrySet()) {
            var stacks = entry.getValue().getStacks();
            List<ItemStack> list = new ArrayList<>(stacks.getSlots());
            for (int slot = 0; slot < stacks.getSlots(); slot++) {
                list.add(stacks.getStackInSlot(slot).copy());
            }
            state.put(entry.getKey(), list);
        }
        return state;
    }

    private static void apply(ServerPlayer player, Map<String, List<ItemStack>> state) {
        ICuriosItemHandler handler = CuriosApi.getCuriosInventory(player).orElse(null);
        if (handler == null) {
            return;
        }

        for (var entry : handler.getCurios().entrySet()) {
            var stacks = entry.getValue().getStacks();
            List<ItemStack> saved = state.get(entry.getKey());
            for (int slot = 0; slot < stacks.getSlots(); slot++) {
                stacks.setStackInSlot(slot, saved != null && slot < saved.size()
                        ? saved.get(slot).copy()
                        : ItemStack.EMPTY);
            }
        }
    }

    private static void clear(ServerPlayer player) {
        apply(player, Map.of());
    }
}
