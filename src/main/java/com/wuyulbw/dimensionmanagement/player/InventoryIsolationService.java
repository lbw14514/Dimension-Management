package com.wuyulbw.dimensionmanagement.player;

import java.util.List;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;

public final class InventoryIsolationService {
    public void register() {
        NeoForge.EVENT_BUS.addListener(this::onLoggedIn);
        NeoForge.EVENT_BUS.addListener(this::onLoggedOut);
        NeoForge.EVENT_BUS.addListener(this::onChangedDimension);
        NeoForge.EVENT_BUS.addListener(this::onClone);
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
        Identifier from = event.getFrom().identifier();
        Identifier to = event.getTo().identifier();
        InventoryStateStore.save(player, from, InventoryStateStore.snapshot(player));
        if (InventoryStateStore.contains(player, to)) {
            InventoryStateStore.apply(player, InventoryStateStore.load(player, to));
        } else {
            InventoryStateStore.apply(player, List.of());
        }
    }

    private void onClone(PlayerEvent.Clone event) {
        if (!(event.getOriginal() instanceof ServerPlayer original)
                || !(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }

        Identifier from = original.level().dimension().identifier();
        Identifier to = player.level().dimension().identifier();
        List<net.minecraft.world.item.ItemStack> originInventory = InventoryStateStore.snapshot(original);
        InventoryStateStore.save(original, from, originInventory);
        InventoryStateStore.save(player, from, originInventory);

        if (InventoryStateStore.contains(player, to)) {
            InventoryStateStore.apply(player, InventoryStateStore.load(player, to));
        } else {
            InventoryStateStore.apply(player, List.of());
        }
    }

    private void ensureLoaded(ServerPlayer player) {
        Identifier dimension = player.level().dimension().identifier();
        if (InventoryStateStore.contains(player, dimension)) {
            InventoryStateStore.apply(player, InventoryStateStore.load(player, dimension));
        } else {
            InventoryStateStore.save(player, dimension, InventoryStateStore.snapshot(player));
        }
    }

    private void saveCurrent(ServerPlayer player, Identifier dimension) {
        InventoryStateStore.save(player, dimension, InventoryStateStore.snapshot(player));
    }
}
