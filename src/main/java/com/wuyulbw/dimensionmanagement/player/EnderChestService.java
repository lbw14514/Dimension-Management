package com.wuyulbw.dimensionmanagement.player;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;

public final class EnderChestService {
    public void register() {
        NeoForge.EVENT_BUS.addListener(this::onLoggedIn);
        NeoForge.EVENT_BUS.addListener(this::onLoggedOut);
        NeoForge.EVENT_BUS.addListener(this::onChangedDimension);
    }

    private void onLoggedIn(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            ensureLoaded(player);
        }
    }

    private void onLoggedOut(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            saveCurrent(player, player.level().dimension().identifier());
        }
    }

    private void onChangedDimension(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        MinecraftServer server = player.level().getServer();
        if (server == null) {
            return;
        }

        EnderChestStore store = EnderChestStore.get(server);
        Identifier from = event.getFrom().identifier();
        Identifier to = event.getTo().identifier();

        store.save(player.getUUID(), from, snapshot(player));
        if (store.contains(player.getUUID(), to)) {
            apply(player, store.load(player.getUUID(), to));
        } else {
            clear(player);
        }
    }

    private void ensureLoaded(ServerPlayer player) {
        MinecraftServer server = player.level().getServer();
        if (server == null) {
            return;
        }
        EnderChestStore store = EnderChestStore.get(server);
        Identifier dimension = player.level().dimension().identifier();
        if (store.contains(player.getUUID(), dimension)) {
            apply(player, store.load(player.getUUID(), dimension));
        } else {
            store.save(player.getUUID(), dimension, snapshot(player));
        }
    }

    private void saveCurrent(ServerPlayer player, Identifier dimension) {
        MinecraftServer server = player.level().getServer();
        if (server != null) {
            EnderChestStore.get(server).save(player.getUUID(), dimension, snapshot(player));
        }
    }

    private List<ItemStack> snapshot(ServerPlayer player) {
        var inventory = player.getEnderChestInventory();
        List<ItemStack> stacks = new ArrayList<>(inventory.getContainerSize());
        for (int slot = 0; slot < inventory.getContainerSize(); slot++) {
            stacks.add(inventory.getItem(slot).copy());
        }
        return stacks;
    }

    private void apply(ServerPlayer player, List<ItemStack> stacks) {
        var inventory = player.getEnderChestInventory();
        for (int slot = 0; slot < inventory.getContainerSize(); slot++) {
            inventory.setItem(slot, slot < stacks.size() ? stacks.get(slot).copy() : ItemStack.EMPTY);
        }
        inventory.setChanged();
    }

    private void clear(ServerPlayer player) {
        apply(player, List.of());
    }
}
