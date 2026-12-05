package com.wuyulbw.dimensionmanagement.player;

import java.util.List;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;

public final class InventoryIsolationService {
    public void register() {
        // 登录和切维度都先于 InventorySanitizer 的 LOWEST 监听，保证清洗看到的是目标维度状态
        NeoForge.EVENT_BUS.addListener(EventPriority.HIGH, this::onLoggedIn);
        NeoForge.EVENT_BUS.addListener(this::onLoggedOut);
        NeoForge.EVENT_BUS.addListener(EventPriority.HIGH, this::onChangedDimension);
        NeoForge.EVENT_BUS.addListener(this::onClone);
    }

    private void onLoggedIn(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            ensureLoaded(player);
        }
    }

    private void onLoggedOut(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            saveSource(player, player.level().dimension().identifier());
        }
    }

    private void onChangedDimension(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        saveSource(player, event.getFrom().identifier());
        applyTarget(player, event.getTo().identifier());
    }

    private void onClone(PlayerEvent.Clone event) {
        if (!(event.getOriginal() instanceof ServerPlayer original)
                || !(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }

        Identifier from = original.level().dimension().identifier();
        Identifier to = player.level().dimension().identifier();
        List<ItemStack> originInventory = InventoryStateStore.snapshot(original);
        InventoryStateStore.save(original, from, originInventory);
        InventoryStateStore.save(player, from, originInventory);
        MinecraftServer server = player.level().getServer();
        if (server != null) {
            PlayerStateCrashStore.saveInventory(server, player.getUUID(), from, originInventory);
        }
        applyTarget(player, to);
    }

    private void ensureLoaded(ServerPlayer player) {
        Identifier dimension = player.level().dimension().identifier();
        MinecraftServer server = player.level().getServer();
        List<ItemStack> crash = server == null
                ? null
                : PlayerStateCrashStore.loadInventory(server, player.getUUID(), dimension);
        if (crash != null) {
            InventoryStateStore.save(player, dimension, crash);
            InventoryStateStore.apply(player, crash);
        } else if (InventoryStateStore.contains(player, dimension)) {
            InventoryStateStore.apply(player, InventoryStateStore.load(player, dimension));
        } else {
            InventoryStateStore.save(player, dimension, InventoryStateStore.snapshot(player));
        }
        if (server != null) {
            PlayerStateCrashStore.saveInventory(
                    server,
                    player.getUUID(),
                    dimension,
                    InventoryStateStore.snapshot(player)
            );
        }
    }

    private void applyTarget(ServerPlayer player, Identifier target) {
        MinecraftServer server = player.level().getServer();
        List<ItemStack> crash = server == null
                ? null
                : PlayerStateCrashStore.loadInventory(server, player.getUUID(), target);
        if (crash != null) {
            InventoryStateStore.save(player, target, crash);
            InventoryStateStore.apply(player, crash);
        } else if (InventoryStateStore.contains(player, target)) {
            InventoryStateStore.apply(player, InventoryStateStore.load(player, target));
        } else {
            InventoryStateStore.apply(player, List.of());
        }
        if (server != null) {
            PlayerStateCrashStore.saveInventory(
                    server,
                    player.getUUID(),
                    target,
                    InventoryStateStore.snapshot(player)
            );
        }
    }

    private void saveSource(ServerPlayer player, Identifier dimension) {
        List<ItemStack> snapshot = InventoryStateStore.snapshot(player);
        InventoryStateStore.save(player, dimension, snapshot);
        MinecraftServer server = player.level().getServer();
        if (server != null) {
            PlayerStateCrashStore.saveInventory(server, player.getUUID(), dimension, snapshot);
        }
    }
}
