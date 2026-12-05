package com.wuyulbw.dimensionmanagement.player;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

public final class PlayerStateCrashService {
    private static final int SAVE_INTERVAL_TICKS = 20;

    public void register() {
        // 切维度时先按来源维度落盘，此时玩家背包和状态还是来源维度的内容
        NeoForge.EVENT_BUS.addListener(EventPriority.HIGHEST, this::onChangedDimension);
        NeoForge.EVENT_BUS.addListener(this::onLoggedOut);
        NeoForge.EVENT_BUS.addListener(this::onClone);
        NeoForge.EVENT_BUS.addListener(this::onServerTick);
        NeoForge.EVENT_BUS.addListener(this::onServerStopping);
    }

    private void onChangedDimension(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            save(player, event.getFrom().identifier());
        }
    }

    private void onLoggedOut(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            save(player, player.level().dimension().identifier());
        }
    }

    private void onClone(PlayerEvent.Clone event) {
        if (event.getOriginal() instanceof ServerPlayer original) {
            save(original, original.level().dimension().identifier());
        }
    }

    private void onServerTick(ServerTickEvent.Post event) {
        MinecraftServer server = event.getServer();
        if (server.getTickCount() % SAVE_INTERVAL_TICKS != 0) {
            return;
        }
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            save(player, player.level().dimension().identifier());
        }
    }

    private void onServerStopping(ServerStoppingEvent event) {
        MinecraftServer server = event.getServer();
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            save(player, player.level().dimension().identifier());
        }
    }

    public static void saveNow(ServerPlayer player) {
        saveNow(player, player.level().dimension().identifier());
    }

    // 调用方明确这份状态属于哪个维度时用这个重载，避免事件期间 level 和背包状态不同步
    public static void saveNow(ServerPlayer player, Identifier dimension) {
        save(player, dimension);
    }

    private static void save(ServerPlayer player, Identifier dimension) {
        MinecraftServer server = player.level().getServer();
        if (server == null) {
            return;
        }
        List<ItemStack> inventory = InventoryStateStore.snapshot(player);
        PlayerVitalsCodecs.PlayerVitals vitals = PlayerVitalsStore.snapshot(player);
        List<ItemStack> enderChest = enderChestSnapshot(player);
        InventoryStateStore.save(player, dimension, inventory);
        PlayerVitalsStore.save(player, dimension, vitals);
        EnderChestStore.get(server).save(player.getUUID(), dimension, enderChest);
        PlayerStateCrashStore.saveAll(
                server,
                player.getUUID(),
                dimension,
                inventory,
                vitals,
                enderChest
        );
    }

    static List<ItemStack> enderChestSnapshot(ServerPlayer player) {
        var inventory = player.getEnderChestInventory();
        List<ItemStack> stacks = new ArrayList<>(inventory.getContainerSize());
        for (int slot = 0; slot < inventory.getContainerSize(); slot++) {
            stacks.add(inventory.getItem(slot).copy());
        }
        return List.copyOf(stacks);
    }
}
